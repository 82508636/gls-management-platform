package pt.glsmanagement.platform.servicecatalog;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pt.glsmanagement.platform.web.ApiError;
@RestControllerAdvice(assignableTypes=AdditionalFeeController.class)
class AdditionalFeeExceptionHandler {
 @ExceptionHandler(OperationalCatalogException.class) ResponseEntity<ApiError> handle(OperationalCatalogException e){var status=switch(e.reason()){case NOT_FOUND->HttpStatus.NOT_FOUND;case DUPLICATE->HttpStatus.CONFLICT;case INVALID_CONFIGURATION->HttpStatus.UNPROCESSABLE_ENTITY;};return ResponseEntity.status(status).body(ApiError.of(status.value(),"Não foi possível validar ou guardar a taxa."));}
}
