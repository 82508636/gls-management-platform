package pt.glsmanagement.platform.shipment;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import static pt.glsmanagement.platform.shipment.CollectionDtos.*;

@Service
class CollectionService {
    @org.springframework.beans.factory.annotation.Autowired private jakarta.validation.Validator validator;
    private final JdbcTemplate db; private final ObjectMapper json; private final ShipmentService shipments;
    private final ShipmentRepository repository; private final CollectionLink link;
    CollectionService(JdbcTemplate db,ObjectMapper json,ShipmentService shipments,ShipmentRepository repository,CollectionLink link){this.db=db;this.json=json;this.shipments=shipments;this.repository=repository;this.link=link;}
    private static final String SELECT="SELECT c.*, (SELECT shipment_number FROM shipments s WHERE s.id=c.shipment_id) AS shipment_number FROM collection_requests c";
    @Transactional(readOnly=true)
    Page list(int page,int size,String query,Status status){
        if(query.length()>200)throw ShipmentException.invalidData();
        page=Math.max(0,page);size=Math.max(1,Math.min(50,size));
        var pattern=ShipmentFilter.pattern(query);
        String where=" WHERE (lower(number) LIKE ? ESCAPE '!' OR lower(customer_name) LIKE ? ESCAPE '!' OR lower(data->>'contactName') LIKE ? ESCAPE '!' OR lower(data->>'postalCode') LIKE ? ESCAPE '!' OR lower(data->>'address') LIKE ? ESCAPE '!' OR shipment_id IN (SELECT id FROM shipments WHERE lower(shipment_number) LIKE ? ESCAPE '!'))";
        var args=new ArrayList<Object>(List.of(pattern,pattern,pattern,pattern,pattern,pattern));
        if(status!=null){where+=" AND status=?";args.add(status.name());}
        long count=db.queryForObject("SELECT count(*) FROM collection_requests"+where,Long.class,args.toArray());
        page=Math.min(page,Math.max(0,(int)Math.ceil((double)count/size)-1));
        args.add(size);args.add((long)page*size);
        var rows=db.query(SELECT+where+" ORDER BY requested_date DESC,id LIMIT ? OFFSET ?",this::row,args.toArray());
        return new Page(rows,page,(int)Math.ceil((double)count/size),count);
    }
    @Transactional
    Response create(ShipmentRequest request,String actor){
        ShipmentFormDetails.validate(request,json,validator);
        var data=link.data(request);
        var shipment=shipments.createComplete(request,actor);
        repository.flush();
        var id=UUID.randomUUID();var now=OffsetDateTime.now(ZoneOffset.UTC);
        var sequence=db.queryForObject("SELECT nextval('collection_request_number_seq')",Long.class);
        var number="REC-"+String.format("%08d",sequence);
        db.update("INSERT INTO collection_requests(id,number,customer_name,requested_date,status,data,created_at,created_by,updated_at,updated_by,shipment_id) VALUES(?,?,?,?,'REQUESTED',?::jsonb,?,?,?,?,?)",
            id,number,shipment.customerName(),data.requestedDate(),encode(data),now,actor,now,actor,shipment.id());
        return find(id);
    }
    @Transactional
    Response update(UUID id,Update request,String actor){
        db.queryForList("SELECT id FROM collection_requests WHERE id=? FOR UPDATE",UUID.class,id);
        var old=find(id);
        if(old.version()!=request.version()||terminal(old.status()))throw conflict();
        if(old.shipmentId()==null)throw conflict();
        shipments.update(old.shipmentId(),request.revision(),request.shipment(),actor);
        return find(id);
    }
    @Transactional
    Response status(UUID id,StateChange request,String actor){
        var old=find(id);
        if(old.version()!=request.version()||terminal(old.status()))throw conflict();
        boolean allowed=request.status()==Status.CANCELLED
            ||old.status()==Status.REQUESTED&&request.status()==Status.SCHEDULED
            ||old.status()==Status.SCHEDULED&&request.status()==Status.IN_COLLECTION
            ||old.status()==Status.IN_COLLECTION&&request.status()==Status.COLLECTED;
        if(!allowed)throw conflict();
        int changed=db.update("UPDATE collection_requests SET status=?,version=version+1,updated_at=?,updated_by=? WHERE id=? AND version=?",
            request.status().name(),OffsetDateTime.now(ZoneOffset.UTC),actor,id,request.version());
        if(changed!=1)throw conflict();return find(id);
    }
    static boolean terminal(Status status){return status==Status.COLLECTED||status==Status.CANCELLED;}
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"O pedido foi alterado ou já está finalizado. Atualize a lista.");}
    @Transactional(readOnly=true)
    Response find(UUID id){
        return db.query(SELECT+" WHERE c.id=?",this::row,id).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private String encode(Data value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException("Não foi possível guardar o pedido.");}}
    private Response row(ResultSet r,int index)throws SQLException {
        try{return new Response(r.getObject("id",UUID.class),r.getString("number"),r.getString("customer_name"),Status.valueOf(r.getString("status")),
            json.readValue(r.getString("data"),Data.class),r.getLong("version"),r.getObject("created_at",OffsetDateTime.class),r.getString("created_by"),
            r.getObject("updated_at",OffsetDateTime.class),r.getString("updated_by"),r.getObject("shipment_id",UUID.class),r.getString("shipment_number"));
        }catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException("Não foi possível ler o pedido.");}
    }
}
