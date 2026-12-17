package pt.glsmanagement.platform.servicecatalog;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pt.glsmanagement.platform.web.ApiError;

@RestControllerAdvice(assignableTypes={CarrierReferenceController.class,AdditionalFeeController.class})
class SupplierCarrierExceptionHandler {
    @ExceptionHandler(SupplierCarrierUnavailableException.class)
    ResponseEntity<ApiError> unavailable(SupplierCarrierUnavailableException error) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiError.of(503,"Não foi possível validar o transportador."));
    }
}
