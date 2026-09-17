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

@RestControllerAdvice(assignableTypes = ShipmentController.class)
class ShipmentExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ShipmentExceptionHandler.class);

    @ExceptionHandler(ShipmentException.class)
    ResponseEntity<ApiError> shipment(ShipmentException exception) {
        log.debug("Shipment operation rejected: {}", exception.reason());
        return switch (exception.reason()) {
            case NOT_FOUND -> response(HttpStatus.NOT_FOUND,
                    "Não foi possível encontrar os dados necessários ao envio.");
            case CUSTOMER_UNAVAILABLE -> response(HttpStatus.SERVICE_UNAVAILABLE,
                    "O serviço de clientes está temporariamente indisponível.");
            case PRICING_UNAVAILABLE -> response(HttpStatus.SERVICE_UNAVAILABLE,
                    "O serviço de preços está temporariamente indisponível.");
            case INVALID_DATA -> response(HttpStatus.BAD_REQUEST,
                    "Não foi possível validar os dados do envio.");
        };
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> validation(MethodArgumentNotValidException ignored) {
        return response(HttpStatus.BAD_REQUEST, "Não foi possível validar os dados do envio.");
    }

    private static ResponseEntity<ApiError> response(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(new ApiError(
                OffsetDateTime.now(ZoneOffset.UTC), status.value(), message, Map.of()));
    }

    record ApiError(OffsetDateTime timestamp, int status, String message, Map<String, String> fields) {}
}
