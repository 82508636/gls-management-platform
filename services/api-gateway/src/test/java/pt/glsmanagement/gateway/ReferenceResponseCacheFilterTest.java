package pt.glsmanagement.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceResponseCacheFilterTest {
    @Test
    void cachesOnlyReferenceReadsAndInvalidatesThemOnWrite() {
        var filter = new ReferenceResponseCacheFilter(Duration.ofMinutes(1), 10);
        var calls = new int[]{0};

        var first = exchange(HttpMethod.GET);
        StepVerifier.create(filter.filter(filter.captureResponse(first), current -> response(current, ++calls[0]))).verifyComplete();
        assertThat(first.getResponse().getHeaders().getFirst(ReferenceResponseCacheFilter.CACHE_HEADER)).isEqualTo("MISS");

        var second = exchange(HttpMethod.GET);
        StepVerifier.create(filter.filter(filter.captureResponse(second), current -> response(current, ++calls[0]))).verifyComplete();
        assertThat(second.getResponse().getBodyAsString().block()).isEqualTo("{\"call\":1}");
        assertThat(second.getResponse().getHeaders().getFirst(ReferenceResponseCacheFilter.CACHE_HEADER)).isEqualTo("HIT");
        assertThat(calls[0]).isEqualTo(1);

        var mutation = exchange(HttpMethod.POST);
        StepVerifier.create(filter.filter(mutation, current -> Mono.empty())).verifyComplete();
        var afterMutation = exchange(HttpMethod.GET);
        StepVerifier.create(filter.filter(filter.captureResponse(afterMutation), current -> response(current, ++calls[0]))).verifyComplete();
        assertThat(calls[0]).isEqualTo(2);
    }

    @Test
    void capturesBeforeNettyButLooksUpAfterRouteFilters() {
        var cache = new ReferenceResponseCacheFilter(Duration.ofSeconds(30), 10);
        assertThat(new ReferenceResponseCaptureFilter(cache).getOrder())
                .isLessThan(org.springframework.cloud.gateway.filter.NettyWriteResponseFilter.WRITE_RESPONSE_FILTER_ORDER);
        assertThat(cache.getOrder()).isEqualTo(1000);
    }

    private static MockServerWebExchange exchange(HttpMethod method) {
        return MockServerWebExchange.from(MockServerHttpRequest.method(method, "/api/reference-data/account-profiles"));
    }

    private static Mono<Void> response(ServerWebExchange exchange, int call) {
        exchange.getResponse().setStatusCode(HttpStatus.OK);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes = ("{\"call\":" + call + "}").getBytes(StandardCharsets.UTF_8);
        return exchange.getResponse().writeWith(Mono.just(new DefaultDataBufferFactory().wrap(bytes)));
    }
}
