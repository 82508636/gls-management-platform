package pt.glsmanagement.platform.servicecatalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
@RequestMapping("/api/suppliers/{supplierId}/addresses")
class SupplierAddressController {
    private final JdbcTemplate db;
    SupplierAddressController(JdbcTemplate db){this.db=db;}
    @ExceptionHandler(ResponseStatusException.class) ResponseEntity<Map<String,String>> status(ResponseStatusException e){return ResponseEntity.status(e.getStatusCode()).body(Map.of("message","Não foi possível guardar ou encontrar a morada."));}
    record Address(@NotBlank @Size(max=200) String designation,@NotBlank @Pattern(regexp="BILLING|OPERATION|OTHER") String type,
        @NotBlank @Size(max=300) String street,@NotBlank @Size(max=20) String postalCode,@NotBlank @Size(max=120) String locality,
        @NotBlank @Pattern(regexp="[A-Z]{2}") String country,@Size(max=200) String contactName,@Size(max=30) String phone,
        @Email @Size(max=200) String email,boolean primary,boolean active,@Min(0) Long version) {}
    private static final String SELECT="SELECT id, designation, address_type AS type, street, postal_code AS \"postalCode\", locality, country, contact_name AS \"contactName\", phone, email, is_primary AS \"primary\", active, version FROM supplier_addresses";
    @GetMapping @Transactional(readOnly=true) List<Map<String,Object>> list(@PathVariable UUID supplierId){
        requireSupplier(supplierId);return db.queryForList(SELECT+" WHERE supplier_id=? ORDER BY active DESC,is_primary DESC,lower(designation),id",supplierId);
    }
    @PostMapping @ResponseStatus(HttpStatus.CREATED) @Transactional Map<String,Object> create(@PathVariable UUID supplierId,@Valid @RequestBody Address a,@AuthenticationPrincipal Jwt jwt){
        requireSupplier(supplierId);var id=UUID.randomUUID();String actor=actor(jwt);
        db.update("INSERT INTO supplier_addresses(id,supplier_id,designation,address_type,street,postal_code,locality,country,contact_name,phone,email,is_primary,active,created_by,updated_by) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",id,supplierId,a.designation().trim(),a.type(),a.street().trim(),a.postalCode().trim(),a.locality().trim(),a.country(),clean(a.contactName()),clean(a.phone()),clean(a.email()),a.primary(),a.active(),actor,actor);
        return find(supplierId,id);
    }
    @PutMapping("/{id}") @Transactional Map<String,Object> update(@PathVariable UUID supplierId,@PathVariable UUID id,@Valid @RequestBody Address a,@AuthenticationPrincipal Jwt jwt){
        if(a.version()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        int n=db.update("UPDATE supplier_addresses SET designation=?,address_type=?,street=?,postal_code=?,locality=?,country=?,contact_name=?,phone=?,email=?,is_primary=?,active=?,version=version+1,updated_at=CURRENT_TIMESTAMP,updated_by=? WHERE supplier_id=? AND id=? AND version=?",a.designation().trim(),a.type(),a.street().trim(),a.postalCode().trim(),a.locality().trim(),a.country(),clean(a.contactName()),clean(a.phone()),clean(a.email()),a.primary(),a.active(),actor(jwt),supplierId,id,a.version());
        if(n==0){if(db.queryForObject("SELECT count(*) FROM supplier_addresses WHERE supplier_id=? AND id=?",Long.class,supplierId,id)==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND);throw new ResponseStatusException(HttpStatus.CONFLICT);}
        return find(supplierId,id);
    }
    private Map<String,Object> find(UUID supplier,UUID id){return db.queryForMap(SELECT+" WHERE supplier_id=? AND id=?",supplier,id);}
    private void requireSupplier(UUID id){if(db.queryForObject("SELECT count(*) FROM suppliers WHERE id=?",Long.class,id)==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND);}
    private static String clean(String s){return s==null?"":s.trim();}
    private static String actor(Jwt jwt){return Optional.ofNullable(jwt.getClaimAsString("preferred_username")).orElse(jwt.getSubject());}
}
