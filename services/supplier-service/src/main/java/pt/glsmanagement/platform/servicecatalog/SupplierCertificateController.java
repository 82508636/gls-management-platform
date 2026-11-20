package pt.glsmanagement.platform.servicecatalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.*;

@RestController @RequestMapping("/api/suppliers/{supplierId}/certificates")
class SupplierCertificateController {
 private final JdbcTemplate db;
 SupplierCertificateController(JdbcTemplate db){this.db=db;}
 @ExceptionHandler(ResponseStatusException.class) ResponseEntity<Map<String,String>> status(ResponseStatusException e){return ResponseEntity.status(e.getStatusCode()).body(Map.of("message","Não foi possível validar ou encontrar o certificado."));}
 record Certificate(@NotBlank @Size(max=200) String type,@Size(max=200) String reference,LocalDate issuedOn,LocalDate expiresOn,@NotNull @Min(0) @Max(3650) Integer warningDays,@Size(max=2000) String notes,@Min(0) Long version) {}
 record Document(@NotBlank @Size(max=255) String name,@NotBlank @Size(max=1400000) String content,@NotNull @Min(0) Long version) {}
 private static final String SELECT="SELECT id,certificate_type AS type,reference,issued_on AS \"issuedOn\",expires_on AS \"expiresOn\",warning_days AS \"warningDays\",notes,document_name AS \"documentName\",version,created_at AS \"createdAt\",created_by AS \"createdBy\",updated_at AS \"updatedAt\",updated_by AS \"updatedBy\" FROM supplier_certificates";
 @GetMapping @Transactional(readOnly=true) List<Map<String,Object>> list(@PathVariable UUID supplierId){supplier(supplierId);return db.queryForList(SELECT+" WHERE supplier_id=? ORDER BY lower(certificate_type),id",supplierId);}
 @GetMapping("/{id}/history") @Transactional(readOnly=true) List<Map<String,Object>> history(@PathVariable UUID supplierId,@PathVariable UUID id){find(supplierId,id);return db.queryForList("SELECT version,action,changed_at AS \"changedAt\",changed_by AS \"changedBy\",details::text AS details FROM supplier_certificate_history WHERE certificate_id=? ORDER BY version DESC",id);}
 @PostMapping @ResponseStatus(HttpStatus.CREATED) @Transactional Map<String,Object> create(@PathVariable UUID supplierId,@Valid @RequestBody Certificate c,@AuthenticationPrincipal Jwt jwt){
  supplier(supplierId);validate(c);UUID id=UUID.randomUUID();String actor=actor(jwt);
  db.update("INSERT INTO supplier_certificates(id,supplier_id,certificate_type,reference,issued_on,expires_on,warning_days,notes,created_by,updated_by) VALUES(?,?,?,?,?,?,?,?,?,?)",id,supplierId,c.type().trim(),clean(c.reference()),c.issuedOn(),c.expiresOn(),c.warningDays(),clean(c.notes()),actor,actor);audit(id,"CREATED",actor);return find(supplierId,id);
 }
 @PutMapping("/{id}") @Transactional Map<String,Object> update(@PathVariable UUID supplierId,@PathVariable UUID id,@Valid @RequestBody Certificate c,@AuthenticationPrincipal Jwt jwt){
  validate(c);if(c.version()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);String actor=actor(jwt);
  int n=db.update("UPDATE supplier_certificates SET certificate_type=?,reference=?,issued_on=?,expires_on=?,warning_days=?,notes=?,version=version+1,updated_at=now(),updated_by=? WHERE supplier_id=? AND id=? AND version=?",c.type().trim(),clean(c.reference()),c.issuedOn(),c.expiresOn(),c.warningDays(),clean(c.notes()),actor,supplierId,id,c.version());check(n,supplierId,id);audit(id,"UPDATED",actor);return find(supplierId,id);
 }
 @PutMapping("/{id}/document") @Transactional Map<String,Object> document(@PathVariable UUID supplierId,@PathVariable UUID id,@Valid @RequestBody Document doc,@AuthenticationPrincipal Jwt jwt){
  byte[] bytes;try{bytes=Base64.getDecoder().decode(doc.content());}catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
  if(bytes.length==0||bytes.length>1048576)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  String media=bytes.length>=5&&bytes[0]=='%'&&bytes[1]=='P'&&bytes[2]=='D'&&bytes[3]=='F'&&bytes[4]=='-'?"application/pdf":bytes.length>=8&&bytes[0]==(byte)0x89&&bytes[1]=='P'&&bytes[2]=='N'&&bytes[3]=='G'&&bytes[4]==13&&bytes[5]==10&&bytes[6]==26&&bytes[7]==10?"image/png":bytes.length>=3&&bytes[0]==(byte)0xff&&bytes[1]==(byte)0xd8&&bytes[2]==(byte)0xff?"image/jpeg":null;
  if(media==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);String actor=actor(jwt);
  int n=db.update("UPDATE supplier_certificates SET document_name=?,document_type=?,document_content=?,version=version+1,updated_at=now(),updated_by=? WHERE supplier_id=? AND id=? AND version=?",doc.name().trim(),media,bytes,actor,supplierId,id,doc.version());check(n,supplierId,id);audit(id,"DOCUMENT",actor);return find(supplierId,id);
 }
 @GetMapping("/{id}/document") @Transactional(readOnly=true) ResponseEntity<byte[]> download(@PathVariable UUID supplierId,@PathVariable UUID id){
  var rows=db.queryForList("SELECT document_content,document_type FROM supplier_certificates WHERE supplier_id=? AND id=? AND document_content IS NOT NULL",supplierId,id);if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);var row=rows.get(0);String type=(String)row.get("document_type"),ext=type.equals("application/pdf")?"pdf":type.equals("image/png")?"png":"jpg";
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"certificado-"+id+"."+ext+"\"").contentType(MediaType.parseMediaType(type)).body((byte[])row.get("document_content"));
 }
 private void validate(Certificate c){if(c.issuedOn()!=null&&c.expiresOn()!=null&&c.expiresOn().isBefore(c.issuedOn()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
 private void check(int n,UUID supplier,UUID id){if(n==0){find(supplier,id);throw new ResponseStatusException(HttpStatus.CONFLICT);}}
 private Map<String,Object> find(UUID supplier,UUID id){return db.query(SELECT+" WHERE supplier_id=? AND id=?",(rs,i)->{var m=new LinkedHashMap<String,Object>();var md=rs.getMetaData();for(int j=1;j<=md.getColumnCount();j++)m.put(md.getColumnLabel(j),rs.getObject(j));return m;},supplier,id).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));}
 private void supplier(UUID id){if(db.queryForObject("SELECT count(*) FROM suppliers WHERE id=?",Long.class,id)==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND);}
 private void audit(UUID id,String action,String actor){db.update("INSERT INTO supplier_certificate_history(id,certificate_id,version,action,changed_by,details) SELECT ?,id,version,?,?,jsonb_build_object('type',certificate_type,'reference',reference,'issuedOn',issued_on,'expiresOn',expires_on,'warningDays',warning_days,'notes',notes,'documentName',document_name) FROM supplier_certificates WHERE id=?",UUID.randomUUID(),action,actor,id);}
 private static String clean(String s){return s==null?"":s.trim();} private static String actor(Jwt jwt){return Optional.ofNullable(jwt.getClaimAsString("preferred_username")).orElse(jwt.getSubject());}
}
