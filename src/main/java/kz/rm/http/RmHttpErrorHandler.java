package kz.rm.http;

import kz.rm.iam.IamAccessException;
import kz.rm.iam.IamLifecycleException;
import kz.rm.iam.IamProfileException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Existing scoped legacy handlers retain priority; new controllers use this contract.
 * Unknown IllegalStateException is NOT a conflict. No message-based classification.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class RmHttpErrorHandler {
    @ExceptionHandler(kz.rm.iam.NativeRateLimitException.class)
    ResponseEntity<ProblemDetail> rateLimited(kz.rm.iam.NativeRateLimitException ignored) {
        return RmProblems.response(HttpStatus.TOO_MANY_REQUESTS,"AUTH_RATE_LIMITED");
    }
    @ExceptionHandler(IamAccessException.class)
    ResponseEntity<ProblemDetail> iamAccess(IamAccessException error) {
        HttpStatus status=switch(error.code()) {
            case INVALID_CREDENTIALS,INVALID_SESSION -> HttpStatus.UNAUTHORIZED;
            case INVALID_PROOF -> HttpStatus.BAD_REQUEST;
            case EMAIL_UNAVAILABLE,OWNER_TRANSFER_REQUIRED,ADMIN_REVOCATION_REQUIRED -> HttpStatus.CONFLICT;
            case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
        };
        return RmProblems.response(status,error.code().name());
    }
    @ExceptionHandler(IamLifecycleException.class)
    ResponseEntity<ProblemDetail> lifecycle(IamLifecycleException error) {
        return RmProblems.response(error.code()==IamLifecycleException.Code.CREDENTIAL_BUSY?
                HttpStatus.SERVICE_UNAVAILABLE:HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(IamProfileException.class)
    ResponseEntity<ProblemDetail> profile(IamProfileException error) {
        return RmProblems.response(error.code()==IamProfileException.Code.PROFILE_NOT_PROVISIONED?
                HttpStatus.NOT_FOUND:HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler({org.springframework.web.bind.MethodArgumentNotValidException.class,
            org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class,
            jakarta.validation.ConstraintViolationException.class,IllegalArgumentException.class})
    ResponseEntity<ProblemDetail> invalid(Exception ignored) {
        return RmProblems.response(HttpStatus.BAD_REQUEST,"INVALID_REQUEST");
    }
    @ExceptionHandler(org.springframework.web.method.annotation.HandlerMethodValidationException.class)
    ResponseEntity<ProblemDetail> methodValidation(org.springframework.web.method.annotation.HandlerMethodValidationException error) {
        return error.isForReturnValue()
                ? RmProblems.response(HttpStatus.INTERNAL_SERVER_ERROR,"INTERNAL_ERROR")
                : RmProblems.response(HttpStatus.BAD_REQUEST,"INVALID_REQUEST");
    }
    @ExceptionHandler(SecurityException.class)
    ResponseEntity<ProblemDetail> denied(SecurityException ignored) {
        return RmProblems.response(HttpStatus.FORBIDDEN,"ACCESS_DENIED");
    }
    @ExceptionHandler(java.io.IOException.class)
    ResponseEntity<ProblemDetail> binaryIo(java.io.IOException ignored) {
        return RmProblems.response(HttpStatus.SERVICE_UNAVAILABLE,"BINARY_IO_UNAVAILABLE");
    }
    @ExceptionHandler(kz.rm.sales.PickingConflictException.class)
    ResponseEntity<ProblemDetail> pickingConflict(kz.rm.sales.PickingConflictException error) {
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(kz.rm.sales.SalesOrderConflictException.class)
    ResponseEntity<ProblemDetail> salesOrderConflict(kz.rm.sales.SalesOrderConflictException error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(kz.rm.sales.CommercialConflictException.class)
    ResponseEntity<ProblemDetail> commercialConflict(kz.rm.sales.CommercialConflictException error) {
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(kz.rm.fx.FxSellerConflictException.class)
    ResponseEntity<ProblemDetail> fxSellerConflict(kz.rm.fx.FxSellerConflictException error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(kz.rm.fx.auto.FxAutoConflictException.class)
    ResponseEntity<ProblemDetail> fxAutoConflict(kz.rm.fx.auto.FxAutoConflictException error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(kz.rm.inventory.InventoryReservationConflict.class)
    ResponseEntity<ProblemDetail> inventoryReservationConflict(kz.rm.inventory.InventoryReservationConflict error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code());
    }
    @ExceptionHandler(kz.rm.inventory.InventoryStocktakeConflict.class)
    ResponseEntity<ProblemDetail> stocktakeConflict(kz.rm.inventory.InventoryStocktakeConflict error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(kz.rm.inventory.InventoryStocktakeNotFound.class)
    ResponseEntity<ProblemDetail> stocktakeNotFound(kz.rm.inventory.InventoryStocktakeNotFound error){
        return RmProblems.response(HttpStatus.NOT_FOUND,"STOCKTAKE_NOT_FOUND");
    }
    @ExceptionHandler(kz.rm.inventory.InventoryReconciliationNotFoundException.class)
    ResponseEntity<ProblemDetail> reconciliationNotFound(kz.rm.inventory.InventoryReconciliationNotFoundException error){
        return RmProblems.response(HttpStatus.NOT_FOUND,"RECONCILIATION_RUN_NOT_FOUND");
    }
    @ExceptionHandler(kz.rm.storefront.StorefrontNotFoundException.class)
    ResponseEntity<ProblemDetail> storefrontNotFound(kz.rm.storefront.StorefrontNotFoundException error){
        return RmProblems.response(HttpStatus.NOT_FOUND,error.code().name());
    }
    @ExceptionHandler(kz.rm.storefront.StorefrontConflictException.class)
    ResponseEntity<ProblemDetail> storefrontConflict(kz.rm.storefront.StorefrontConflictException error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(kz.rm.catalog.CatalogItemConflictException.class)
    ResponseEntity<ProblemDetail> catalogItemConflict(kz.rm.catalog.CatalogItemConflictException error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(kz.rm.catalog.CatalogGroupConflictException.class)
    ResponseEntity<ProblemDetail> catalogGroupConflict(kz.rm.catalog.CatalogGroupConflictException error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(kz.rm.files.GalleryConflict.class)
    ResponseEntity<ProblemDetail> galleryConflict(kz.rm.files.GalleryConflict error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code());
    }
    @ExceptionHandler(kz.rm.files.FileUploadConflict.class)
    ResponseEntity<ProblemDetail> fileUploadConflict(kz.rm.files.FileUploadConflict error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code());
    }
    @ExceptionHandler(kz.rm.evt.EventPolicyConflict.class)
    ResponseEntity<ProblemDetail> eventPolicyConflict(kz.rm.evt.EventPolicyConflict error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(kz.rm.intelligence.ReportJobConflict.class)
    ResponseEntity<ProblemDetail> reportJobConflict(kz.rm.intelligence.ReportJobConflict error){
        return RmProblems.response(HttpStatus.CONFLICT,error.code().name());
    }
    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<ProblemDetail> internal(IllegalStateException ignored) {
        return RmProblems.response(HttpStatus.INTERNAL_SERVER_ERROR,"INTERNAL_ERROR");
    }
}
