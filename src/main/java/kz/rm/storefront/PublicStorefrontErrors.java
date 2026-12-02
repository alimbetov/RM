package kz.rm.storefront;

import kz.rm.http.RmProblems;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Scoped only to the anonymous projection. No tenant/QR status oracle. */
@RestControllerAdvice(assignableTypes=PublicStorefrontController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PublicStorefrontErrors {
    @ExceptionHandler({PublicPublicationUnavailable.class,PublicCurrencyUnavailable.class})
    ResponseEntity<ProblemDetail> unavailable(RuntimeException ignored){
        return RmProblems.response(HttpStatus.NOT_FOUND,"PUBLIC_PUBLICATION_UNAVAILABLE");
    }
}
