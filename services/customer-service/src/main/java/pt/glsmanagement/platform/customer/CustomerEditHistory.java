package pt.glsmanagement.platform.customer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
class CustomerEditHistory {
    record Change(String field,String before,String after) {}
    record Event(String actor,java.time.OffsetDateTime changedAt,List<Change> changes) {}
    private final JdbcTemplate db;private final ObjectMapper mapper;
    CustomerEditHistory(JdbcTemplate db,ObjectMapper mapper){this.db=db;this.mapper=mapper;}
    void record(UUID customerId,CustomerResponse before,CustomerResponse after){
        JsonNode old=mapper.valueToTree(before), next=mapper.valueToTree(after);
        var changes=new ArrayList<Change>();
        old.fieldNames().forEachRemaining(field->{if(!Set.of("id","createdAt","updatedAt").contains(field)&&!Objects.equals(old.get(field),next.get(field)))changes.add(new Change(field,value(old.get(field)),value(next.get(field))));});
        if(changes.isEmpty())return;
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        if(!(authentication instanceof JwtAuthenticationToken jwt))throw new IllegalStateException("A identidade do utilizador é necessária para registar alterações.");
        String actor=jwt.getToken().getClaimAsString("preferred_username");if(actor==null||actor.isBlank())actor=jwt.getToken().getSubject();
        try{db.update("insert into customer_edit_history(customer_id,actor,changes) values(?,?,?::jsonb)",customerId,actor,mapper.writeValueAsString(changes));}
        catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException("Não foi possível guardar o histórico.",e);}
    }
    List<Event> list(UUID customerId){return db.query("select actor,changed_at,changes::text from customer_edit_history where customer_id=? order by id desc limit 200",(rs,i)->{
        try{var changes=mapper.readValue(rs.getString(3),new com.fasterxml.jackson.core.type.TypeReference<List<Change>>(){}).stream().map(c->new Change(c.field(),mask(c.before()),mask(c.after()))).toList();return new Event(rs.getString(1),rs.getObject(2,java.time.OffsetDateTime.class),changes);}
        catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
    },customerId);}
    private static String value(JsonNode node){return node==null||node.isNull()?null:node.asText();}
    static String mask(String value){if(value==null)return null;int count=(int)value.chars().filter(Character::isDigit).count(),visible=(count+9)/10,seen=0;var result=new StringBuilder(value);for(int i=value.length()-1;i>=0;i--){if(Character.isDigit(value.charAt(i))&&++seen>visible)result.setCharAt(i,'•');}return result.toString();}
}
