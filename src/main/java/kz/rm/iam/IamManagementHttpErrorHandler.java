package kz.rm.iam;
import kz.rm.http.RmProblems;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes=IamManagementController.class)
@Order(0)
public class IamManagementHttpErrorHandler {
    @ExceptionHandler(IamManagementNotFoundException.class)
    ResponseEntity<ProblemDetail> missing(IamManagementNotFoundException error){
        return RmProblems.response(HttpStatus.NOT_FOUND,error.code());
    }
}
