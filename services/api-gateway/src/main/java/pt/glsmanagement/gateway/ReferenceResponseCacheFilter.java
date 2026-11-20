package pt.glsmanagement.gateway;

import org.reactivestreams.Publisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Small bounded cache exclusively for role-invariant reference catalogues. */
@Component
final class ReferenceResponseCacheFilter implements GlobalFilter, Ordered {
    static final String CACHE_HEADER = "X-Platform-Cache";
    private static final Set<String> CACHEABLE_PREFIXES = Set.of(
            "/api/reference-data/", "/api/service-groups", "/api/billing/zones");

    private final ConcurrentHashMap<String, CachedResponse> cache = new ConcurrentHashMap<>();
    private final Duration ttl;
    private final int maxEntries;
    private static final String CACHE_KEY = ReferenceResponseCacheFilter.class.getName() + ".key";

    ReferenceResponseCacheFilter(
            @Value("${app.reference-cache.ttl:30s}") Duration ttl,
            @Value("${app.reference-cache.max-entries:256}") int maxEntries) {
        this.ttl = ttl;
        this.maxEntries = Math.max(1, maxEntries);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        if (!isReferencePath(path)) return chain.filter(exchange);
        if (exchange.getRequest().getMethod() != HttpMethod.GET) {
            cache.clear();
            return chain.filter(exchange);
        }

        String key = exchange.getRequest().getURI().getRawPath() + "?"
                + String.valueOf(exchange.getRequest().getURI().getRawQuery());
        CachedResponse cached = cache.get(key);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            exchange.getResponse().setStatusCode(HttpStatus.OK);
            exchange.getResponse().getHeaders().setContentType(cached.contentType());
            exchange.getResponse().getHeaders().set(CACHE_HEADER, "HIT");
            return exchange.getResponse().writeWith(Mono.just(
                    exchange.getResponse().bufferFactory().wrap(cached.body())));
        }
        if (cached != null) cache.remove(key, cached);

        exchange.getAttributes().put(CACHE_KEY, key);
        return chain.filter(exchange);
    }

    ServerWebExchange captureResponse(ServerWebExchange exchange) {
        if (exchange.getRequest().getMethod() != HttpMethod.GET
                || !isReferencePath(exchange.getRequest().getPath().value())) return exchange;
        var decorated = new ServerHttpResponseDecorator(exchange.getResponse()) {
            @Override
            public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
                String key = exchange.getAttribute(CACHE_KEY);
                if (key == null || getStatusCode() == null || getStatusCode().value() != 200) return super.writeWith(body);
                return DataBufferUtils.join(Flux.from(body)).flatMap(joined -> {
                    byte[] bytes = new byte[joined.readableByteCount()];
                    joined.read(bytes);
                    DataBufferUtils.release(joined);
                    var contentType = getHeaders().getContentType();
                    if (contentType != null && bytes.length > 0) {
                        evictIfFull();
                        cache.put(key, new CachedResponse(bytes, contentType, Instant.now().plus(ttl)));
                        getHeaders().set(CACHE_HEADER, "MISS");
                    }
                    getHeaders().remove("Content-Length");
                    return super.writeWith(Mono.just(bufferFactory().wrap(bytes)));
                });
            }
        };
        return exchange.mutate().response(decorated).build();
    }

    private void evictIfFull() {
        if (cache.size() < maxEntries) return;
        cache.entrySet().stream().min(Comparator.comparing(entry -> entry.getValue().expiresAt()))
                .ifPresent(entry -> cache.remove(entry.getKey(), entry.getValue()));
    }

    private static boolean isReferencePath(String path) {
        if (path.equals("/api/reference-data/drivers") || path.startsWith("/api/reference-data/drivers/")) return false;
        return CACHEABLE_PREFIXES.stream().anyMatch(prefix ->
                path.equals(prefix) || path.startsWith(prefix.endsWith("/") ? prefix : prefix + "/"));
    }

    // Run cache lookup after route security headers, rate limiting and circuit breakers.
    @Override public int getOrder() { return 1000; }

    private record CachedResponse(byte[] body, org.springframework.http.MediaType contentType, Instant expiresAt) { }
}
