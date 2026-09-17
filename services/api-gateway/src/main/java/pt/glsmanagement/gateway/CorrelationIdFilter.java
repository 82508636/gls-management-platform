package pt.glsmanagement.gateway;

import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import pt.glsmanagement.observability.CorrelationId;
import org.slf4j.LoggerFactory;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
final class CorrelationIdFilter implements WebFilter, Ordered {
    static final String HEADER = CorrelationId.HEADER;
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(CorrelationIdFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String correlationId = CorrelationId.resolve(exchange.getRequest().getHeaders().get(HEADER));
        exchange.getAttributes().put(CorrelationId.ATTRIBUTE, correlationId);
        var request = exchange.getRequest().mutate().headers(headers -> {
            headers.remove(HEADER);
            headers.add(HEADER, correlationId);
        }).build();
        var response = exchange.getResponse();
        response.getHeaders().set(HEADER, correlationId);
        response.getHeaders().set(HttpHeaders.CACHE_CONTROL, "no-store");
        response.beforeCommit(() -> {
            response.getHeaders().set(HEADER, correlationId);
            response.getHeaders().set(HttpHeaders.CACHE_CONTROL, "no-store");
            return Mono.empty();
        });
        // Reactive work changes threads: use request-local state, never a shared ThreadLocal/MDC.
        return Mono.defer(() -> {
            long started = System.nanoTime();
            var failed = new AtomicBoolean();
            return chain.filter(exchange.mutate().request(request).build())
                    .doOnError(error -> failed.set(true))
                    .doFinally(signal -> {
                        if (request.getPath().value().startsWith("/api/")) {
                            LOG.info("request.completed traceId={} scope=api method={} status={} durationMs={} signal={}",
                                    correlationId, CorrelationId.method(request.getMethod().name()),
                                    response.getStatusCode() == null ? (failed.get() ? 0 : 200)
                                            : response.getStatusCode().value(),
                                    (System.nanoTime() - started) / 1_000_000, signal.name());
                        }
                    });
        }).contextWrite(context -> context.put(CorrelationId.MDC_KEY, correlationId));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
