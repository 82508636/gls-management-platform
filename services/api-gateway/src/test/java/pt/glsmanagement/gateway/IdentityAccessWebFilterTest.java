package pt.glsmanagement.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import pt.glsmanagement.observability.JmlMetrics;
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
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class IdentityAccessWebFilterTest {
    // Virtual Reactor time prevents class loading / host CPU contention from triggering the
    // one-second test timeout. Only the explicit timeout test advances scheduler time.
    @Test
    void measuresOnlyJmlEvenWhenTheTargetFailsLater() {
        var clock = new MockClock();
        var registry = new SimpleMeterRegistry(SimpleConfig.DEFAULT, clock);
        var client = WebClient.builder().exchangeFunction(request -> {
            clock.add(Duration.ofMillis(125));
            return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json")
                    .body("{\"allowed\":true}").build());
        }).build();
        StepVerifier.withVirtualTime(() -> filter(client, registry).filter(authenticatedExchange(), ignored -> {
            clock.add(Duration.ofSeconds(10));
            return Mono.error(new IllegalStateException("target error with token=secret"));
        })).expectErrorMessage("target error with token=secret").verify();
        assertMetric(registry, "allowed", 1);
        assertMetric(registry, "error", 0);
        assertThat(registry.get(JmlMetrics.TIMER_NAME).tag("outcome", "allowed").timer()
                .totalTime(TimeUnit.MILLISECONDS)).isEqualTo(125);
    }

    @Test
    void distinguishesRevocationTechnicalErrorsAndMalformedOrEmptyResponses() {
        for (var scenario : Map.of("{\"allowed\":false}", "denied", "not-json", "error", "", "error",
                "{}", "error", "{\"allowed\":null}", "error").entrySet()) {
            var registry = new SimpleMeterRegistry();
            var client = WebClient.builder().exchangeFunction(request -> Mono.just(
                    ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json")
                            .body(scenario.getKey()).build())).build();
            var exchange = authenticatedExchange();
            StepVerifier.withVirtualTime(() -> filter(client, registry).filter(exchange, ignored -> Mono.error(new AssertionError("routed"))))
                    .verifyComplete();
            assertMetric(registry, scenario.getValue(), 1);
            if (scenario.getValue().equals("error")) assertMetric(registry, "denied", 0);
            assertThat(exchange.getResponse().getStatusCode()).isEqualTo(
                    scenario.getValue().equals("denied") ? HttpStatus.UNAUTHORIZED : HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    @Test
    void distinguishesHttpTimeoutsFromOtherTransportErrorsWithoutRecordingTheirBodies() {
        for (var status : java.util.List.of(HttpStatus.REQUEST_TIMEOUT, HttpStatus.GATEWAY_TIMEOUT,
                HttpStatus.SERVICE_UNAVAILABLE)) {
            var registry = new SimpleMeterRegistry();
            var client = WebClient.builder().exchangeFunction(request -> Mono.just(ClientResponse.create(status)
                    .body("NIF=500225680 password=secret Authorization=Bearer issued-token").build())).build();
            var exchange = authenticatedExchange();
            StepVerifier.withVirtualTime(() -> filter(client, registry).filter(exchange, ignored -> Mono.empty())).verifyComplete();
            assertMetric(registry, status == HttpStatus.SERVICE_UNAVAILABLE ? "error" : "timeout", 1);
            assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    @Test
    void recordsAnActualReactiveTimeoutExactlyOnce() {
        var registry = new SimpleMeterRegistry();
        var client = WebClient.builder().exchangeFunction(request -> Mono.never()).build();
        var exchange = authenticatedExchange();
        StepVerifier.withVirtualTime(() -> filter(client, registry).filter(exchange, ignored -> Mono.empty()))
                .thenAwait(Duration.ofSeconds(2)).verifyComplete();
        assertMetric(registry, "timeout", 1);
        assertMetric(registry, "cancelled", 0);
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void cancellationIsSeparateAndNeverCountedAsAnError() {
        var registry = new SimpleMeterRegistry();
        var client = WebClient.builder().exchangeFunction(request -> Mono.never()).build();
        reactor.test.scheduler.VirtualTimeScheduler.getOrSet();
        try {
            var subscription = filter(client, registry).filter(authenticatedExchange(), ignored -> Mono.empty()).subscribe();
            subscription.dispose();
        } finally {
            reactor.test.scheduler.VirtualTimeScheduler.reset();
        }
        assertMetric(registry, "cancelled", 1);
        assertMetric(registry, "error", 0);
    }

    @Test
    void doesNotMeasureRequestsWhichSkipJml() {
        var registry = new SimpleMeterRegistry();
        var client = WebClient.builder().exchangeFunction(request -> Mono.error(new AssertionError("JML called"))).build();
        StepVerifier.withVirtualTime(() -> filter(client, registry).filter(
                MockServerWebExchange.from(MockServerHttpRequest.get("/api/customers")), ignored -> Mono.empty()))
                .verifyComplete();
        StepVerifier.withVirtualTime(() -> filter(client, registry).filter(
                authenticatedExchange().mutate().request(request -> request.path("/actuator/health")).build(),
                ignored -> Mono.empty())).verifyComplete();
        assertThat(registry.get(JmlMetrics.TIMER_NAME).timers()).allSatisfy(timer -> assertThat(timer.count()).isZero());
    }

    private static void assertMetric(SimpleMeterRegistry registry, String outcome, long count) {
        assertThat(registry.get(JmlMetrics.TIMER_NAME).tag("outcome", outcome).timer().count()).isEqualTo(count);
        assertThat(registry.getMeters()).hasSize(5).allSatisfy(meter -> {
            assertThat(meter.getId().getTags()).hasSize(1).allSatisfy(tag -> {
                assertThat(tag.getKey()).isEqualTo("outcome");
                assertThat(tag.getValue()).isIn("allowed", "denied", "error", "timeout", "cancelled");
            });
        });
    }

    private static IdentityAccessWebFilter filter(WebClient webClient, SimpleMeterRegistry registry) {
        return new IdentityAccessWebFilter(webClient,
                new GatewayErrorResponseWriter(new ObjectMapper().findAndRegisterModules()), Duration.ofSeconds(1), registry);
    }

    @Test
    void forwardsTheSameIdentifierToJmlAndToAnErrorResponse() {
        var client = WebClient.builder().exchangeFunction(request -> {
            assertThat(request.headers().getFirst(CorrelationIdFilter.HEADER)).isEqualTo("jml-request-123");
            return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json")
                    .body("{\"allowed\":false}").build());
        }).build();
        var exchange = authenticatedExchange().mutate().request(request ->
                request.header(CorrelationIdFilter.HEADER, "jml-request-123")).build();
        StepVerifier.withVirtualTime(() -> new CorrelationIdFilter().filter(exchange, current ->
                filter(client).filter(current, ignored -> Mono.empty()))).verifyComplete();
        assertThat(((MockServerHttpResponse) exchange.getResponse()).getBodyAsString().block())
                .contains("\"traceId\":\"jml-request-123\"");
        assertThat(exchange.getResponse().getHeaders().getFirst(CorrelationIdFilter.HEADER)).isEqualTo("jml-request-123");
    }
    @Test
    void rejectsARevokedTokenBeforeCallingTheRoute() {
        var filter = filterWithDecision("{\"allowed\":false}");
        var exchange = authenticatedExchange();
        var called = new boolean[]{false};

        StepVerifier.withVirtualTime(() -> filter.filter(exchange, ignored -> { called[0] = true; return Mono.empty(); }))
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

        StepVerifier.withVirtualTime(() -> filter.filter(exchange, ignored -> Mono.empty())).verifyComplete();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(((MockServerHttpResponse) exchange.getResponse()).getBodyAsString().block())
                .contains("confirmar o estado da sessão");
    }

    @Test
    void doesNotMisclassifyADownstreamFailureAsAnIdentityOutage() {
        var filter = filterWithDecision("{\"allowed\":true}");

        StepVerifier.withVirtualTime(() -> filter.filter(authenticatedExchange(),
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
