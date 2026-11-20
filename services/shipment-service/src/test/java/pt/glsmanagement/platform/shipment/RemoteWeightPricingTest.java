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

class RemoteWeightPricingTest {
 @Test void forwardsCargoAndPreservesQuotedWeightsAndClearErrors()throws Exception {
  var captured=new java.util.concurrent.CopyOnWriteArrayList<String>();var fail=new java.util.concurrent.atomic.AtomicBoolean();
  var plan=UUID.randomUUID();var route=UUID.randomUUID();
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/internal/v1/pricing-service/pricing/service-quotes",exchange->{
   captured.add(new String(exchange.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
   String response=fail.get()?"{\"code\":\"INVALID_WEIGHT\",\"message\":\"Peso excede o limite.\"}":
    "{\"planId\":\""+plan+"\",\"planCode\":\"P\",\"planVersion\":1,\"routeId\":\""+route+"\",\"routeCode\":\"S\",\"routeDesignation\":\"Service\",\"destinationCountry\":\"PT\",\"actualWeightKg\":2,\"volumetricWeightKg\":2.52,\"chargeableWeightKg\":2.52,\"basePrice\":10,\"fuelSurcharge\":0,\"subtotal\":10,\"vat\":2.3,\"total\":12.3,\"currency\":\"EUR\"}";
   if(!fail.get()){
    var json=(com.fasterxml.jackson.databind.node.ObjectNode)new ObjectMapper().readTree(response);
    json.put("fuelSurcharge",0.70);json.put("vat",2.46);json.put("total",13.16);
    json.putObject("breakdown").put("feeCode","FUEL").put("feeAmount",0.70).put("feeVersion",1);
    response=json.toString();
   }
   byte[] body=response.getBytes(java.nio.charset.StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(fail.get()?400:200,body.length);exchange.getResponseBody().write(body);exchange.close();
  });server.start();
  try {
   var jwt=Jwt.withTokenValue("test-only").header("alg","none").subject("admin").build();SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
   var remote=new RemotePricingService("http://127.0.0.1:"+server.getAddress().getPort(),Duration.ofSeconds(2),Duration.ofSeconds(5));
   var input=new ShipmentRequest(UUID.randomUUID(),plan,"S",LocalDate.now(),LocalDate.now(),2,new BigDecimal("2"),null,null,null,
    new RecipientRegistration("D","Destino",null,"Rua","4620-675","Local","PT",null,null,null),PaymentStatus.PENDING,
    List.of(new ShipmentRequest.Piece(2,"BOX",BigDecimal.ONE,new BigDecimal("42"),new BigDecimal("30"),new BigDecimal("6"))));
   var quote=remote.quote(input);assertThat(quote.chargeableWeightKg()).isEqualByComparingTo("2.52");
   var body=new ObjectMapper().readTree(captured.getFirst());assertThat(body.path("parcelCount").asInt()).isEqualTo(2);assertThat(body.path("pieces").get(0).path("lengthCm").asInt()).isEqualTo(42);
   var shipment=Shipment.create("US07",new Shipment.CustomerSnapshot("100001","Client"),new Shipment.RecipientSnapshot(UUID.randomUUID(),"D","Destino","Rua","4620-675","Local","PT"),input,quote,"admin");
   assertThat(ShipmentResponse.from(shipment).volumetricWeightKg()).isEqualByComparingTo("2.52");
   assertThat(ShipmentResponse.from(shipment).chargeableWeightKg()).isEqualByComparingTo("2.52");
   assertThat(ShipmentResponse.from(shipment).subtotal()).isEqualByComparingTo("10");
   assertThat(ShipmentResponse.from(shipment).total()).isEqualByComparingTo("13.16");
   assertThat(ShipmentResponse.from(shipment).priceBreakdown().path("feeCode").asText()).isEqualTo("FUEL");
   ((com.fasterxml.jackson.databind.node.ObjectNode)quote.breakdown()).put("feeCode","CHANGED");
   assertThat(ShipmentResponse.from(shipment).priceBreakdown().path("feeCode").asText()).isEqualTo("FUEL");
   fail.set(true);assertThatThrownBy(()->remote.quote(input)).hasMessage("Peso excede o limite.");
  } finally {server.stop(0);SecurityContextHolder.clearContext();}
 }
}
