package pt.glsmanagement.platform.servicecatalog;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static pt.glsmanagement.platform.servicecatalog.AdditionalFeeDtos.*;

class AdditionalFeeRemoteValidationTest {
    HttpServer server; AdditionalFeeService service; UUID serviceId=UUID.randomUUID(),zoneId=UUID.randomUUID(),supplierId=UUID.randomUUID();
    @BeforeEach void start() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/catalog-service/operational-services/",exchange->{assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer test-token");reply(exchange,"{\"identity\":{\"active\":true}}");});
        server.createContext("/api/billing/zones",exchange->reply(exchange,"[{\"id\":\""+zoneId+"\",\"active\":true}]"));
        server.createContext("/api/supplier-service/carriers/",exchange->reply(exchange,"true"));server.start();
        String url="http://127.0.0.1:"+server.getAddress().getPort();service=new AdditionalFeeService(mock(AdditionalFeeRepository.class),url,url);
        var jwt=Jwt.withTokenValue("test-token").header("alg","none").subject("admin").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }
    @AfterEach void stop(){SecurityContextHolder.clearContext();server.stop(0);}
    static void reply(com.sun.net.httpserver.HttpExchange exchange,String body) throws java.io.IOException {byte[] bytes=body.getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().add("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();}
    Request request(UUID service,UUID zone,UUID supplier){var rule=new PriceRule(service,null,zone,new BigDecimal("2"),Unit.EUR,Calculation.SHIPMENT,BigDecimal.ONE,null,Unit.EUR,null,null,null,Vat.AUTO,supplier);return new Request("TAXA","Interna","Cliente",FeeType.OTHER,Vat.AUTO,true,1,List.of(rule),Match.ALL,List.of(),"Taxa","A",Arrays.stream(QuickContext.values()).map(c->new QuickMenu(c,false,InputType.CHECKBOX,"")).toList(),false,null);}
    @Test void validatesServiceZoneAndCarrierUsingTheirRespectiveApis(){assertThatCode(()->service.validate(request(serviceId,zoneId,supplierId))).doesNotThrowAnyException();}
    @Test void rejectsMissingZone(){assertThatThrownBy(()->service.validate(request(serviceId,UUID.randomUUID(),supplierId))).isInstanceOf(OperationalCatalogException.class);}
    @Test void failsClosedWhenCatalogIsUnavailable(){server.stop(0);assertThatThrownBy(()->service.validate(request(serviceId,null,null))).isInstanceOf(ResponseStatusException.class).hasMessageContaining("503");}
}
