package pt.glsmanagement.platform.customer;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/customers/{customerId}/monthly-agreements")
class MonthlyAgreementController {
    record Input(@NotBlank @Size(max=200) String designation,@NotBlank @Pattern(regexp="FIXED|VARIABLE") String type,
                 @NotNull LocalDate startDate,@NotNull LocalDate endDate,
                 @NotNull @DecimalMin("0") @Digits(integer=10,fraction=2) BigDecimal monthlyAmount,
                 @NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer=3,fraction=2) BigDecimal vatPercent,
                 boolean active,@Min(0) long revision) {}
    record Agreement(UUID id,UUID customerId,String designation,String type,LocalDate startDate,LocalDate endDate,
                     BigDecimal monthlyAmount,BigDecimal vatPercent,boolean active,long revision,
                     OffsetDateTime createdAt,String createdBy,OffsetDateTime updatedAt,String updatedBy) {}
    private final JdbcTemplate db; private final ObjectMapper json;
    MonthlyAgreementController(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}
    private static final String SELECT="select id,customer_id,designation,agreement_type,start_date,end_date,monthly_amount,vat_percent,active,revision,created_at,created_by,updated_at,updated_by from customer_monthly_agreements";
    private Agreement row(java.sql.ResultSet r,int i)throws java.sql.SQLException{return new Agreement(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),r.getString(4),r.getObject(5,LocalDate.class),r.getObject(6,LocalDate.class),r.getBigDecimal(7),r.getBigDecimal(8),r.getBoolean(9),r.getLong(10),r.getObject(11,OffsetDateTime.class),r.getString(12),r.getObject(13,OffsetDateTime.class),r.getString(14));}
    private void customer(UUID id){if(Boolean.FALSE.equals(db.queryForObject("select exists(select 1 from customers where id=?)",Boolean.class,id)))throw new ResponseStatusException(HttpStatus.NOT_FOUND);}
    private Agreement find(UUID customerId,UUID id){return db.query(SELECT+" where customer_id=? and id=?",this::row,customerId,id).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));}
    @GetMapping @Transactional(readOnly=true) List<Agreement> list(@PathVariable UUID customerId){customer(customerId);return db.query(SELECT+" where customer_id=? order by start_date desc, id",this::row,customerId);}
    @GetMapping("/{id}") @Transactional(readOnly=true) Agreement get(@PathVariable UUID customerId,@PathVariable UUID id){return find(customerId,id);}
    @PostMapping @ResponseStatus(HttpStatus.CREATED) @Transactional Agreement create(@PathVariable UUID customerId,@Valid @RequestBody Input input,@AuthenticationPrincipal Jwt jwt){
        validate(input);customer(customerId);var id=UUID.randomUUID();var actor=actor(jwt);
        db.update("insert into customer_monthly_agreements(id,customer_id,designation,agreement_type,start_date,end_date,monthly_amount,vat_percent,active,created_by,updated_by) values(?,?,?,?,?,?,?,?,?,?,?)",id,customerId,input.designation().trim(),input.type(),input.startDate(),input.endDate(),input.monthlyAmount(),input.vatPercent(),input.active(),actor,actor);
        var result=find(customerId,id);audit(customerId,id,null,result,actor);return result;
    }
    @PutMapping("/{id}") @Transactional Agreement update(@PathVariable UUID customerId,@PathVariable UUID id,@Valid @RequestBody Input input,@AuthenticationPrincipal Jwt jwt){
        validate(input);var before=find(customerId,id);var actor=actor(jwt);
        int changed=db.update("update customer_monthly_agreements set designation=?,agreement_type=?,start_date=?,end_date=?,monthly_amount=?,vat_percent=?,active=?,revision=revision+1,updated_at=now(),updated_by=? where customer_id=? and id=? and revision=?",input.designation().trim(),input.type(),input.startDate(),input.endDate(),input.monthlyAmount(),input.vatPercent(),input.active(),actor,customerId,id,input.revision());
        if(changed!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"A avença foi alterada. Atualize a ficha.");
        var result=find(customerId,id);audit(customerId,id,before,result,actor);return result;
    }
    private static void validate(Input input){if(input.endDate().isBefore(input.startDate()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A data de fim não pode ser anterior ao início.");}
    private void audit(UUID customerId,UUID id,Agreement before,Agreement after,String actor){try{db.update("insert into customer_monthly_agreement_audit(customer_id,agreement_id,before_data,after_data,changed_by) values(?,?,?::jsonb,?::jsonb,?)",customerId,id,before==null?null:json.writeValueAsString(before),json.writeValueAsString(after),actor);}catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}}
    private static String actor(Jwt jwt){var name=jwt.getClaimAsString("preferred_username");return name==null||name.isBlank()?jwt.getSubject():name;}
}
