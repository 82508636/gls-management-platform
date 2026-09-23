package pt.glsmanagement.gateway;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.NettyWriteResponseFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Install the decorator before Netty captures the response; lookup remains after rate limiting. */
@Component
final class ReferenceResponseCaptureFilter implements GlobalFilter, Ordered {
    private final ReferenceResponseCacheFilter cache;

    ReferenceResponseCaptureFilter(ReferenceResponseCacheFilter cache) { this.cache = cache; }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return chain.filter(cache.captureResponse(exchange));
    }

    @Override
    public int getOrder() { return NettyWriteResponseFilter.WRITE_RESPONSE_FILTER_ORDER - 1; }
}
