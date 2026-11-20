package pt.glsmanagement.workforce.collaborator;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.OffsetDateTime;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

@Service @Transactional
class DossierService {
    private final JdbcTemplate db;private final ObjectMapper json;private final CollaboratorRepository collaborators;
    DossierService(JdbcTemplate db,ObjectMapper json,CollaboratorRepository collaborators){this.db=db;this.json=json;this.collaborators=collaborators;}
    private void exists(UUID id){if(!collaborators.existsById(id))throw new ResponseStatusException(NOT_FOUND,"Colaborador não encontrado.");}
    @Transactional(readOnly=true) public DossierData get(UUID id){exists(id);var rows=db.query("select data::text from collaborator_dossiers where collaborator_id=?",(r,n)->decode(r.getString(1)),id);return rows.isEmpty()?DossierData.empty():rows.getFirst();}
    public DossierData save(UUID id,DossierData data,String actor){
        exists(id);data.validateBusinessRules();
        db.update("insert into collaborator_dossiers(collaborator_id,data,updated_by) values (?,?::jsonb,?) on conflict do nothing",id,encode(DossierData.empty()),actor);
        Long version=db.queryForObject("select version from collaborator_dossiers where collaborator_id=? for update",Long.class,id);
        if(version==null||version!=data.version())throw new ResponseStatusException(CONFLICT,"Esta ficha foi alterada noutro separador. Reabra a ficha antes de guardar.");
        var next=data.next();db.update("update collaborator_dossiers set version=?,data=?::jsonb,updated_by=?,updated_at=now() where collaborator_id=?",next.version(),encode(next),actor,id);return next;
    }
    record Document(UUID id,String title,String kind,String mediaType,long size,OffsetDateTime createdAt,String createdBy) {}
    record Download(byte[] content,String mediaType) {}
    @Transactional(readOnly=true) public List<Document> documents(UUID id){exists(id);return db.query("select id,title,kind,media_type,octet_length(content) as size,created_at,created_by from collaborator_documents where collaborator_id=? order by created_at desc",(r,n)->new Document(r.getObject("id",UUID.class),r.getString("title"),r.getString("kind"),r.getString("media_type"),r.getLong("size"),r.getObject("created_at",OffsetDateTime.class),r.getString("created_by")),id);}
    public UUID upload(UUID owner,String title,String kind,byte[] content,String actor){
        exists(owner);DossierData.require(title!=null&&!title.isBlank()&&title.length()<=200,"Indique o título (até 200 caracteres).");
        DossierData.require(Set.of("PAYSLIP","IDENTIFICATION","MEDICAL","OTHER").contains(kind),"Tipo de documento inválido.");
        if(content.length==0||content.length>1048576)throw new ResponseStatusException(PAYLOAD_TOO_LARGE,"Cada ficheiro deve ter entre 1 byte e 1 MiB.");
        String mime=mediaType(content);
        // Serialize upload quotas per collaborator, including when no dossier exists yet.
        db.queryForObject("select id from collaborators where id=? for update",UUID.class,owner);
        Long count=db.queryForObject("select count(*) from collaborator_documents where collaborator_id=?",Long.class,owner);
        DossierData.require(count!=null&&count<100,"Limite de 100 documentos por colaborador atingido.");
        UUID id=UUID.randomUUID();db.update("insert into collaborator_documents(id,collaborator_id,title,kind,media_type,content,created_by) values (?,?,?,?,?,?,?)",id,owner,title.trim(),kind,mime,content,actor);return id;
    }
    static String mediaType(byte[] bytes){
        if(bytes.length>=5&&bytes[0]=='%'&&bytes[1]=='P'&&bytes[2]=='D'&&bytes[3]=='F'&&bytes[4]=='-')return "application/pdf";
        if(bytes.length>=8&&Arrays.equals(Arrays.copyOf(bytes,8),new byte[]{(byte)137,80,78,71,13,10,26,10}))return "image/png";
        if(bytes.length>=3&&(bytes[0]&255)==255&&(bytes[1]&255)==216&&(bytes[2]&255)==255)return "image/jpeg";
        throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"Apenas são aceites ficheiros PDF, PNG ou JPEG.");
    }
    @Transactional(readOnly=true) public Download download(UUID owner,UUID id){exists(owner);var result=db.query("select content,media_type from collaborator_documents where collaborator_id=? and id=?",(r,n)->new Download(r.getBytes(1),r.getString(2)),owner,id);if(result.isEmpty())throw new ResponseStatusException(NOT_FOUND,"Documento não encontrado.");return result.getFirst();}
    public void deleteDocument(UUID owner,UUID id){exists(owner);if(db.update("delete from collaborator_documents where collaborator_id=? and id=?",owner,id)==0)throw new ResponseStatusException(NOT_FOUND,"Documento não encontrado.");}
    private String encode(DossierData data){try{return json.writeValueAsString(data);}catch(Exception e){throw new IllegalStateException("Falha ao serializar ficha.");}}
    private DossierData decode(String data){try{return json.readValue(data,DossierData.class);}catch(Exception e){throw new IllegalStateException("Falha ao ler ficha.");}}
}
