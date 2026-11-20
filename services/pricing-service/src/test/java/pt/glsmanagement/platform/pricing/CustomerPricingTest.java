package pt.glsmanagement.platform.pricing;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.time.LocalDate;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

class CustomerPricingTest {
 @Test void resolvesOnlyTheCustomerAssignmentAndNeverFallsBack(){
  var jdbc=new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa",""));
  jdbc.execute("create table pricing_plans(id uuid primary key,code varchar,designation varchar,version int,status varchar,valid_from date,valid_to date)");
  jdbc.execute("create table customer_pricing_plans(customer_id uuid primary key,plan_id uuid,revision bigint)");
  var id=UUID.randomUUID();var other=UUID.randomUUID();var customer=UUID.randomUUID();var day=LocalDate.of(2026,10,12);
  jdbc.update("insert into pricing_plans values(?,?,?,?,?,?,?)",id,"ONE","One",1,"ACTIVE",day,day);
  jdbc.update("insert into pricing_plans values(?,?,?,?,?,?,?)",other,"GENERAL","General",1,"ACTIVE",day.minusYears(1),null);
  var assignments=new CustomerPricing(jdbc,"http://unused.test"){@Override CustomerState customer(UUID ignored){return new CustomerState(true);}};
  assertThatThrownBy(()->assignments.resolve(customer,day,null)).isInstanceOf(PricingException.class)
    .extracting(e->((PricingException)e).reason()).isEqualTo(PricingException.Reason.CUSTOMER_PLAN_MISSING);
  jdbc.update("insert into customer_pricing_plans values(?,?,?)",customer,id,1);
  assertThat(assignments.resolve(customer,day,null)).isEqualTo(id);
  assertThat(assignments.get(customer).code()).isEqualTo("ONE");
  assertThatThrownBy(()->assignments.resolve(customer,day,other)).isInstanceOf(PricingException.class);
  for(var outside:java.util.List.of(day.minusDays(1),day.plusDays(1)))
   assertThatThrownBy(()->assignments.resolve(customer,outside,null)).isInstanceOf(PricingException.class);
  assertThatThrownBy(()->jdbc.update("insert into customer_pricing_plans values(?,?,?)",customer,other,2)).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
  jdbc.update("update pricing_plans set status='ARCHIVED' where id=?",id);
  assertThatThrownBy(()->assignments.resolve(customer,day,null)).isInstanceOf(PricingException.class);
  jdbc.update("update customer_pricing_plans set plan_id=null where customer_id=?",customer);
  assertThatThrownBy(()->assignments.resolve(customer,day,null)).isInstanceOf(PricingException.class);
  jdbc.execute("drop all objects");
 }
 @Test void inactiveCustomerIsRejectedBeforeConsultingAssignments(){
  var service=new CustomerPricing(org.mockito.Mockito.mock(JdbcTemplate.class),"http://unused.test"){
   @Override CustomerState customer(UUID ignored){return new CustomerState(false);}
  };
  assertThatThrownBy(()->service.resolve(UUID.randomUUID(),LocalDate.now(),null)).isInstanceOf(PricingException.class);
 }
}
