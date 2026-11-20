package pt.glsmanagement.gateway;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.composite.CompositeMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import pt.glsmanagement.observability.DependencyFailureClassifier;
import pt.glsmanagement.observability.JmlMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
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
    private static final Logger LOGGER = LoggerFactory.getLogger(IdentityAccessWebFilter.class);
    private final WebClient identity;
    private final GatewayErrorResponseWriter responseWriter;
    private final Duration timeout;
    private final JmlMetrics metrics;

    @Autowired
    IdentityAccessWebFilter(
            WebClient.Builder builder,
            GatewayErrorResponseWriter responseWriter,
            ObjectProvider<MeterRegistry> registry,
            @Value("${app.identity-validation.base-url:http://localhost:8084}") String baseUrl,
            @Value("${app.identity-validation.timeout:5s}") Duration timeout) {
        this.identity = builder.baseUrl(baseUrl).build();
        this.responseWriter = responseWriter;
        this.timeout = timeout;
        this.metrics = new JmlMetrics(registry.getIfAvailable(CompositeMeterRegistry::new));
    }

    IdentityAccessWebFilter(WebClient identity, GatewayErrorResponseWriter responseWriter, Duration timeout) {
        this(identity, responseWriter, timeout, JmlMetrics.noop());
    }

    IdentityAccessWebFilter(WebClient identity, GatewayErrorResponseWriter responseWriter, Duration timeout,
                           MeterRegistry registry) {
        this(identity, responseWriter, timeout, new JmlMetrics(registry));
    }

    private IdentityAccessWebFilter(WebClient identity, GatewayErrorResponseWriter responseWriter, Duration timeout,
                                    JmlMetrics metrics) {
        this.identity = identity;
        this.responseWriter = responseWriter;
        this.timeout = timeout;
        this.metrics = metrics;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!exchange.getRequest().getPath().value().startsWith("/api/")) return chain.filter(exchange);
        return exchange.getPrincipal().ofType(JwtAuthenticationToken.class)
                .map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(optional -> optional.<Mono<Void>>map(authentication -> Mono.defer(() -> {
                    var attempt = metrics.start();
                    return identity.get()
                        .uri("/internal/v1/identity-service/access-decisions/self")
                        .headers(headers -> {
                            headers.setBearerAuth(authentication.getToken().getTokenValue());
                            String id = exchange.getRequest().getHeaders().getFirst(CorrelationIdFilter.HEADER);
                            if (pt.glsmanagement.observability.CorrelationId.valid(id))
                                headers.set(CorrelationIdFilter.HEADER, id);
                        })
                        .retrieve()
                        .bodyToMono(AccessDecision.class)
                        .timeout(timeout)
                        .materialize()
                        // Finish before routing, so target-service failures/duration are never attributed to JML.
                        .doOnNext(signal -> attempt.complete(signal.hasValue() && signal.get().allowed() != null
                                ? (signal.get().allowed() ? JmlMetrics.Outcome.ALLOWED : JmlMetrics.Outcome.DENIED)
                                : isTimeout(signal.getThrowable())
                                        ? JmlMetrics.Outcome.TIMEOUT : JmlMetrics.Outcome.ERROR))
                        .doOnCancel(() -> attempt.complete(JmlMetrics.Outcome.CANCELLED))
                        .flatMap(signal -> {
                            if (!signal.hasValue() || signal.get().allowed() == null) {
                                var failure = signal.getThrowable();
                                var cause = failure;
                                for (int depth = 0; cause != null && cause.getCause() != null
                                        && cause.getCause() != cause && depth < 32; depth++) {
                                    cause = cause.getCause();
                                }
                                // Log only types/status: exception messages and bodies may contain sensitive data.
                                LOGGER.warn("JML decision failed traceId={} error={} rootCause={} httpStatus={} timeoutMs={}",
                                        exchange.getResponse().getHeaders().getFirst(CorrelationIdFilter.HEADER),
                                        failure == null ? (signal.hasValue() ? "InvalidResponse" : "EmptyResponse")
                                                : failure.getClass().getSimpleName(),
                                        cause == null ? "none" : cause.getClass().getSimpleName(),
                                        failure instanceof WebClientResponseException responseFailure
                                                ? responseFailure.getStatusCode().value() : "none",
                                        timeout.toMillis());
                                return responseWriter.write(exchange.getResponse(), HttpStatus.SERVICE_UNAVAILABLE,
                                        "Não foi possível confirmar o estado da sessão.");
                            }
                            return signal.get().allowed()
                                    ? chain.filter(exchange)
                                    : responseWriter.write(exchange.getResponse(), HttpStatus.UNAUTHORIZED,
                                            "A sessão foi revogada ou o perfil foi alterado.");
                        });
                }))
                        .orElseGet(() -> chain.filter(exchange)));
    }

    private static boolean isTimeout(Throwable failure) {
        return DependencyFailureClassifier.isTimeout(failure)
                || failure instanceof WebClientResponseException response
                        && (response.getStatusCode().value() == 408 || response.getStatusCode().value() == 504);
    }

    record AccessDecision(Boolean allowed) { }
}
