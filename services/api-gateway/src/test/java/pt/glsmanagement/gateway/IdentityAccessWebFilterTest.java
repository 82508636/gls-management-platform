package pt.glsmanagement.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpResponse;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class IdentityAccessWebFilterTest {
    @Test
    void rejectsARevokedTokenBeforeCallingTheRoute() {
        var filter = filterWithDecision("{\"allowed\":false}");
        var exchange = authenticatedExchange();
        var called = new boolean[]{false};

        StepVerifier.create(filter.filter(exchange, ignored -> { called[0] = true; return Mono.empty(); }))
                .verifyComplete();

        assertThat(called[0]).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(((MockServerHttpResponse) exchange.getResponse()).getBodyAsString().block())
                .contains("sessão foi revogada");
    }

    @Test
    void failsClosedWhenTheDecisionServiceIsUnavailable() {
        var webClient = WebClient.builder().exchangeFunction(request ->
                Mono.error(new IllegalStateException("identity unavailable"))).build();
        var filter = filter(webClient);
        var exchange = authenticatedExchange();

        StepVerifier.create(filter.filter(exchange, ignored -> Mono.empty())).verifyComplete();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(((MockServerHttpResponse) exchange.getResponse()).getBodyAsString().block())
                .contains("confirmar o estado da sessão");
    }

    @Test
    void doesNotMisclassifyADownstreamFailureAsAnIdentityOutage() {
        var filter = filterWithDecision("{\"allowed\":true}");

        StepVerifier.create(filter.filter(authenticatedExchange(),
                        ignored -> Mono.error(new IllegalStateException("downstream"))))
                .expectErrorMessage("downstream")
                .verify();
    }

    private static IdentityAccessWebFilter filterWithDecision(String json) {
        return filter(WebClient.builder().exchangeFunction(request -> Mono.just(
                ClientResponse.create(HttpStatus.OK)
                        .header("Content-Type", "application/json")
                        .body(json)
                        .build())).build());
    }

    private static IdentityAccessWebFilter filter(WebClient webClient) {
        var writer = new GatewayErrorResponseWriter(new ObjectMapper().findAndRegisterModules());
        return new IdentityAccessWebFilter(webClient, writer, Duration.ofSeconds(1));
    }

    private static ServerWebExchange authenticatedExchange() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/customers"));
        var jwt = new Jwt("token", Instant.now(), Instant.now().plusSeconds(60),
                Map.of("alg", "none"), Map.of("sub", "user"));
        return exchange.mutate().principal(Mono.just(new JwtAuthenticationToken(jwt))).build();
    }
}
