package pt.glsmanagement.platform.shipment;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.UUID;
import java.time.OffsetDateTime;
import static pt.glsmanagement.platform.shipment.CollectionDtos.*;

/** Keeps the operational collection snapshot aligned with its shipment, never its costs. */
@Component
class CollectionLink {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    CollectionLink(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}
    Data data(ShipmentRequest request){
        try{
            var form=json.treeToValue(request.formDetails(),ShipmentFormDetails.class);
            if(form.noPickup()||form.pickup()==null)throw ShipmentException.invalidData();
            var p=form.pickup();
            if(p.phone()==null||p.phone().isBlank())throw ShipmentException.invalidData();
            return new Data(request.customerId(),request.shipmentDate(),null,null,
                p.contactName()==null||p.contactName().isBlank()?p.designation():p.contactName(),p.phone(),p.address(),p.postalCode(),p.locality(),p.country().toUpperCase(),request.parcelCount(),request.actualWeightKg(),form.internalNotes());
        }catch(com.fasterxml.jackson.core.JsonProcessingException e){throw ShipmentException.invalidData();}
    }
    void guard(UUID shipmentId){
        var statuses=db.queryForList("SELECT status FROM collection_requests WHERE shipment_id=? FOR UPDATE",String.class,shipmentId);
        if(statuses.stream().anyMatch(s->s.equals("COLLECTED")||s.equals("CANCELLED")))
            throw ShipmentException.conflict("A recolha associada já está finalizada.");
    }
    void sync(ShipmentResponse shipment,ShipmentRequest request,String actor){
        if(db.queryForObject("SELECT count(*) FROM collection_requests WHERE shipment_id=?",Long.class,shipment.id())==0)return;
        var data=data(request);
        db.update("UPDATE collection_requests SET customer_name=?,requested_date=?,data=?::jsonb,version=version+1,updated_at=?,updated_by=? WHERE shipment_id=?",
            shipment.customerName(),data.requestedDate(),encode(data),OffsetDateTime.now(),actor,shipment.id());
    }
    String encode(Data data){try{return json.writeValueAsString(data);}catch(Exception e){throw new IllegalStateException(e);}}
}
