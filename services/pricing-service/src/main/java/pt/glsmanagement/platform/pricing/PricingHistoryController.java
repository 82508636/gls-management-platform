package pt.glsmanagement.platform.pricing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/pricing/plans/{planId}/history")
class PricingHistoryController {
 record Change(String field,String before,String after) {}
 record Event(String actor,java.time.OffsetDateTime changedAt,List<Change> changes) {}
 private final JdbcTemplate db;private final ObjectMapper json;
 PricingHistoryController(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}
 @GetMapping List<Event> list(@PathVariable UUID planId){
  if(Boolean.FALSE.equals(db.queryForObject("select exists(select 1 from pricing_plans where id=?)",Boolean.class,planId)))throw PricingException.notFound();
  return db.query("select actor,changed_at,section,before_data::text,after_data::text from pricing_edit_history where plan_id=? order by id desc limit 200",(rs,i)->{try{var changes=new ArrayList<Change>();flatten(rs.getString(3),rs.getString(4)==null?null:json.readTree(rs.getString(4)),json.readTree(rs.getString(5)),changes);return new Event(rs.getString(1),rs.getObject(2,java.time.OffsetDateTime.class),changes);}catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}},planId);
 }
 static void flatten(String path,JsonNode before,JsonNode after,List<Change> result){if(Objects.equals(before,after))return;if((before!=null&&before.isObject())||(after!=null&&after.isObject())){var names=new TreeSet<String>();if(before!=null&&before.isObject())before.fieldNames().forEachRemaining(names::add);if(after!=null&&after.isObject())after.fieldNames().forEachRemaining(names::add);for(var name:names){if(Set.of("id","plan_id","group_id","owner_customer_id","source_plan_id").contains(name))continue;flatten(path+" · "+name,before==null?null:before.get(name),after==null?null:after.get(name),result);}return;}if((before!=null&&before.isArray())||(after!=null&&after.isArray())){int n=Math.max(before!=null&&before.isArray()?before.size():0,after!=null&&after.isArray()?after.size():0);for(int i=0;i<n;i++)flatten(path+" ["+(i+1)+"]",before!=null&&before.isArray()&&i<before.size()?before.get(i):null,after!=null&&after.isArray()&&i<after.size()?after.get(i):null,result);return;}result.add(new Change(mask(path),mask(value(before)),mask(value(after))));}
 private static String value(JsonNode node){return node==null||node.isNull()?null:node.isValueNode()?node.asText():node.toString();}
 static String mask(String value){if(value==null)return null;int count=(int)value.chars().filter(Character::isDigit).count(),visible=(count+9)/10,seen=0;var result=new StringBuilder(value);for(int i=value.length()-1;i>=0;i--)if(Character.isDigit(value.charAt(i))&&++seen>visible)result.setCharAt(i,'•');return result.toString();}
}
