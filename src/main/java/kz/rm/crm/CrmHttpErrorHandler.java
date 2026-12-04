package kz.rm.crm;

import kz.rm.http.RmProblems;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** Only typed expected failures; no message matching or raw database details. */
@RestControllerAdvice(assignableTypes={CrmCustomerController.class,CrmContactController.class,
        CrmCategoryController.class,CrmContractController.class,CrmInteractionController.class,CustomerIntelligenceController.class,CrmBuyerLinkController.class,BuyerCrmLinkController.class})
@Order(0)
public class CrmHttpErrorHandler {
    @ExceptionHandler(CrmConflictException.class)
    ResponseEntity<ProblemDetail> conflict(CrmConflictException error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(CrmNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(CrmNotFoundException error){
        return RmProblems.response(HttpStatus.NOT_FOUND,error.code().name());
    }
    @ExceptionHandler(org.springframework.dao.OptimisticLockingFailureException.class)
    ResponseEntity<ProblemDetail> optimistic(org.springframework.dao.OptimisticLockingFailureException ignored){
        return RmProblems.response(HttpStatus.CONFLICT,"CRM_CONCURRENT_UPDATE");
    }
}
