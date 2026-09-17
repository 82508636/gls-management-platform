package pt.glsmanagement.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
class CorrelationIdFilterTest {
    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void concurrentReactiveRequestsKeepTheirContextAcrossSchedulerHops() {
        var requests = reactor.core.publisher.Flux.range(0, 64).flatMap(index -> {
            String id = "reactive-" + index;
            var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/customers")
                    .header(CorrelationIdFilter.HEADER, id));
            return filter.filter(exchange, forwarded -> Mono.delay(java.time.Duration.ofMillis(index % 4))
                    .publishOn(reactor.core.scheduler.Schedulers.parallel())
                    .then(Mono.deferContextual(context -> {
                        assertThat(context.<String>get("traceId")).isEqualTo(id);
                        assertThat(forwarded.getRequest().getHeaders().getFirst(CorrelationIdFilter.HEADER)).isEqualTo(id);
                        assertThat(org.slf4j.MDC.get("traceId")).isNull();
                        return forwarded.getResponse().setComplete();
                    })))
                    .then(Mono.fromRunnable(() -> assertThat(exchange.getResponse().getHeaders()
                            .getFirst(CorrelationIdFilter.HEADER)).isEqualTo(id)));
        }, 16);
        StepVerifier.create(requests).verifyComplete();
    }

    @Test
    void replacesMultipleHeadersAndDoesNotLogSecrets(org.springframework.boot.test.system.CapturedOutput output) {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/PRIVATE_PATH?password=PRIVATE_QUERY")
                .header(CorrelationIdFilter.HEADER, "one", "two")
                .header("Authorization", "Bearer PRIVATE_TOKEN"));
        StepVerifier.create(filter.filter(exchange, forwarded -> {
            var headers = forwarded.getRequest().getHeaders().get(CorrelationIdFilter.HEADER);
            assertThat(headers).hasSize(1);
            assertThatCode(() -> java.util.UUID.fromString(headers.getFirst())).doesNotThrowAnyException();
            return Mono.error(new IllegalStateException("PRIVATE_EXCEPTION"));
        })).expectError(IllegalStateException.class).verify();
        assertThat(output.getAll()).doesNotContain("PRIVATE_TOKEN", "PRIVATE_QUERY", "PRIVATE_PATH", "PRIVATE_EXCEPTION");
    }

    @Test
    void preservesSafeCorrelationIdAndPropagatesItBothWays() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/customers")
                .header(CorrelationIdFilter.HEADER, "request-123"));
        var forwarded = new AtomicReference<String>();

        StepVerifier.create(filter.filter(exchange, current -> {
            forwarded.set(current.getRequest().getHeaders().getFirst(CorrelationIdFilter.HEADER));
            return Mono.empty();
        })).verifyComplete();

        assertThat(forwarded).hasValue("request-123");
        assertThat(exchange.getResponse().getHeaders().getFirst(CorrelationIdFilter.HEADER))
                .isEqualTo("request-123");
        assertThat(exchange.getResponse().getHeaders().getCacheControl()).isEqualTo("no-store");
    }

    @Test
    void replacesUnsafeCorrelationId() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/customers")
                .header(CorrelationIdFilter.HEADER, "invalid value with spaces"));
        var forwarded = new AtomicReference<String>();

        StepVerifier.create(filter.filter(exchange, current -> {
            forwarded.set(current.getRequest().getHeaders().getFirst(CorrelationIdFilter.HEADER));
            return Mono.empty();
        })).verifyComplete();

        assertThat(forwarded.get()).isNotBlank().doesNotContain(" ");
        assertThat(forwarded.get()).isEqualTo(exchange.getResponse().getHeaders()
                .getFirst(CorrelationIdFilter.HEADER));
    }
}
