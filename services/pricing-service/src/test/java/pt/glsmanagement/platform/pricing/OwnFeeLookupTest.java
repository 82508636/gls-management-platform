package pt.glsmanagement.platform.pricing;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.util.ReflectionTestUtils;
import java.sql.ResultSet;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OwnFeeLookupTest {
 @Test void cutoverValidatesCarrierThroughSupplierService() throws Exception {
  var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);var id=UUID.randomUUID();
  server.createContext("/api/supplier-service/carriers/"+id,exchange->{byte[] body="true".getBytes(java.nio.charset.StandardCharsets.UTF_8);exchange.getResponseHeaders().add("Content-Type","application/json");exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();});server.start();
  try {
   var jwt=org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test").header("alg","none").subject("admin").build();
   org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt));
   var service=new ServicePrices(mock(JdbcTemplate.class),new ObjectMapper(),"http://localhost:1",mock(CustomerPricing.class));
   ReflectionTestUtils.setField(service,"ownFeesEnabled",true);ReflectionTestUtils.setField(service,"supplierServiceUrl","http://127.0.0.1:"+server.getAddress().getPort());
   assertThat(service.activeCarrier(id)).isTrue();
  } finally {org.springframework.security.core.context.SecurityContextHolder.clearContext();server.stop(0);}
 }
 @Test @SuppressWarnings("unchecked") void readsFeeVersionAndConfigurationFromPricingDatabase() throws Exception {
  var db=mock(JdbcTemplate.class);var id=UUID.randomUUID();var result=mock(ResultSet.class);
  when(result.getObject(1,UUID.class)).thenReturn(id);
  when(result.getString(2)).thenReturn("{\"code\":\"FUEL\",\"customerName\":\"Combustível\",\"feeType\":\"FUEL\",\"vat\":\"AUTO\",\"active\":true,\"priceRules\":[],\"conditionMatch\":\"ALL\",\"conditions\":[]}");
  when(result.getLong(3)).thenReturn(7L);
  when(db.query(anyString(),any(RowMapper.class),eq(id))).thenAnswer(call->List.of(((RowMapper<AutomaticFee.Fee>)call.getArgument(1)).mapRow(result,0)));
  var service=new ServicePrices(db,new ObjectMapper(),"http://localhost:1",mock(CustomerPricing.class));
  ReflectionTestUtils.setField(service,"ownFeesEnabled",true);
  var fee=service.fee(id);assertThat(fee.id()).isEqualTo(id);assertThat(fee.version()).isEqualTo(7);assertThat(fee.configuration().code()).isEqualTo("FUEL");
 }
 @Test void missingOwnFeeIsNotTreatedAsZero() {
  var db=mock(JdbcTemplate.class);var id=UUID.randomUUID();
  when(db.query(anyString(),any(RowMapper.class),eq(id))).thenReturn(List.of());
  var service=new ServicePrices(db,new ObjectMapper(),"http://localhost:1",mock(CustomerPricing.class));
  ReflectionTestUtils.setField(service,"ownFeesEnabled",true);
  assertThatThrownBy(()->service.fee(id)).isInstanceOf(PricingException.class);
 }
}
