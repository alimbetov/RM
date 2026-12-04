package kz.rm.organization;

import kz.rm.http.RmProblems;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** Only expected typed organization conflicts; unknown runtime failures stay internal. */
@RestControllerAdvice(assignableTypes={OrganizationLocationController.class,OrganizationCurrencyPolicyController.class,kz.rm.inventory.WarehouseIntelligenceController.class})
@Order(0)
public class OrganizationHttpErrorHandler {
    @ExceptionHandler(OrganizationNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(OrganizationNotFoundException ignored) {
        return RmProblems.response(HttpStatus.NOT_FOUND,"LOCATION_NOT_FOUND");
    }
    @ExceptionHandler(OrganizationConflictException.class)
    ResponseEntity<ProblemDetail> conflict(OrganizationConflictException error) {
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
}
