package pt.glsmanagement.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "management.health.redis.enabled=false",
        "management.endpoint.health.group.readiness.include=readinessState",
        "app.identity-validation.enabled=false"
})
// SpringBootTest disables non-memory registries unless observability is explicitly enabled.
// Exercise the real Prometheus exporter, not a mocked registry or scrape response.
@AutoConfigureObservability
class PrometheusIsolationTest {
    @LocalServerPort int applicationPort;
    @Value("${local.management.port}") int managementPort;
    @MockitoBean ReactiveJwtDecoder decoder;

    @Test
    void servesNativeMetricsOnlyOnTheInternalListener() {
        var publicClient = client(applicationPort);
        publicClient.get().uri("/livez?vatNumber=PRIVATE-VAT-SENTINEL")
                .header("X-Correlation-ID", "PRIVATE-TRACE-SENTINEL")
                .exchange().expectStatus().isOk();
        publicClient.get().uri("/actuator/prometheus").exchange().expectStatus().isUnauthorized();
        publicClient.head().uri("/actuator/prometheus").exchange().expectStatus().isUnauthorized();
        var jwt = Jwt.withTokenValue("PRIVATE-TOKEN-SENTINEL").header("alg", "RS256")
                .subject("PRIVATE-USER-SENTINEL").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).claim("scope", "ADMIN").build();
        when(decoder.decode("PRIVATE-TOKEN-SENTINEL")).thenReturn(Mono.just(jwt));
        publicClient.get().uri("/actuator/prometheus")
                .headers(headers -> headers.setBearerAuth("PRIVATE-TOKEN-SENTINEL"))
                .header("X-Forwarded-Port", String.valueOf(managementPort))
                .exchange().expectStatus().isForbidden();

        var internalClient = client(managementPort);
        assertThat(managementPort).isNotEqualTo(applicationPort);
        internalClient.head().uri("/actuator/prometheus").exchange().expectStatus().isOk();
        String scrape = internalClient.get().uri("/actuator/prometheus").exchange()
                .expectStatus().isOk().expectBody(String.class).returnResult().getResponseBody();
        assertThat(scrape).contains("jvm_memory_used_bytes", "Metaspace", "jvm_gc_",
                        "http_server_requests_seconds_count", "http_server_requests_seconds_sum",
                        "http_server_requests_seconds_bucket", "application=\"api-gateway\"")
                .doesNotContain("PRIVATE-VAT-SENTINEL", "PRIVATE-TRACE-SENTINEL",
                        "PRIVATE-TOKEN-SENTINEL", "PRIVATE-USER-SENTINEL");
        internalClient.post().uri("/actuator/prometheus").exchange().expectStatus().isUnauthorized();
        internalClient.get().uri("/actuator/env").exchange().expectStatus().isUnauthorized();
    }

    private WebTestClient client(int port) {
        return WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(10)).build();
    }
}
