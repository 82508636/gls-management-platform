package pt.glsmanagement.platform.servicecatalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/suppliers/{supplierId}/history")
class SupplierHistoryController {
 record Change(String field,String before,String after) {}
 record Event(String actor,java.time.OffsetDateTime changedAt,List<Change> changes) {}
 private final JdbcTemplate db;private final ObjectMapper json;private final SupplierService suppliers;
 SupplierHistoryController(JdbcTemplate db,ObjectMapper json,SupplierService suppliers){this.db=db;this.json=json;this.suppliers=suppliers;}
 @GetMapping List<Event> list(@PathVariable UUID supplierId){suppliers.get(supplierId);return db.query("select actor,changed_at,before_data::text,after_data::text from supplier_edit_history where supplier_id=? order by id desc limit 200",(rs,i)->{try{var changes=new ArrayList<Change>();flatten("",json.readTree(rs.getString(3)),json.readTree(rs.getString(4)),changes);return new Event(rs.getString(1),rs.getObject(2,java.time.OffsetDateTime.class),changes);}catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}},supplierId);}
 static void flatten(String path,JsonNode before,JsonNode after,List<Change> result){if(Objects.equals(before,after))return;if((before!=null&&before.isObject())||(after!=null&&after.isObject())){var names=new TreeSet<String>();if(before!=null&&before.isObject())before.fieldNames().forEachRemaining(names::add);if(after!=null&&after.isObject())after.fieldNames().forEachRemaining(names::add);for(var name:names)flatten(path.isEmpty()?name:path+"."+name,before==null?null:before.get(name),after==null?null:after.get(name),result);return;}result.add(new Change(path,mask(value(before)),mask(value(after))));}
 private static String value(JsonNode node){return node==null||node.isNull()?null:node.isValueNode()?node.asText():node.toString();}
 static String mask(String value){if(value==null)return null;int count=(int)value.chars().filter(Character::isDigit).count(),visible=(count+9)/10,seen=0;var result=new StringBuilder(value);for(int i=value.length()-1;i>=0;i--)if(Character.isDigit(value.charAt(i))&&++seen>visible)result.setCharAt(i,'•');return result.toString();}
}
