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
import java.util.*;

@RestController @RequestMapping("/api/suppliers/{supplierId}/documents")
class SupplierDocumentController {
 private final JdbcTemplate db; SupplierDocumentController(JdbcTemplate db){this.db=db;}
 @ExceptionHandler(ResponseStatusException.class) ResponseEntity<Map<String,String>> failure(ResponseStatusException e){return ResponseEntity.status(e.getStatusCode()).body(Map.of("message","Não foi possível validar o documento."));}
 record Start(@NotBlank @Size(max=200) String designation,@NotBlank @Pattern(regexp="CONTRACT") String category,@Size(max=200) String reference,@NotBlank @Size(max=255) String filename,@Min(1) @Max(10485760) int size){}
 record Chunk(@Min(0) int offset,@NotBlank @Size(max=720000) String content){}
 @GetMapping @Transactional(readOnly=true) List<Map<String,Object>> list(@PathVariable UUID supplierId){
  supplier(supplierId);
  return db.queryForList("SELECT id,designation,'CONTRACT' AS category,reference,filename,'OWN' AS source,created_at AS \"createdAt\",created_by AS \"createdBy\" FROM supplier_documents WHERE supplier_id=? AND completed UNION ALL SELECT c.id,c.certificate_type,'CERTIFICATE',c.reference,c.document_name,'CERTIFICATE',h.changed_at,h.changed_by FROM supplier_certificates c JOIN LATERAL (SELECT changed_at,changed_by FROM supplier_certificate_history WHERE certificate_id=c.id AND action='DOCUMENT' ORDER BY version DESC LIMIT 1) h ON true WHERE c.supplier_id=? AND c.document_content IS NOT NULL UNION ALL SELECT i.id,'Fatura','INVOICE',i.reference,i.document_name,'INVOICE',i.created_at,i.created_by FROM supplier_invoices i WHERE i.supplier_id=? AND i.document_content IS NOT NULL ORDER BY \"createdAt\" DESC",supplierId,supplierId,supplierId);
 }
 @PostMapping @ResponseStatus(HttpStatus.CREATED) @Transactional Map<String,UUID> start(@PathVariable UUID supplierId,@Valid @RequestBody Start s,@RequestHeader("Idempotency-Key") String key,@AuthenticationPrincipal Jwt jwt){
  supplier(supplierId);if(!s.filename().toLowerCase(Locale.ROOT).endsWith(".pdf"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  UUID id=UUID.randomUUID();db.update("INSERT INTO supplier_documents(id,supplier_id,designation,category,reference,filename,expected_size,created_by) VALUES(?,?,?,?,?,?,?,?)",id,supplierId,s.designation().trim(),s.category(),s.reference()==null?"":s.reference().trim(),s.filename().trim(),s.size(),actor(jwt));return Map.of("id",id);
 }
 @PutMapping("/{id}/chunks") @Transactional Map<String,Integer> chunk(@PathVariable UUID supplierId,@PathVariable UUID id,@Valid @RequestBody Chunk chunk,@RequestHeader("Idempotency-Key") String key){
  byte[] bytes;try{bytes=Base64.getDecoder().decode(chunk.content());}catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}if(bytes.length==0||bytes.length>524288)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  int changed=db.update("UPDATE supplier_documents SET content=content || ? WHERE supplier_id=? AND id=? AND completed=false AND octet_length(content)=? AND octet_length(content)+? <= expected_size",bytes,supplierId,id,chunk.offset(),bytes.length);if(changed!=1)throw new ResponseStatusException(HttpStatus.CONFLICT);return Map.of("received",chunk.offset()+bytes.length);
 }
 @PostMapping("/{id}/complete") @Transactional Map<String,Boolean> complete(@PathVariable UUID supplierId,@PathVariable UUID id,@RequestHeader("Idempotency-Key") String key){
  int changed=db.update("UPDATE supplier_documents SET completed=true WHERE supplier_id=? AND id=? AND completed=false AND octet_length(content)=expected_size AND substring(content from 1 for 5)=decode('255044462d','hex')",supplierId,id);if(changed!=1)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);return Map.of("ok",true);
 }
 @GetMapping("/{id}/content") @Transactional(readOnly=true) ResponseEntity<byte[]> download(@PathVariable UUID supplierId,@PathVariable UUID id){
  var rows=db.queryForList("SELECT content FROM supplier_documents WHERE supplier_id=? AND id=? AND completed",supplierId,id);if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff").header("Content-Security-Policy","default-src 'none'; sandbox").header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"documento-"+id+".pdf\"").contentType(MediaType.APPLICATION_PDF).body((byte[])rows.get(0).get("content"));
 }
 @DeleteMapping("/{id}") @Transactional Map<String,Boolean> delete(@PathVariable UUID supplierId,@PathVariable UUID id){if(db.update("DELETE FROM supplier_documents WHERE supplier_id=? AND id=?",supplierId,id)!=1)throw new ResponseStatusException(HttpStatus.NOT_FOUND);return Map.of("ok",true);}
 private void supplier(UUID id){if(db.queryForObject("SELECT count(*) FROM suppliers WHERE id=?",Long.class,id)==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND);}
 private static String actor(Jwt jwt){return Optional.ofNullable(jwt.getClaimAsString("preferred_username")).orElse(jwt.getSubject());}
}
