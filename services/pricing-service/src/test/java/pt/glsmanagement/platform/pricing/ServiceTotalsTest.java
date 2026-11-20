package pt.glsmanagement.platform.pricing;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServiceTotalsTest {
 @Test void feeInForceIsAutomaticSubtotalExcludesFeesAndHistoricalQuoteIsUnchanged(){
  var jdbc=new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa",""));
  var plan=UUID.randomUUID();var service=UUID.randomUUID();var feeId=UUID.randomUUID();var customer=UUID.randomUUID();var day=LocalDate.of(2026,10,19);
  jdbc.execute("create table pricing_plans(id uuid primary key,code varchar,version int,currency varchar,fuel_surcharge_percent decimal,vat_percent decimal,status varchar,valid_from date,valid_to date)");
  jdbc.execute("create table plan_fee_assignments(plan_id uuid,fee_id uuid,valid_from date,valid_to date,revision bigint)");
  jdbc.update("insert into pricing_plans values(?,?,?,?,?,?,?,?,?)",plan,"P",1,"EUR",99,23,"ACTIVE",day.minusDays(1),day.plusDays(1));
  jdbc.update("insert into plan_fee_assignments values(?,?,?,?,?)",plan,feeId,day,day,1);
  var assignments=mock(CustomerPricing.class);when(assignments.resolve(any(),any(),any())).thenReturn(plan);
  var rate=new java.util.concurrent.atomic.AtomicReference<>(new BigDecimal("7"));
  var grid=new ServicePrices.Grid(1,List.of(new ServicePrices.Row(BigDecimal.TEN,Map.of(service,new BigDecimal("2.06")))),Map.of(),BigDecimal.ONE);
  var prices=new ServicePrices(jdbc,new ObjectMapper(),"http://unused",assignments){
   @Override List<CatalogItem> catalog(String path){return List.of(new CatalogItem(service,"S","Service","G",true));}
   @Override List<Saved> list(UUID ignored){return List.of(new Saved("G",1,grid));}
   @Override ShipmentWeight.Rules weightRules(UUID ignored){return new ShipmentWeight.Rules(new ShipmentWeight.Pricing(null,null),new ShipmentWeight.Limits(List.of(),null,null,null,null),new ShipmentWeight.Definitions(false));}
   @Override <T> T catalogValue(String path,Class<T> type){
    if(type==UUID[].class)return type.cast(new UUID[0]);
    var rule=new AutomaticFee.Rule(null,null,null,rate.get(),"PERCENT","SHIPMENT",BigDecimal.ONE,null,"EUR",null,null,null,"AUTO");
    return type.cast(new AutomaticFee.Fee(feeId,new AutomaticFee.Configuration("FUEL","Combustível","FUEL","AUTO",true,List.of(rule),"ALL",List.of()),1));
   }
  };
  try {
   var input=new ServicePrices.QuoteInput(plan,"S","PT","4620-675",customer,day,BigDecimal.ONE);
   var original=prices.quote(input);
   assertThat(original.subtotal()).isEqualByComparingTo("2.06");assertThat(original.fuelSurcharge()).isEqualByComparingTo("0.14");
   assertThat(original.vat()).isEqualByComparingTo("0.51");assertThat(original.total()).isEqualByComparingTo("2.71");
   assertThat(original.breakdown().feeId()).isEqualTo(feeId);
   rate.set(BigDecimal.TEN);assertThat(prices.quote(input).total()).isEqualByComparingTo("2.79");assertThat(original.total()).isEqualByComparingTo("2.71");
   for(var outside:List.of(day.minusDays(1),day.plusDays(1))){var quote=prices.quote(new ServicePrices.QuoteInput(plan,"S","PT","4620-675",customer,outside,BigDecimal.ONE));assertThat(quote.fuelSurcharge()).isZero();assertThat(quote.total()).isEqualByComparingTo("2.53");}
  }finally{jdbc.execute("drop all objects");}
 }
}
