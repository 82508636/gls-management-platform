package pt.glsmanagement.platform.servicecatalog;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class SupplierCarrierLookupTest {
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    private void authenticate(){var jwt=Jwt.withTokenValue("fixture-token").header("alg","none").subject("fixture").build();SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));}
    @Test void remoteValidationUsesSupplierAndNeverOldRepository(){
        var repo=mock(SupplierRepository.class);var builder=RestClient.builder().baseUrl("http://supplier-service:8088");var server=MockRestServiceServer.bindTo(builder).build();
        var id=UUID.randomUUID();authenticate();
        server.expect(requestTo("http://supplier-service:8088/api/supplier-service/carriers/"+id)).andExpect(method(HttpMethod.GET)).andExpect(header("Authorization","Bearer fixture-token")).andRespond(withSuccess("true",MediaType.APPLICATION_JSON));
        var lookup=new SupplierCarrierLookup(repo,builder.build());assertThat(lookup.active(id)).isTrue();server.verify();verifyNoInteractions(repo);
    }
    @Test void supplierFailureBlocksWithoutFallingBack(){
        var repo=mock(SupplierRepository.class);var builder=RestClient.builder().baseUrl("http://supplier-service:8088");var server=MockRestServiceServer.bindTo(builder).build();
        var id=UUID.randomUUID();authenticate();server.expect(requestTo("http://supplier-service:8088/api/supplier-service/carriers/"+id)).andRespond(withServerError());
        var lookup=new SupplierCarrierLookup(repo,builder.build());assertThatThrownBy(()->lookup.active(id)).isInstanceOf(SupplierCarrierUnavailableException.class);server.verify();verifyNoInteractions(repo);
    }
    @Test void missingAuthenticationIsNotTreatedAsValid(){
        var repo=mock(SupplierRepository.class);var lookup=new SupplierCarrierLookup(repo,RestClient.create());
        assertThatThrownBy(()->lookup.active(UUID.randomUUID())).isInstanceOf(SupplierCarrierUnavailableException.class);verifyNoInteractions(repo);
    }
}
