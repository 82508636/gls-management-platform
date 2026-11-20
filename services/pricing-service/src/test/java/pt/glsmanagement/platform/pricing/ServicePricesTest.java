package pt.glsmanagement.platform.pricing;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.springframework.jdbc.core.JdbcTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
class ServicePricesTest {
 @Test void everyQuoteRevalidatesFinalDestinationAndRejectsInactiveOrNoLongerEligibleService(){
  var jdbc=mock(JdbcTemplate.class);var assignments=mock(CustomerPricing.class);var customer=UUID.randomUUID();var plan=UUID.randomUUID();var id=UUID.randomUUID();
  when(assignments.resolve(any(),any(),any())).thenReturn(plan);
  var called=new ArrayList<String>();var active=new java.util.concurrent.atomic.AtomicBoolean(false);
  var prices=new ServicePrices(jdbc,new ObjectMapper(),"http://unused.test",assignments){
   @Override List<CatalogItem> catalog(String path){called.add(path);return active.get()?List.of():List.of(new CatalogItem(id,"S","Service","g",false));}
  };
  var input=new ServicePrices.QuoteInput(plan,"S","ES","28001",customer,java.time.LocalDate.now(),BigDecimal.ONE);
  for(int i=0;i<2;i++){
   assertThatThrownBy(()->prices.quote(input)).isInstanceOf(PricingException.class).extracting(e->((PricingException)e).reason()).isEqualTo(PricingException.Reason.INELIGIBLE_DESTINATION);
   active.set(true);
  }
  assertThat(called).hasSize(2).allSatisfy(path->{assertThat(path).contains("country=ES","postalCode=28001","customerId="+customer);});
  verifyNoInteractions(jdbc);
 }
 @Test void optionsContainOnlyActiveEligibleServicesWithConfiguredPrices(){
  var jdbc=mock(JdbcTemplate.class);var assignments=mock(CustomerPricing.class);
  var customer=UUID.randomUUID();var plan=UUID.randomUUID();var priced=UUID.randomUUID();var blank=UUID.randomUUID();var inactive=UUID.randomUUID();
  var day=java.time.LocalDate.of(2026,10,12);
  when(assignments.resolve(customer,day,null)).thenReturn(plan);
  when(assignments.get(customer)).thenReturn(new CustomerPricing.Assignment(plan,1,"PLAN","Tabela",1));
  var grid=new ServicePrices.Grid(1,List.of(new ServicePrices.Row(BigDecimal.TEN,Map.of(priced,BigDecimal.ZERO,inactive,BigDecimal.ONE))),Map.of(),BigDecimal.ONE);
  var prices=new ServicePrices(jdbc,new ObjectMapper(),"http://unused.test",assignments){
   @Override List<CatalogItem> catalog(String path){return List.of(new CatalogItem(priced,"ZERO","Zero","g",true),new CatalogItem(blank,"EMPTY","Empty","g",true),new CatalogItem(inactive,"OFF","Off","g",false));}
   @Override List<Saved> list(UUID id){assertThat(id).isEqualTo(plan);return List.of(new Saved("g",1,grid));}
  };
  var options=prices.options(customer,day,"PT","1000-001");
  assertThat(options.table().planId()).isEqualTo(plan);
  assertThat(options.services()).extracting(ServicePrices.CatalogItem::id).containsExactly(priced);
  when(assignments.get(customer)).thenReturn(new CustomerPricing.Assignment(UUID.randomUUID(),2,"NEW","Other",1));
  assertThatThrownBy(()->prices.options(customer,day,"PT","1000-001")).isInstanceOf(PricingException.class);
 }
 @Test void quoteUsesSavedPricesOnlyInsideValidityAndKeepsPreviousQuoteUnchanged(){
  var ds=new org.springframework.jdbc.datasource.DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa","");
  var jdbc=new JdbcTemplate(ds);var plan=UUID.randomUUID();var id=UUID.randomUUID();
  jdbc.execute("create table pricing_plans(id uuid primary key,code varchar,version int,currency varchar,fuel_surcharge_percent decimal,vat_percent decimal,status varchar,valid_from date,valid_to date)");
  jdbc.execute("create table plan_fee_assignments(plan_id uuid,fee_id uuid,valid_from date,valid_to date,revision bigint)");
  var day=java.time.LocalDate.of(2026,10,9);
  jdbc.update("insert into pricing_plans(id,code,version,currency,fuel_surcharge_percent,vat_percent,status,valid_from,valid_to) values(?,?,?,?,?,?,?,?,?)",plan,"US03",1,"EUR",0,23,"DRAFT",day,day);
  var values=new HashMap<UUID,BigDecimal>();values.put(id,BigDecimal.TEN);
  var grid=new ServicePrices.Grid(0,List.of(new ServicePrices.Row(BigDecimal.TEN,values)),Map.of(),BigDecimal.ONE);
  var assignments=mock(CustomerPricing.class);
  when(assignments.resolve(any(),any(),any())).thenReturn(plan);
  var prices=new ServicePrices(jdbc,new ObjectMapper(),"http://unused.test",assignments){
   @Override List<CatalogItem> catalog(String path){return List.of(new CatalogItem(id,"PT","Portugal","national",true));}
   @Override List<Saved> list(UUID ignored){return List.of(new Saved("national",0,grid));}
   @Override ShipmentWeight.Rules weightRules(UUID ignored){return new ShipmentWeight.Rules(new ShipmentWeight.Pricing(null,null),new ShipmentWeight.Limits(List.of(),null,null,null,null),new ShipmentWeight.Definitions(false));}
  };
  var input=new ServicePrices.QuoteInput(plan,"PT","PT","1000-001",null,day,BigDecimal.ONE);
  var previous=prices.quote(input);
  assertThat(previous.total()).isEqualByComparingTo("12.30");
  jdbc.update("update pricing_plans set status='ACTIVE'");
  values.put(id,new BigDecimal("20"));
  assertThat(prices.quote(input).total()).isEqualByComparingTo("24.60");
  assertThat(previous.total()).isEqualByComparingTo("12.30");
  for(var outside:List.of(day.minusDays(1),day.plusDays(1)))
   assertThatThrownBy(()->prices.quote(new ServicePrices.QuoteInput(plan,"PT","PT","1000-001",null,outside,BigDecimal.ONE))).isInstanceOf(PricingException.class);
  values.put(id,null);
  assertThatThrownBy(()->prices.quote(input)).isInstanceOf(PricingException.class);
  values.put(id,BigDecimal.ZERO);
  assertThat(prices.quote(input).total()).isZero();
  jdbc.update("update pricing_plans set status='ARCHIVED'");
  assertThatThrownBy(()->prices.quote(input)).isInstanceOf(PricingException.class);
  jdbc.execute("drop all objects");
 }
 @Test void savedActiveAndLegacyDraftGridsCanBeEditedWithoutActivation(){
  var jdbc=mock(JdbcTemplate.class);var plan=UUID.randomUUID();var id=UUID.randomUUID();
  var prices=new ServicePrices(jdbc,new ObjectMapper(),"http://unused.test",mock(CustomerPricing.class)){
   @Override List<CatalogItem> catalog(String path){return List.of(new CatalogItem(id,"PT","Portugal","national",true));}
  };
  var grid=new ServicePrices.Grid(0,List.of(new ServicePrices.Row(BigDecimal.ONE,Map.of(id,BigDecimal.TEN))),Map.of(),BigDecimal.ONE);
  when(jdbc.queryForList("select status from pricing_plans where id=? for update",String.class,plan))
   .thenReturn(List.of("DRAFT"),List.of("ACTIVE"),List.of("ARCHIVED"));
  assertThat(prices.save(plan,"national",grid,"admin").revision()).isEqualTo(1);
  assertThat(prices.save(plan,"national",grid,"admin").revision()).isEqualTo(1);
  assertThatThrownBy(()->prices.save(plan,"national",grid,"admin")).isInstanceOf(PricingException.class);
  verify(jdbc,times(2)).update("update pricing_plans set status='ACTIVE',updated_at=now(),updated_by=? where id=?","admin",plan);
 }
 @Test void emptyCellIsNotFreeAndAdditionalPriceRoundsUp(){
  var id=UUID.randomUUID();var empty=new HashMap<UUID,BigDecimal>();empty.put(id,null);
  var grid=new ServicePrices.Grid(0,List.of(new ServicePrices.Row(new BigDecimal("2"),empty),new ServicePrices.Row(new BigDecimal("5"),Map.of(id,new BigDecimal("10")))),Map.of(id,new BigDecimal("0.5")),BigDecimal.ONE);
  assertThatThrownBy(()->ServicePrices.base(grid,id,BigDecimal.ONE)).isInstanceOf(PricingException.class);
  assertThat(ServicePrices.base(grid,id,new BigDecimal("5"))).isEqualByComparingTo("10");
  assertThat(ServicePrices.base(grid,id,new BigDecimal("6.1"))).isEqualByComparingTo("11");
 }
 @Test void duplicateWeightsRejected(){
  var row=new ServicePrices.Row(BigDecimal.ONE,Map.of());
  assertThatThrownBy(()->ServicePrices.validate(new ServicePrices.Grid(0,List.of(row,row),Map.of(),BigDecimal.ONE))).isInstanceOf(PricingException.class);
 }
 @Test void zeroPriceIsExplicitlyAllowedButMissingAdditionalRejected(){
  var id=UUID.randomUUID();var grid=new ServicePrices.Grid(0,List.of(new ServicePrices.Row(BigDecimal.ONE,Map.of(id,BigDecimal.ZERO))),Map.of(),BigDecimal.ONE);
  assertThat(ServicePrices.base(grid,id,BigDecimal.ONE)).isZero();
  assertThatThrownBy(()->ServicePrices.base(grid,id,BigDecimal.TEN)).isInstanceOf(PricingException.class);
 }
}
