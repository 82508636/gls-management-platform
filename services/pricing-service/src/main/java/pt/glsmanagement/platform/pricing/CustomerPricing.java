package pt.glsmanagement.platform.pricing;

import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import java.time.LocalDate;
import java.util.UUID;

@Service
class CustomerPricing {
    record Assignment(UUID planId,long revision,String code,String designation,Integer version) {}
    record CustomerState(boolean active) {}
    private final JdbcTemplate jdbc;
    private final RestClient customers;
    CustomerPricing(JdbcTemplate jdbc,@Value("${CUSTOMER_SERVICE_URL:http://localhost:8082}") String url){
        this.jdbc=jdbc;
        var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(2000);factory.setReadTimeout(5000);
        customers=RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }
    CustomerState customer(UUID id){
        if(id==null)throw PricingException.customerPlanMissing();
        var auth=SecurityContextHolder.getContext().getAuthentication();
        if(!(auth instanceof JwtAuthenticationToken jwt))throw PricingException.invalidState();
        var result=customers.get().uri("/api/customer-service/customers/{id}",id).headers(h->h.setBearerAuth(jwt.getToken().getTokenValue()))
                .retrieve().body(CustomerState.class);
        if(result==null)throw PricingException.customerPlanUnavailable();
        return result;
    }
    @Transactional(readOnly=true)
    Assignment get(UUID customerId){
        var rows=jdbc.query("select a.plan_id,a.revision,p.code,p.designation,p.version from customer_pricing_plans a left join pricing_plans p on p.id=a.plan_id where a.customer_id=?",
                (rs,i)->new Assignment(rs.getObject(1,UUID.class),rs.getLong(2),rs.getString(3),rs.getString(4),(Integer)rs.getObject(5)),customerId);
        return rows.isEmpty()?new Assignment(null,0,null,null,null):rows.getFirst();
    }
    @Transactional
    Assignment assign(UUID customerId,UUID planId,long revision,String actor){
        customer(customerId); // Never associate a nonexistent customer; inactive profiles can be configured.
        if(planId!=null&&!jdbc.queryForList("select id from pricing_plans where id=? and owner_customer_id is not null and owner_customer_id<>?",UUID.class,planId,customerId).isEmpty())
            throw PricingException.customerPlanMismatch();
        if(planId!=null && jdbc.queryForList("select id from pricing_plans where id=? and status in ('DRAFT','ACTIVE')",UUID.class,planId).isEmpty())
            throw PricingException.customerPlanUnavailable();
        var changed=revision==0
                ?jdbc.update("insert into customer_pricing_plans(customer_id,plan_id,revision,updated_by) values(?,?,1,?) on conflict(customer_id) do nothing",customerId,planId,actor)
                :jdbc.update("update customer_pricing_plans set plan_id=?,revision=revision+1,updated_by=?,updated_at=now() where customer_id=? and revision=?",planId,actor,customerId,revision);
        if(changed!=1)throw PricingException.invalidState();
        return get(customerId);
    }
    @Transactional(readOnly=true)
    UUID resolve(UUID customerId,LocalDate date,UUID requestedPlan){
        if(!customer(customerId).active())throw PricingException.customerPlanUnavailable();
        var assignment=get(customerId);
        if(assignment.planId()==null)throw PricingException.customerPlanMissing();
        if(requestedPlan!=null&&!requestedPlan.equals(assignment.planId()))throw PricingException.customerPlanMismatch();
        if(date==null||jdbc.queryForList("select id from pricing_plans where id=? and status in ('DRAFT','ACTIVE') and valid_from<=? and (valid_to is null or valid_to>=?)",UUID.class,assignment.planId(),date,date).isEmpty())
            throw PricingException.customerPlanUnavailable();
        return assignment.planId();
    }
}
