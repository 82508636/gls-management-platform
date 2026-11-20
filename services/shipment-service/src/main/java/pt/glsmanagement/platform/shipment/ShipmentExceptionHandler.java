package pt.glsmanagement.platform.shipment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

@RestControllerAdvice(assignableTypes = {ShipmentController.class,CollectionController.class})
class ShipmentExceptionHandler {
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> unreadable(org.springframework.http.converter.HttpMessageNotReadableException ignored) {
        return response(HttpStatus.BAD_REQUEST,"Formato inválido: use quantidades inteiras e pesos/dimensões numéricos.");
    }
    private static final Logger log = LoggerFactory.getLogger(ShipmentExceptionHandler.class);

    @ExceptionHandler(ShipmentException.class)
    ResponseEntity<ApiError> shipment(ShipmentException exception) {
        log.debug("Shipment operation rejected: {}", exception.reason());
        return switch (exception.reason()) {
            case CONFLICT -> response(HttpStatus.CONFLICT,exception.getMessage());
            case INVALID_WEIGHT, INVALID_CALCULATION -> response(HttpStatus.BAD_REQUEST, exception.getMessage());
            case NOT_FOUND -> response(HttpStatus.NOT_FOUND,
                    "Não foi possível encontrar os dados necessários ao envio.");
            case CUSTOMER_UNAVAILABLE -> response(HttpStatus.SERVICE_UNAVAILABLE,
                    "O serviço de clientes está temporariamente indisponível.");
            case PRICING_UNAVAILABLE -> response(HttpStatus.SERVICE_UNAVAILABLE,
                    "O serviço de preços está temporariamente indisponível.");
            case INVALID_DATA -> response(HttpStatus.BAD_REQUEST,
                    "Não foi possível validar os dados do envio.");
            case INELIGIBLE_DESTINATION -> response(HttpStatus.UNPROCESSABLE_ENTITY,
                    "O serviço não está ativo ou não cobre o país e código postal de entrega. Selecione um serviço elegível para o destino final.");
            case CUSTOMER_PRICING_INVALID -> response(HttpStatus.CONFLICT,
                    "A tabela associada ao cliente não está disponível para este envio ou foi alterada. Verifique a associação e a validade no perfil do cliente.");
        };
    }

    @ExceptionHandler(org.springframework.orm.ObjectOptimisticLockingFailureException.class)
    ResponseEntity<ApiError> concurrent(org.springframework.orm.ObjectOptimisticLockingFailureException exception) {
        return response(HttpStatus.CONFLICT,"O envio foi alterado por outro utilizador. Volte a abrir o envio antes de editar.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> validation(MethodArgumentNotValidException exception) {
        if(exception.getBindingResult().getFieldErrors().stream().anyMatch(e->e.getField().matches(".*(Weight|weight|parcelCount|pieces|length|width|height).*")))
            return response(HttpStatus.BAD_REQUEST,"Verifique o peso líquido positivo, as quantidades inteiras positivas e as dimensões da mercadoria.");
        return response(HttpStatus.BAD_REQUEST, "Não foi possível validar os dados do envio.");
    }

    private static ResponseEntity<ApiError> response(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(new ApiError(
                OffsetDateTime.now(ZoneOffset.UTC), status.value(), message, Map.of()));
    }

    record ApiError(OffsetDateTime timestamp, int status, String message, Map<String, String> fields) {}
}
