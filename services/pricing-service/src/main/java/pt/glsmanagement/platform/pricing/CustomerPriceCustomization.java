package pt.glsmanagement.platform.pricing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CustomerPriceCustomization {
    record Change(@NotNull UUID planId, @Min(1) long assignmentRevision, @NotNull @Valid ServicePrices.Grid grid) {}
    record Result(CustomerPricing.Assignment assignment, ServicePrices.Saved saved) {}
    private final JdbcTemplate jdbc;
    private final CustomerPricing assignments;
    private final ServicePrices prices;
    CustomerPriceCustomization(JdbcTemplate jdbc,CustomerPricing assignments,ServicePrices prices){this.jdbc=jdbc;this.assignments=assignments;this.prices=prices;}

    @Transactional
    Result save(UUID customerId,String groupId,Change input,String actor){
        assignments.customer(customerId);
        jdbc.queryForList("select customer_id from customer_pricing_plans where customer_id=? for update",customerId);
        var current=assignments.get(customerId);
        if(!input.planId().equals(current.planId())||input.assignmentRevision()!=current.revision())throw PricingException.customerPlanMismatch();
        var source=jdbc.queryForList("select owner_customer_id,status from pricing_plans where id=? for update",current.planId());
        if(source.isEmpty()||"ARCHIVED".equals(source.getFirst().get("status")))throw PricingException.invalidState();
        var owner=(UUID)source.getFirst().get("owner_customer_id");
        if(owner!=null&&!owner.equals(customerId))throw PricingException.customerPlanMismatch();
        UUID target=current.planId();
        if(owner==null){
            target=UUID.randomUUID();
            jdbc.update("""
                insert into pricing_plans(id,code,designation,version,valid_from,valid_to,currency,fuel_surcharge_percent,vat_percent,status,created_at,created_by,updated_at,updated_by,owner_customer_id,source_plan_id)
                select ?,?,left(designation,130)||' — Personalizada',1,valid_from,valid_to,currency,fuel_surcharge_percent,vat_percent,'ACTIVE',now(),?,now(),?,?,id
                from pricing_plans where id=?
                """,target,"CLI-"+target.toString().replace("-",""),actor,actor,customerId,current.planId());
            jdbc.update("insert into service_price_groups(plan_id,group_id,revision,data,updated_by) select ?,group_id,revision,data,? from service_price_groups where plan_id=?",target,actor,current.planId());
            jdbc.update("insert into plan_fee_assignments(plan_id,fee_id,valid_from,valid_to,revision,updated_by) select ?,fee_id,valid_from,valid_to,1,? from plan_fee_assignments where plan_id=?",target,actor,current.planId());
        }
        // save validates catalogue membership and optimistic grid revision. Any failure rolls back the entire copy.
        var saved=prices.save(target,groupId,input.grid(),actor);
        if(!target.equals(current.planId()))jdbc.update("update customer_pricing_plans set plan_id=?,revision=revision+1,updated_at=now(),updated_by=? where customer_id=?",target,actor,customerId);
        return new Result(assignments.get(customerId),saved);
    }

    @Transactional(readOnly=true)
    List<Map<String,Object>> history(UUID customerId){
        // Never return the unmasked snapshots to the client; this existing view exposes metadata only.
        return jdbc.queryForList("select a.group_id,a.actor,a.changed_at from customer_price_audit a join pricing_plans p on p.id=a.plan_id where p.owner_customer_id=? order by a.id desc limit 100",customerId);
    }
}
