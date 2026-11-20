package pt.glsmanagement.workforce.collaborator;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.slf4j.MDC;
import java.util.*;

@RestControllerAdvice(assignableTypes={CollaboratorController.class,DossierController.class})
class CollaboratorExceptionHandler {
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class) ResponseEntity<?> tooLarge(Exception e){return error(413,"Cada ficheiro pode ter até 1 MiB.");}
    @ExceptionHandler(ResponseStatusException.class) ResponseEntity<?> domain(ResponseStatusException e){return error(e.getStatusCode().value(),e.getReason());}
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    ResponseEntity<?> invalid(Exception e){return error(400,"Confirme os campos obrigatórios e os formatos introduzidos.");}
    @ExceptionHandler(DataIntegrityViolationException.class) ResponseEntity<?> conflict(Exception e){return error(409,"Não foi possível guardar: os dados de referência foram alterados. Atualize e tente novamente.");}
    @ExceptionHandler(Exception.class) ResponseEntity<?> unexpected(Exception e){return error(500,"Não foi possível concluir a operação.");}
    private ResponseEntity<?> error(int status,String message){return ResponseEntity.status(status).body(Map.of("status",status,"message",message,"traceId",Objects.toString(MDC.get("traceId"),"")));}
}
