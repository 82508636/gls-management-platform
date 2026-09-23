package pt.glsmanagement.gateway;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

@Component
@Order(-2)
final class GatewayExceptionHandler implements WebExceptionHandler {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(GatewayExceptionHandler.class);
    private final GatewayErrorResponseWriter responseWriter;

    GatewayExceptionHandler(GatewayErrorResponseWriter responseWriter) {
        this.responseWriter = responseWriter;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable failure) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(failure);
        }
        HttpStatusCode status = statusFor(failure);
        // Class names only: exception messages may contain tokens, URLs or payloads.
        LOG.warn("request.failure traceId={} status={} error={}",
                exchange.getResponse().getHeaders().getFirst(CorrelationIdFilter.HEADER),
                status.value(), failure.getClass().getSimpleName());
        return responseWriter.write(exchange.getResponse(), status, GatewayErrorResponseWriter.messageFor(status));
    }

    private static HttpStatusCode statusFor(Throwable failure) {
        if (failure instanceof ResponseStatusException responseStatusException) {
            return responseStatusException.getStatusCode();
        }
        if (hasCause(failure, ConnectException.class)) {
            return HttpStatus.SERVICE_UNAVAILABLE;
        }
        if (hasNamedCause(failure, "CallNotPermittedException")
                || hasNamedCause(failure, "BulkheadFullException")) {
            return HttpStatus.SERVICE_UNAVAILABLE;
        }
        if (hasCause(failure, TimeoutException.class) || hasTimeoutCause(failure)) {
            return HttpStatus.GATEWAY_TIMEOUT;
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    private static boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (type.isInstance(current)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasTimeoutCause(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current.getClass().getSimpleName().contains("TimeoutException")) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasNamedCause(Throwable failure, String simpleName) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current.getClass().getSimpleName().equals(simpleName)) return true;
        }
        return false;
    }
}
