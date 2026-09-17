package pt.glsmanagement.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class DownstreamErrorNormalizationFilterTest {
    @Test
    void downstreamCannotReplaceTheCanonicalErrorReference() {
        var writer = new GatewayErrorResponseWriter(new ObjectMapper().findAndRegisterModules());
        var errors = new DownstreamErrorNormalizationFilter(writer);
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/customers")
                .header(CorrelationIdFilter.HEADER, "canonical-id"));
        StepVerifier.create(new CorrelationIdFilter().filter(exchange, correlated ->
                errors.filter(correlated, current -> {
                    current.getResponse().getHeaders().set(CorrelationIdFilter.HEADER, "wrong-id");
                    current.getResponse().setStatusCode(HttpStatus.BAD_GATEWAY);
                    return current.getResponse().setComplete();
                }))).verifyComplete();
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("canonical-id").doesNotContain("wrong-id");
        assertThat(exchange.getResponse().getHeaders().getFirst(CorrelationIdFilter.HEADER)).isEqualTo("canonical-id");
    }
    @Test
    void replacesDownstreamErrorsAndDoesNotLeakTheirBody() {
        var writer = new GatewayErrorResponseWriter(new ObjectMapper().findAndRegisterModules());
        var filter = new DownstreamErrorNormalizationFilter(writer);
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/customers"));
        exchange.getResponse().getHeaders().set(CorrelationIdFilter.HEADER, "trace-456");

        StepVerifier.create(filter.filter(exchange, current -> {
            current.getResponse().setStatusCode(HttpStatus.CONFLICT);
            var bytes = "database constraint customer_vat_number_key".getBytes(StandardCharsets.UTF_8);
            return current.getResponse().writeWith(Mono.just(
                    new DefaultDataBufferFactory().wrap(bytes)));
        })).verifyComplete();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exchange.getResponse().getBodyAsString().block())
                .contains("O pedido entra em conflito com o estado atual do recurso.")
                .contains("trace-456")
                .doesNotContain("customer_vat_number_key");
    }

    @Test
    void givesBodylessRateLimitResponsesTheSameContract() {
        var writer = new GatewayErrorResponseWriter(new ObjectMapper().findAndRegisterModules());
        var filter = new DownstreamErrorNormalizationFilter(writer);
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/customers"));
        exchange.getResponse().getHeaders().set(CorrelationIdFilter.HEADER, "trace-789");

        StepVerifier.create(filter.filter(exchange, current -> {
            current.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
            return current.getResponse().setComplete();
        })).verifyComplete();

        assertThat(exchange.getResponse().getBodyAsString().block())
                .contains("demasiados pedidos")
                .contains("trace-789");
    }
}
