package pt.glsmanagement.platform.pricing;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import pt.glsmanagement.platform.web.ApiError;

@RestControllerAdvice(assignableTypes = {PricingController.class, PricingQuoteController.class, ServicePriceController.class, ServiceQuoteController.class, CustomerPricingController.class, CustomerPriceCustomizationController.class, PlanFeeController.class})
class PricingExceptionHandler {
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> unreadable(org.springframework.http.converter.HttpMessageNotReadableException ignored) {
        return ResponseEntity.badRequest().body(ApiError.of(400,"Formato inválido: use quantidades inteiras e pesos/dimensões numéricos."));
    }
    @ExceptionHandler(org.springframework.web.client.RestClientException.class)
    ResponseEntity<ApiError> integration(org.springframework.web.client.RestClientException exception) {
        if(exception instanceof org.springframework.web.client.RestClientResponseException remote && remote.getStatusCode().value()==404)
            return ResponseEntity.status(409).body(ApiError.of(409,"O cliente não existe ou já não está disponível."));
        return ResponseEntity.status(503).body(ApiError.of(503,"Não foi possível consultar os clientes ou os serviços para validar a tabela."));
    }
    @ExceptionHandler(PricingException.class)
    ResponseEntity<ApiError> handle(PricingException exception) {
        var status = switch (exception.reason()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case DUPLICATE, INVALID_STATE, CUSTOMER_PLAN_MISSING, CUSTOMER_PLAN_UNAVAILABLE, CUSTOMER_PLAN_MISMATCH -> HttpStatus.CONFLICT;
            case INVALID_CONFIGURATION, OUT_OF_RANGE, INVALID_WEIGHT, INVALID_CALCULATION -> HttpStatus.BAD_REQUEST;
            case INELIGIBLE_DESTINATION -> HttpStatus.UNPROCESSABLE_ENTITY;
        };
        var message = status == HttpStatus.NOT_FOUND ? "Não foi possível encontrar o recurso solicitado."
                : status == HttpStatus.CONFLICT ? "Não foi possível guardar os dados."
                : "Não foi possível calcular com os dados enviados.";
        message = switch(exception.reason()) {
            case INVALID_WEIGHT, INVALID_CALCULATION -> exception.getMessage();
            case CUSTOMER_PLAN_MISSING -> "O cliente não tem tabela de preços associada. Configure-a no perfil do cliente.";
            case CUSTOMER_PLAN_UNAVAILABLE -> "O cliente ou a tabela associada não está disponível para a data do envio. Não existe tabela de recurso automática.";
            case CUSTOMER_PLAN_MISMATCH -> "A tabela indicada não corresponde à tabela associada ao cliente. Atualize os dados do envio.";
            case INELIGIBLE_DESTINATION -> "O serviço não está ativo ou não cobre o país e código postal de entrega. Selecione um serviço elegível para o destino final.";
            default -> message;
        };
        return ResponseEntity.status(status).body(new ApiError(java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC),status.value(),message,exception.reason().name()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> validation(MethodArgumentNotValidException exception) {
        if(exception.getBindingResult().getFieldErrors().stream().anyMatch(e->e.getField().matches(".*(Weight|weight|parcelCount|pieces|length|width|height).*")))
            return ResponseEntity.badRequest().body(ApiError.of(400,"Verifique o peso líquido positivo, as quantidades inteiras positivas e as dimensões da mercadoria."));
        return ResponseEntity.badRequest().body(ApiError.of(400, "Não foi possível validar os dados enviados."));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiError> conflict(DataIntegrityViolationException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of(409, "Não foi possível guardar os dados."));
    }
}
