package pt.glsmanagement.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;

@Component
final class GatewayErrorResponseWriter {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(GatewayErrorResponseWriter.class);
    private final ObjectMapper objectMapper;

    GatewayErrorResponseWriter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    Mono<Void> write(ServerHttpResponse response, HttpStatusCode status, String message) {
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().set(HttpHeaders.CACHE_CONTROL, "no-store");
        var body = new LinkedHashMap<String, Object>();
        body.put("timestamp", OffsetDateTime.now(ZoneOffset.UTC));
        body.put("status", status.value());
        body.put("message", message);
        String traceId = response.getHeaders().getFirst(CorrelationIdFilter.HEADER);
        if (traceId != null) {
            body.put("traceId", traceId);
            LOG.info("request.error traceId={} status={}", traceId, status.value());
        }
        try {
            byte[] bytes = objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
            return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
        } catch (Exception serializationFailure) {
            return response.setComplete();
        }
    }

    static String messageFor(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> "O pedido é inválido.";
            case 401 -> "É necessário iniciar sessão para continuar.";
            case 403 -> "Não tem permissão para realizar esta operação.";
            case 404 -> "O recurso pedido não existe.";
            case 405 -> "O método HTTP não é permitido para este recurso.";
            case 409 -> "O pedido entra em conflito com o estado atual do recurso.";
            case 413, 431 -> "O pedido excede o tamanho permitido.";
            case 429 -> "Foram efetuados demasiados pedidos. Tente novamente dentro de momentos.";
            case 502, 503 -> "O serviço está temporariamente indisponível.";
            case 504 -> "O serviço demorou demasiado tempo a responder.";
            default -> "Ocorreu um erro interno ao processar o pedido.";
        };
    }
}
