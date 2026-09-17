package pt.glsmanagement.gateway;

import org.reactivestreams.Publisher;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Replaces heterogeneous downstream error bodies with the platform error contract. */
@Component
final class DownstreamErrorNormalizationFilter implements GlobalFilter, Ordered {
    private final GatewayErrorResponseWriter responseWriter;

    DownstreamErrorNormalizationFilter(GatewayErrorResponseWriter responseWriter) {
        this.responseWriter = responseWriter;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var decorated = new ServerHttpResponseDecorator(exchange.getResponse()) {
            @Override
            public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
                HttpStatusCode status = getStatusCode();
                if (status == null || status.value() < 400) return super.writeWith(body);
                return Flux.from(body)
                        .doOnNext(DataBufferUtils::release)
                        .then(Mono.defer(() -> {
                            getDelegate().getHeaders().remove("Content-Length");
                            restoreCorrelation(exchange, getDelegate());
                            return responseWriter.write(getDelegate(), status,
                                    GatewayErrorResponseWriter.messageFor(status));
                        }));
            }

            @Override
            public Mono<Void> writeAndFlushWith(Publisher<? extends Publisher<? extends DataBuffer>> body) {
                return writeWith(Flux.from(body).flatMapSequential(value -> value));
            }

            @Override
            public Mono<Void> setComplete() {
                HttpStatusCode status = getStatusCode();
                if (status == null || status.value() < 400) return super.setComplete();
                getDelegate().getHeaders().remove("Content-Length");
                restoreCorrelation(exchange, getDelegate());
                return responseWriter.write(getDelegate(), status,
                        GatewayErrorResponseWriter.messageFor(status));
            }
        };
        return chain.filter(exchange.mutate().response(decorated).build());
    }

    @Override
    public int getOrder() {
        return -1;
    }

    private static void restoreCorrelation(ServerWebExchange exchange, ServerHttpResponse response) {
        String id = exchange.getAttribute(pt.glsmanagement.observability.CorrelationId.ATTRIBUTE);
        if (id != null) response.getHeaders().set(CorrelationIdFilter.HEADER, id);
    }
}
