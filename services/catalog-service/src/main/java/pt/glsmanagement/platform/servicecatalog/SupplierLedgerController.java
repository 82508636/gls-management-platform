package pt.glsmanagement.platform.servicecatalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@RestController @RequestMapping("/api/suppliers/{supplierId}/ledger")
class SupplierLedgerController {
 private final JdbcTemplate db; SupplierLedgerController(JdbcTemplate db){this.db=db;}
 @ExceptionHandler(ResponseStatusException.class) ResponseEntity<Map<String,String>> failure(ResponseStatusException e){return ResponseEntity.status(e.getStatusCode()).body(Map.of("message","Não foi possível validar o movimento."));}
 @ExceptionHandler(DataIntegrityViolationException.class) ResponseEntity<Map<String,String>> duplicate(){return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message","Já existe um documento com esta referência."));}
 record Invoice(@NotBlank @Size(max=100) String reference,@NotBlank @Pattern(regexp="INVOICE") String documentType,@NotNull LocalDate documentDate,@NotNull LocalDate dueDate,@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=12,fraction=2) BigDecimal total,@Size(max=255) String documentName,@Size(max=1400000) String documentContent){}
 record Allocation(@NotNull UUID invoiceId,@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=12,fraction=2) BigDecimal amount){}
 record Payment(@Size(max=100) String receiptNumber,@NotNull LocalDate paymentDate,@NotBlank @Pattern(regexp="TRANSFER|CASH|CARD|CHEQUE|OTHER") String method,@Size(max=200) String bank,@Size(max=2000) String notes,@NotEmpty @Size(max=100) List<@NotNull @Valid Allocation> allocations){}
 @GetMapping @Transactional(readOnly=true) Map<String,Object> get(@PathVariable UUID supplierId){
  supplier(supplierId);
  var invoices=db.queryForList("SELECT i.id,i.reference,i.document_type AS \"documentType\",i.document_date AS \"documentDate\",i.due_date AS \"dueDate\",i.document_name AS \"documentName\",i.total,COALESCE(sum(a.amount),0) AS paid,(i.total-COALESCE(sum(a.amount),0)) AS outstanding,i.created_by AS \"createdBy\",i.created_at AS \"createdAt\" FROM supplier_invoices i LEFT JOIN supplier_payment_allocations a ON a.invoice_id=i.id WHERE i.supplier_id=? GROUP BY i.id ORDER BY i.document_date DESC,i.id",supplierId);
  var payments=db.queryForList("SELECT id,receipt_number AS \"receiptNumber\",payment_date AS \"paymentDate\",method,bank,notes,total,created_at AS \"createdAt\",created_by AS \"createdBy\" FROM supplier_payments WHERE supplier_id=? ORDER BY payment_date DESC,id",supplierId);
  BigDecimal total=BigDecimal.ZERO,paid=BigDecimal.ZERO;for(var row:invoices){total=total.add((BigDecimal)row.get("total"));paid=paid.add((BigDecimal)row.get("paid"));}
  return Map.of("invoices",invoices,"payments",payments,"total",total,"paid",paid,"outstanding",total.subtract(paid));
 }
 @PostMapping("/invoices") @ResponseStatus(HttpStatus.CREATED) @Transactional Map<String,UUID> invoice(@PathVariable UUID supplierId,@Valid @RequestBody Invoice input,@RequestHeader("Idempotency-Key") String key,@AuthenticationPrincipal Jwt jwt){
  supplier(supplierId);byte[] content=null;String mime=null,name=null;
  if(input.documentContent()!=null||input.documentName()!=null){if(input.documentName()==null||input.documentName().isBlank()||input.documentContent()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);try{content=Base64.getDecoder().decode(input.documentContent());}catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}if(content.length==0||content.length>1048576)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
   mime=content.length>=5&&content[0]=='%'&&content[1]=='P'&&content[2]=='D'&&content[3]=='F'&&content[4]=='-'?"application/pdf":content.length>=8&&content[0]==(byte)0x89&&content[1]=='P'&&content[2]=='N'&&content[3]=='G'&&content[4]==13&&content[5]==10&&content[6]==26&&content[7]==10?"image/png":content.length>=3&&content[0]==(byte)0xff&&content[1]==(byte)0xd8&&content[2]==(byte)0xff?"image/jpeg":null;if(mime==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);name=input.documentName().trim();}
  UUID id=UUID.randomUUID();db.update("INSERT INTO supplier_invoices(id,supplier_id,reference,document_type,document_date,due_date,total,created_by,document_name,document_type_mime,document_content) VALUES(?,?,?,?,?,?,?,?,?,?,?)",id,supplierId,input.reference().trim(),input.documentType(),input.documentDate(),input.dueDate(),input.total(),actor(jwt),name,mime,content);return Map.of("id",id);
 }
 @GetMapping("/invoices/{id}/document") @Transactional(readOnly=true) ResponseEntity<byte[]> invoiceDocument(@PathVariable UUID supplierId,@PathVariable UUID id){var rows=db.queryForList("SELECT document_type_mime,document_content FROM supplier_invoices WHERE supplier_id=? AND id=? AND document_content IS NOT NULL",supplierId,id);if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);var row=rows.get(0);String type=(String)row.get("document_type_mime"),ext=type.equals("application/pdf")?"pdf":type.equals("image/png")?"png":"jpg";return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"fatura-"+id+"."+ext+"\"").contentType(MediaType.parseMediaType(type)).body((byte[])row.get("document_content"));}
 @PostMapping("/payments") @ResponseStatus(HttpStatus.CREATED) @Transactional Map<String,UUID> payment(@PathVariable UUID supplierId,@Valid @RequestBody Payment input,@RequestHeader("Idempotency-Key") String key,@AuthenticationPrincipal Jwt jwt){
  supplier(supplierId);var ids=new HashSet<UUID>();for(var a:input.allocations())if(!ids.add(a.invoiceId()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  var ordered=input.allocations().stream().sorted(Comparator.comparing(a->a.invoiceId().toString())).toList();BigDecimal total=BigDecimal.ZERO;
  for(var a:ordered){var matches=db.queryForList("SELECT total FROM supplier_invoices WHERE supplier_id=? AND id=? FOR UPDATE",supplierId,a.invoiceId());if(matches.isEmpty())throw new ResponseStatusException(HttpStatus.BAD_REQUEST);var paid=db.queryForObject("SELECT COALESCE(sum(amount),0) FROM supplier_payment_allocations WHERE invoice_id=?",BigDecimal.class,a.invoiceId());if(a.amount().compareTo(((BigDecimal)matches.get(0).get("total")).subtract(paid))>0)throw new ResponseStatusException(HttpStatus.CONFLICT);total=total.add(a.amount());}
  UUID id=UUID.randomUUID();db.update("INSERT INTO supplier_payments(id,supplier_id,receipt_number,payment_date,method,bank,notes,total,created_by) VALUES(?,?,?,?,?,?,?,?,?)",id,supplierId,clean(input.receiptNumber()),input.paymentDate(),input.method(),clean(input.bank()),clean(input.notes()),total,actor(jwt));for(var a:ordered)db.update("INSERT INTO supplier_payment_allocations(payment_id,invoice_id,amount) VALUES(?,?,?)",id,a.invoiceId(),a.amount());return Map.of("id",id);
 }
 private void supplier(UUID id){if(db.queryForObject("SELECT count(*) FROM suppliers WHERE id=?",Long.class,id)==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND);}
 private static String clean(String s){return s==null?"":s.trim();}private static String actor(Jwt jwt){return Optional.ofNullable(jwt.getClaimAsString("preferred_username")).orElse(jwt.getSubject());}
}
