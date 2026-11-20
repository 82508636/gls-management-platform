package pt.glsmanagement.platform.shipment;

import com.sun.net.httpserver.HttpServer;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.InetSocketAddress;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.assertj.core.api.Assertions.*;

class FinalDestinationPricingTest {
 @Test void forwardsOnlyRecipientDestinationOnEverySaveAndPropagatesRejection()throws Exception{
  var captured=new java.util.concurrent.CopyOnWriteArrayList<String>();
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/internal/v1/pricing-service/pricing/service-quotes",exchange->{captured.add(new String(exchange.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));exchange.sendResponseHeaders(422,-1);exchange.close();});server.start();
  try{
   var jwt=Jwt.withTokenValue("test-only").header("alg","none").subject("admin").build();SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
   var remote=new RemotePricingService("http://127.0.0.1:"+server.getAddress().getPort(),Duration.ofSeconds(2),Duration.ofSeconds(5));
   var customer=UUID.randomUUID();
   for(var dest:List.of(new String[]{"ES","28001"},new String[]{"PT","4620-675"})){
    var input=new ShipmentRequest(customer,null,"S",LocalDate.now(),null,1,BigDecimal.ONE,null,null,null,
      new RecipientRegistration("DEST","Destino",null,"Rua",dest[1],"Local",dest[0],null,null,null),PaymentStatus.PENDING);
    assertThatThrownBy(()->remote.quote(input)).isInstanceOf(ShipmentException.class).hasMessage("INELIGIBLE_DESTINATION");
   }
   assertThat(captured).hasSize(2);var mapper=new ObjectMapper();
   assertThat(mapper.readTree(captured.get(0)).get("country").asText()).isEqualTo("ES");
   assertThat(mapper.readTree(captured.get(0)).get("postalCode").asText()).isEqualTo("28001");
   assertThat(mapper.readTree(captured.get(1)).get("country").asText()).isEqualTo("PT");
   assertThat(mapper.readTree(captured.get(1)).get("postalCode").asText()).isEqualTo("4620-675");
   assertThat(new ShipmentExceptionHandler().shipment(ShipmentException.ineligibleDestination()).getStatusCode().value()).isEqualTo(422);
  }finally{server.stop(0);SecurityContextHolder.clearContext();}
 }
}
