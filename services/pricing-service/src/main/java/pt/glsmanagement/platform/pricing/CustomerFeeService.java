package pt.glsmanagement.platform.pricing;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;

@Service
class CustomerFeeService {
    record Entry(@NotNull @Valid CustomerFeeOverrides.RuleKey key,
                 @NotNull @DecimalMin("0") @DecimalMax("99999999") @Digits(integer=8,fraction=4) BigDecimal price) {}
    record Change(@Min(0) long revision, @Min(0) long feeVersion, @NotNull @Size(max=200) List<@NotNull @Valid Entry> entries) {}
    record Snapshot(UUID feeId, long feeVersion, long revision, List<Entry> entries, String updatedBy, java.time.OffsetDateTime updatedAt) {}
    private final JdbcTemplate db; private final ObjectMapper mapper; private final CustomerPricing customers; private final ServicePrices prices;
    CustomerFeeService(JdbcTemplate db,ObjectMapper mapper,CustomerPricing customers,ServicePrices prices){this.db=db;this.mapper=mapper;this.customers=customers;this.prices=prices;}
    @Transactional(readOnly=true) Snapshot get(UUID customerId,UUID feeId){customers.customer(customerId);return read(customerId,feeId);}
    Snapshot read(UUID customerId,UUID feeId){
        var rows=db.query("select fee_version,revision,overrides::text,updated_by,updated_at from customer_fee_overrides where customer_id=? and fee_id=?",(rs,i)->{
            try{return new Snapshot(feeId,rs.getLong(1),rs.getLong(2),mapper.readValue(rs.getString(3),new TypeReference<List<Entry>>(){}),rs.getString(4),rs.getObject(5,java.time.OffsetDateTime.class));}
            catch(Exception e){throw new IllegalStateException("Não foi possível ler os valores personalizados.",e);}
        },customerId,feeId);
        return rows.isEmpty()?new Snapshot(feeId,0,0,List.of(),null,null):rows.getFirst();
    }
    @Transactional Snapshot save(UUID customerId,UUID feeId,Change change,String actor){
        customers.customer(customerId);
        var fee=prices.fee(feeId);
        if(fee.version()!=change.feeVersion())throw PricingException.calculationInvalid("A taxa geral foi alterada. Atualize antes de guardar.");
        var keys=new HashSet<CustomerFeeOverrides.RuleKey>();
        var valid=fee.configuration().priceRules().stream().map(CustomerFeeOverrides.RuleKey::of).collect(java.util.stream.Collectors.toSet());
        for(var entry:change.entries())if(!valid.contains(entry.key())||!keys.add(entry.key()))throw PricingException.calculationInvalid("As regras da taxa foram alteradas ou repetidas.");
        var before=read(customerId,feeId);
        try{
            String data=mapper.writeValueAsString(change.entries());
            int changed=change.revision()==0?db.update("insert into customer_fee_overrides(customer_id,fee_id,fee_version,revision,overrides,updated_by) values(?,?,?,1,?::jsonb,?) on conflict do nothing",customerId,feeId,change.feeVersion(),data,actor)
                    :db.update("update customer_fee_overrides set fee_version=?,revision=revision+1,overrides=?::jsonb,updated_by=?,updated_at=now() where customer_id=? and fee_id=? and revision=?",change.feeVersion(),data,actor,customerId,feeId,change.revision());
            if(changed!=1)throw PricingException.calculationInvalid("A personalização foi alterada. Atualize antes de guardar.");
            db.update("insert into customer_fee_override_audit(customer_id,fee_id,before_data,after_data,changed_by) values(?,?,?::jsonb,?::jsonb,?)",customerId,feeId,mapper.writeValueAsString(before),mapper.writeValueAsString(read(customerId,feeId)),actor);
            return read(customerId,feeId);
        }catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException("Não foi possível guardar a personalização.",e);}
    }
    AutomaticFee.Fee apply(UUID customerId,AutomaticFee.Fee fee){
        if(customerId==null)return fee;
        var value=read(customerId,fee.id());
        if(value.entries().isEmpty())return fee;
        if(value.feeVersion()!=fee.version())throw PricingException.calculationInvalid("A taxa geral foi alterada. Reveja os valores personalizados do cliente antes de calcular.");
        var overrides=new HashMap<CustomerFeeOverrides.RuleKey,BigDecimal>();
        value.entries().forEach(entry->overrides.put(entry.key(),entry.price()));
        return CustomerFeeOverrides.apply(fee,overrides);
    }
}
