package pt.glsmanagement.platform.pricing;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="US05_JDBC_URL",matches=".+")
class CustomerPriceCustomizationTest {
 JdbcTemplate jdbc,admin; TransactionTemplate tx; CustomerPriceCustomization custom; CustomerPricing assignments;ServicePrices prices;
 UUID client=UUID.randomUUID(),other=UUID.randomUUID(),plan=UUID.randomUUID(),service=UUID.randomUUID();String schema;
 @BeforeEach void setup()throws Exception{
  var url=System.getenv("US05_JDBC_URL");var password=System.getenv("US05_DB_PASSWORD");
  admin=new JdbcTemplate(new DriverManagerDataSource(url,"pricing",password));schema="us05_"+UUID.randomUUID().toString().replace("-","");admin.execute("create schema "+schema);
  var ds=new DriverManagerDataSource(url+"?currentSchema="+schema,"pricing",password);jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
  for(var file:List.of("V1__pricing_schema.sql","V3__service_price_groups.sql","V5__customer_pricing_plan.sql","V6__customer_price_customization.sql","V7__plan_fee_assignments.sql")){
   // V1 is resolved below without depending on its historical filename.
   if(file.startsWith("V1")){var resources=new org.springframework.core.io.support.PathMatchingResourcePatternResolver().getResources("classpath:db/migration/V1__*.sql");jdbc.execute(resources[0].getContentAsString(StandardCharsets.UTF_8));}
   else jdbc.execute(new org.springframework.core.io.ClassPathResource("db/migration/"+file).getContentAsString(StandardCharsets.UTF_8));
  }
  jdbc.update("insert into pricing_plans(id,code,designation,version,valid_from,currency,fuel_surcharge_percent,vat_percent,status,created_at,created_by,updated_at,updated_by) values(?,?,?,1,current_date,'EUR',7,23,'ACTIVE',now(),'seed',now(),'seed')",plan,"BASE","Base");
  for(var c:List.of(client,other))jdbc.update("insert into customer_pricing_plans(customer_id,plan_id,updated_by) values(?,?,'seed')",c,plan);
  assignments=new CustomerPricing(jdbc,"http://unused"){@Override CustomerState customer(UUID id){return new CustomerState(true);}};
  prices=new ServicePrices(jdbc,new ObjectMapper().findAndRegisterModules(),"http://unused",assignments){
   @Override List<CatalogItem> catalog(String path){return List.of(new CatalogItem(service,"S","Service","G",true));}
   @Override <T> T catalogValue(String path,Class<T> type){return type.cast(new AutomaticFee.Fee(UUID.fromString(path.substring(path.lastIndexOf('/')+1)),null,1));}
  };
  prices.save(plan,"G",grid(0,"10"),"seed");
  jdbc.update("insert into service_price_groups(plan_id,group_id,revision,data,updated_by) select plan_id,'UNCHANGED',revision,data,'seed' from service_price_groups where plan_id=?",plan);
  custom=new CustomerPriceCustomization(jdbc,assignments,prices);
 }
 ServicePrices.Grid grid(long revision,String price){return new ServicePrices.Grid(revision,List.of(new ServicePrices.Row(new BigDecimal("10"),Map.of(service,new BigDecimal(price)))),Map.of(service,new BigDecimal("0.50")),BigDecimal.ONE);}
 CustomerPriceCustomization.Result save(UUID source,long revision,long gridRevision,String price){return tx.execute(s->custom.save(client,"G",new CustomerPriceCustomization.Change(source,revision,grid(gridRevision,price)),"admin-test"));}
 @Test void feeAssignmentIsAuditedOptimisticAndCopiedWithClientPrices(){
  var fee=UUID.randomUUID();var day=java.time.LocalDate.of(2026,10,19);
  tx.execute(s->prices.assignFee(plan,new ServicePrices.FeeAssignment(fee,day,day.plusDays(30),0),"fee-admin"));
  assertThat(prices.feeAssignment(plan).feeId()).isEqualTo(fee);
  assertThat(jdbc.queryForObject("select actor from plan_fee_audit where plan_id=?",String.class,plan)).isEqualTo("fee-admin");
  assertThatThrownBy(()->tx.execute(s->prices.assignFee(plan,new ServicePrices.FeeAssignment(null,day,null,0),"other"))).isInstanceOf(PricingException.class);
  assertThat(jdbc.queryForObject("select count(*) from plan_fee_audit",Integer.class)).isEqualTo(1);
  var copy=save(plan,1,1,"8").assignment().planId();assertThat(prices.feeAssignment(copy).feeId()).isEqualTo(fee);
  tx.execute(s->prices.assignFee(copy,new ServicePrices.FeeAssignment(null,day,null,1),"fee-admin"));
  assertThat(prices.feeAssignment(copy).feeId()).isNull();assertThat(prices.feeAssignment(plan).feeId()).isEqualTo(fee);
 }
 @AfterEach void cleanup(){if(admin!=null&&schema!=null)admin.execute("drop schema "+schema+" cascade");}
 @Test void clonesAllGroupsAndPreservesGeneralTableOtherClientsAndAudit(){
  var original=jdbc.queryForObject("select data::text from service_price_groups where plan_id=? and group_id='G'",String.class,plan);
  var result=save(plan,1,1,"8");var copy=result.assignment().planId();
  assertThat(copy).isNotEqualTo(plan);assertThat(assignments.get(other).planId()).isEqualTo(plan);
  assertThat(jdbc.queryForObject("select data::text from service_price_groups where plan_id=? and group_id='G'",String.class,plan)).isEqualTo(original);
  assertThat(jdbc.queryForObject("select data::text from service_price_groups where plan_id=? and group_id='UNCHANGED'",String.class,copy)).isEqualTo(original);
  assertThat(jdbc.queryForObject("select fuel_surcharge_percent from pricing_plans where id=?",BigDecimal.class,copy)).isEqualByComparingTo("7");
  assertThat(jdbc.queryForObject("select source_plan_id from pricing_plans where id=?",UUID.class,copy)).isEqualTo(plan);
  assertThat(custom.history(client)).hasSize(3).allSatisfy(row->{assertThat(row.get("actor")).isEqualTo("admin-test");assertThat(row.get("changed_at")).isNotNull();});
  var edited=save(copy,result.assignment().revision(),2,"0");assertThat(edited.assignment().planId()).isEqualTo(copy);
  assertThat(jdbc.queryForObject("select count(*) from pricing_plans",Integer.class)).isEqualTo(2);
  assertThat(custom.history(client)).hasSize(4);
 }
 @Test void staleGroupRollsBackCloneAndAssignment(){
  assertThatThrownBy(()->save(plan,1,0,"8")).isInstanceOf(PricingException.class);
  assertThat(assignments.get(client).planId()).isEqualTo(plan);
  assertThat(jdbc.queryForObject("select count(*) from pricing_plans",Integer.class)).isEqualTo(1);
  assertThat(custom.history(client)).isEmpty();
 }
 @Test void staleAssignmentAndOtherCustomerOwnershipAreRejected(){
  assertThatThrownBy(()->save(plan,9,1,"8")).isInstanceOf(PricingException.class);
  var copy=save(plan,1,1,"8").assignment().planId();
  assertThatThrownBy(()->tx.execute(s->assignments.assign(other,copy,1,"admin-test"))).isInstanceOf(PricingException.class);
  assertThat(assignments.get(other).planId()).isEqualTo(plan);
 }
}
