package kz.rm.tasks;
import kz.rm.http.RmProblems;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes={TaskResponsibilityController.class,TaskController.class,TaskCrmController.class,TaskReadModelController.class,TaskManagementController.class})
@Order(0)
public class TaskResponsibilityHttpErrorHandler {
    @ExceptionHandler(TaskConflictException.class)
    ResponseEntity<ProblemDetail> conflict(TaskConflictException error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code());
    }
}
