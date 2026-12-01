package kz.rm.geo;

import kz.rm.http.RmProblems;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes=KatoReferenceController.class)
@Order(0)
public class KatoReferenceHttpErrorHandler {
    @ExceptionHandler(KatoReferenceNotFoundException.class)
    ResponseEntity<ProblemDetail> missing(KatoReferenceNotFoundException ignored){
        return RmProblems.response(HttpStatus.NOT_FOUND,"KATO_TERRITORY_NOT_FOUND");
    }
}
