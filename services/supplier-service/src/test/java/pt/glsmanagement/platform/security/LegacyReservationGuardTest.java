package pt.glsmanagement.platform.security;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class LegacyReservationGuardTest {
    private final RestClient.Builder builder=RestClient.builder();
    private final MockRestServiceServer server=MockRestServiceServer.bindTo(builder).build();
    private final URI endpoint=URI.create("http://catalog-service:8085/internal/legacy-supplier-reservation");

    @Test void forwardsUserTokenAndKeyAndReadsOnlyBoolean() {
        server.expect(requestTo(endpoint)).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization","Bearer token-test"))
                .andExpect(header("X-Legacy-Operation-Key","key-test-00000001"))
                .andRespond(withSuccess("{\"reserved\":true}",MediaType.APPLICATION_JSON));
        var guard=LegacyReservationGuardConfiguration.create(builder.build(),endpoint);
        assertThat(guard.exists("key-test-00000001","token-test")).isTrue();server.verify();
    }
    @Test void unexpectedStatusFailsClosedEvenIfBodyClaimsAbsent() {
        server.expect(requestTo(endpoint)).andRespond(withStatus(HttpStatus.FOUND).contentType(MediaType.APPLICATION_JSON).body("{\"reserved\":false}"));
        var guard=LegacyReservationGuardConfiguration.create(builder.build(),endpoint);
        assertThatThrownBy(()->guard.exists("key-test-00000001","token-test")).isInstanceOf(RuntimeException.class);
    }
    @Test void invalidBodyFailsClosed() {
        server.expect(requestTo(endpoint)).andRespond(withSuccess("{}",MediaType.APPLICATION_JSON));
        var guard=LegacyReservationGuardConfiguration.create(builder.build(),endpoint);
        assertThatThrownBy(()->guard.exists("key-test-00000001","token-test")).isInstanceOf(RuntimeException.class);
    }
    @Test void arbitraryRemoteHostIsRejected() {
        assertThatThrownBy(()->new LegacyReservationGuardConfiguration().legacyReservationGuard("http://outside.example"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
