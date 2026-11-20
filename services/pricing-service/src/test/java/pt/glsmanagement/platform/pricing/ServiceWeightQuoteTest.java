package pt.glsmanagement.platform.pricing;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServiceWeightQuoteTest {
 @Test void fetchesRulesOnEveryQuoteAndPricesTheChargeableWeight()throws Exception {
  var id=UUID.randomUUID();var plan=UUID.randomUUID();var customer=UUID.randomUUID();var day=java.time.LocalDate.now();
  var divisor=new java.util.concurrent.atomic.AtomicReference<>("6000");var details=new java.util.concurrent.atomic.AtomicInteger();
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/api/catalog-service/operational-services",exchange->{
   boolean detail=exchange.getRequestURI().getPath().endsWith(id.toString());if(detail)details.incrementAndGet();
   var json=detail?"{\"identity\":{},\"pricing\":{\"volumetricDivisor\":"+divisor.get()+",\"vatMode\":\"AUTO\"},\"limits\":{\"packageLimits\":[]},\"definitions\":{\"requiresDimensions\":false}}":
    "[{\"id\":\""+id+"\",\"code\":\"S\",\"designation\":\"Service\",\"groupId\":\"G\",\"active\":true}]";
   var bytes=json.getBytes(java.nio.charset.StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
  });server.start();
  var jdbc=new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa",""));
  try {
   SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(Jwt.withTokenValue("test-only").header("alg","none").subject("admin").build()));
   jdbc.execute("create table pricing_plans(id uuid primary key,code varchar,version int,currency varchar,fuel_surcharge_percent decimal,vat_percent decimal,status varchar,valid_from date,valid_to date)");
   jdbc.execute("create table plan_fee_assignments(plan_id uuid,fee_id uuid,valid_from date,valid_to date,revision bigint)");
   jdbc.update("insert into pricing_plans values(?,?,?,?,?,?,?,?,?)",plan,"P",1,"EUR",0,0,"ACTIVE",day,null);
   var assignments=mock(CustomerPricing.class);when(assignments.resolve(customer,day,plan)).thenReturn(plan);
   var grid=new ServicePrices.Grid(1,List.of(new ServicePrices.Row(new BigDecimal("1"),Map.of(id,new BigDecimal("5"))),new ServicePrices.Row(new BigDecimal("2"),Map.of(id,new BigDecimal("10")))),Map.of(),BigDecimal.ONE);
   var service=new ServicePrices(jdbc,new ObjectMapper(),"http://127.0.0.1:"+server.getAddress().getPort(),assignments){@Override List<Saved> list(UUID ignored){return List.of(new Saved("G",1,grid));}};
   var input=new ServicePrices.QuoteInput(plan,"S","PT","4620-675",customer,day,BigDecimal.ONE,1,List.of(new ShipmentWeight.Piece(1,"BOX",BigDecimal.ONE,new BigDecimal("42"),new BigDecimal("30"),new BigDecimal("6"))));
   var original=service.quote(input);assertThat(original.volumetricWeightKg()).isEqualByComparingTo("1.26");assertThat(original.basePrice()).isEqualByComparingTo("10");
   divisor.set("null");var noFactor=service.quote(input);assertThat(noFactor.chargeableWeightKg()).isEqualByComparingTo("1");assertThat(noFactor.basePrice()).isEqualByComparingTo("5");
   assertThat(original.chargeableWeightKg()).isEqualByComparingTo("1.26");assertThat(details.get()).isEqualTo(2);
  } finally {server.stop(0);SecurityContextHolder.clearContext();jdbc.execute("drop all objects");}
 }
}
