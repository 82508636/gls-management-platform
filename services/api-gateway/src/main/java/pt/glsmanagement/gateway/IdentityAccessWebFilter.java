package pt.glsmanagement.gateway;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Optional;

/**
 * Enforces the current JML decision before routing or serving any cached API response.
 * A decision outage fails closed so an old, cryptographically valid JWT cannot regain access.
 */
@Component
@Order(-50)
@ConditionalOnProperty(name = "app.identity-validation.enabled", havingValue = "true", matchIfMissing = true)
final class IdentityAccessWebFilter implements WebFilter {
    private final WebClient identity;
    private final GatewayErrorResponseWriter responseWriter;
    private final Duration timeout;

    @Autowired
    IdentityAccessWebFilter(
            WebClient.Builder builder,
            GatewayErrorResponseWriter responseWriter,
            @Value("${app.identity-validation.base-url:http://localhost:8084}") String baseUrl,
            @Value("${app.identity-validation.timeout:2s}") Duration timeout) {
        this.identity = builder.baseUrl(baseUrl).build();
        this.responseWriter = responseWriter;
        this.timeout = timeout;
    }

    IdentityAccessWebFilter(WebClient identity, GatewayErrorResponseWriter responseWriter, Duration timeout) {
        this.identity = identity;
        this.responseWriter = responseWriter;
        this.timeout = timeout;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!exchange.getRequest().getPath().value().startsWith("/api/")) return chain.filter(exchange);
        return exchange.getPrincipal().ofType(JwtAuthenticationToken.class)
                .map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(optional -> optional.<Mono<Void>>map(authentication -> identity.get()
                        .uri("/internal/v1/access-decisions/self")
                        .headers(headers -> headers.setBearerAuth(authentication.getToken().getTokenValue()))
                        .retrieve()
                        .bodyToMono(AccessDecision.class)
                        .timeout(timeout)
                        .materialize()
                        .flatMap(signal -> {
                            if (!signal.hasValue()) {
                                return responseWriter.write(exchange.getResponse(), HttpStatus.SERVICE_UNAVAILABLE,
                                        "Não foi possível confirmar o estado da sessão.");
                            }
                            return signal.get().allowed()
                                    ? chain.filter(exchange)
                                    : responseWriter.write(exchange.getResponse(), HttpStatus.UNAUTHORIZED,
                                            "A sessão foi revogada ou o perfil foi alterado.");
                        }))
                        .orElseGet(() -> chain.filter(exchange)));
    }

    record AccessDecision(boolean allowed) { }
}
