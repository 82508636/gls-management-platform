package pt.glsmanagement.security;

import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import pt.glsmanagement.observability.JmlMetrics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.security.oauth2.resource.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RemoteIdentityAccessTokenValidatorTest {
    private HttpServer server;

    @Test
    void recordsDecisionsAndEmptyOrMalformedResponsesWithoutSensitiveLabels() {
        for (var scenario : java.util.Map.of("{\"allowed\":true}", "allowed", "{\"allowed\":false}", "denied",
                "", "error", "not-json", "error", "{}", "error", "{\"allowed\":null}", "error").entrySet()) {
            var registry = new SimpleMeterRegistry();
            var builder = RestClient.builder().baseUrl("http://identity.test");
            var mock = MockRestServiceServer.bindTo(builder).build();
            mock.expect(requestTo("http://identity.test/internal/v1/identity-service/access-decisions/self"))
                    .andRespond(withSuccess(scenario.getKey(), MediaType.APPLICATION_JSON));
            var result = new RemoteIdentityAccessTokenValidator(builder.build(), registry).validate(jwt());
            assertThat(result.hasErrors()).isEqualTo(!scenario.getValue().equals("allowed"));
            assertMetric(registry, scenario.getValue(), 1);
            if (scenario.getValue().equals("error")) {
                assertMetric(registry, "denied", 0);
                assertThat(result.getErrors()).singleElement().satisfies(error ->
                        assertThat(error.getDescription()).isEqualTo("The platform access decision is unavailable"));
            }
            mock.verify();
        }
    }

    @Test
    void recordsSocketTimeoutAndFailsClosed() {
        var registry = new SimpleMeterRegistry();
        var client = RestClient.builder().baseUrl("http://identity.test")
                .requestFactory((uri, method) -> { throw new SocketTimeoutException("sensitive text"); }).build();
        assertThat(new RemoteIdentityAccessTokenValidator(client, registry).validate(jwt()).hasErrors()).isTrue();
        assertMetric(registry, "timeout", 1);
        assertMetric(registry, "error", 0);
    }

    @Test
    void recordsHttpTimeoutSeparatelyFromTechnicalErrors() {
        for (var status : java.util.List.of(HttpStatus.REQUEST_TIMEOUT, HttpStatus.GATEWAY_TIMEOUT,
                HttpStatus.SERVICE_UNAVAILABLE)) {
            var registry = new SimpleMeterRegistry();
            var builder = RestClient.builder().baseUrl("http://identity.test");
            var mock = MockRestServiceServer.bindTo(builder).build();
            mock.expect(requestTo("http://identity.test/internal/v1/identity-service/access-decisions/self"))
                    .andRespond(withStatus(status).body("Authorization=Bearer issued-token NIF=509999999 password=secret"));
            assertThat(new RemoteIdentityAccessTokenValidator(builder.build(), registry).validate(jwt()).hasErrors()).isTrue();
            assertMetric(registry, status == HttpStatus.SERVICE_UNAVAILABLE ? "error" : "timeout", 1);
            mock.verify();
        }
    }

    private static void assertMetric(SimpleMeterRegistry registry, String outcome, long count) {
        assertThat(registry.get(JmlMetrics.TIMER_NAME).tag("outcome", outcome).timer().count()).isEqualTo(count);
        assertThat(registry.getMeters()).hasSize(5).allSatisfy(meter -> {
            assertThat(meter.getId().getTags()).hasSize(1).allSatisfy(tag -> {
                assertThat(tag.getKey()).isEqualTo("outcome");
                assertThat(tag.getValue()).isIn("allowed", "denied", "timeout", "error", "cancelled");
            });
        });
    }

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void installsTheIdentityAwareDecoderBeforeTheSpringDefault() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        OAuth2ResourceServerAutoConfiguration.class,
                        IdentityAwareJwtDecoderAutoConfiguration.class))
                .withPropertyValues(
                        "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://issuer.test/realms/ltft",
                        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://issuer.test/certs",
                        "ltft.security.identity.base-url=http://identity.test")
                .run(context -> {
                    assertThat(context).hasSingleBean(JwtDecoder.class);
                    assertThat(context).hasBean("identityAwareJwtDecoder");
                });
    }

    @Test
    void acceptsAnExplicitPositiveDecisionAndForwardsTheSameToken() throws Exception {
        server = server((exchange) -> {
            assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer issued-token");
            respond(exchange, 200, "{\"allowed\":true}");
        });

        var result = validator(server).validate(jwt());

        assertThat(result.hasErrors()).isFalse();
    }

    @Test
    void rejectsAnExplicitRevocation() throws Exception {
        server = server((exchange) -> respond(exchange, 200, "{\"allowed\":false}"));

        var result = validator(server).validate(jwt());

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.getErrors().iterator().next().getErrorCode()).isEqualTo("invalid_token");
    }

    @Test
    void failsClosedWhenIdentityIsUnavailable() {
        var validator = new RemoteIdentityAccessTokenValidator(
                RestClient.builder().baseUrl("http://127.0.0.1:1").build());

        assertThat(validator.validate(jwt()).hasErrors()).isTrue();
    }

    private static RemoteIdentityAccessTokenValidator validator(HttpServer server) {
        return new RemoteIdentityAccessTokenValidator(RestClient.builder()
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort()).build());
    }

    private static HttpServer server(com.sun.net.httpserver.HttpHandler handler) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/identity-service/access-decisions/self", handler);
        server.start();
        return server;
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String json)
            throws java.io.IOException {
        var body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        try (var output = exchange.getResponseBody()) { output.write(body); }
    }

    private static Jwt jwt() {
        var now = Instant.now();
        return Jwt.withTokenValue("issued-token").header("alg", "none").subject("subject")
                .issuedAt(now).expiresAt(now.plusSeconds(300)).build();
    }
}
