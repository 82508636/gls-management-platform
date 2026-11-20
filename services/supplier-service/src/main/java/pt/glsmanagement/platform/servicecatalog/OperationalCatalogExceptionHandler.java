package pt.glsmanagement.platform.servicecatalog;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pt.glsmanagement.platform.web.ApiError;

@RestControllerAdvice(assignableTypes = SupplierController.class)
class OperationalCatalogExceptionHandler {
    @ExceptionHandler(OperationalCatalogException.class)
    ResponseEntity<ApiError> handle(OperationalCatalogException exception) {
        var status = switch (exception.reason()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case DUPLICATE -> HttpStatus.CONFLICT;
            case INVALID_CONFIGURATION -> HttpStatus.UNPROCESSABLE_ENTITY;
        };
        return ResponseEntity.status(status).body(ApiError.of(status.value(), "Não foi possível concluir a operação sobre o fornecedor."));
    }

    @ExceptionHandler({DataIntegrityViolationException.class, org.springframework.orm.ObjectOptimisticLockingFailureException.class})
    ResponseEntity<ApiError> conflict(Exception exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of(HttpStatus.CONFLICT.value(), "Não foi possível guardar o fornecedor."));
    }
}
