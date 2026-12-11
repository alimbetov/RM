package kz.rm.sales;

import kz.rm.url.ApiRoutes;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.http.BusinessHttpPage;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import kz.rm.sales.dto.*;
/** Qualification-only adapter; existing services enforce domain authorization. */
@kz.rm.http.BusinessApiAudit(status=kz.rm.http.BusinessApiAudit.Status.NEEDS_REWORK,
    findings={"FE-SAL-001"},journeys={"SELLER_ORDER_LIFECYCLE"})
@RestController
@RequestMapping(ApiRoutes.SALES_ORDERS)
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class SalesOrderController {
    private final NativeSessionService sessions;
    private final AuthenticatedSalesCommands commands;
    private final AuthenticatedSalesQueries queries;
    private final kz.rm.autoorder.NativeManualOrderCheckout manualOrders;
    public SalesOrderController(NativeSessionService sessions,AuthenticatedSalesCommands commands,AuthenticatedSalesQueries queries,
            kz.rm.autoorder.NativeManualOrderCheckout manualOrders) {
        this.sessions=sessions;
        this.commands=commands;
        this.queries=queries;
        this.manualOrders=manualOrders;
    }

    public record Confirm(@NotNull UUID warehouseId) {}
    public record ManualLine(@NotNull UUID offerId,@NotNull @Min(1) @Max(1000) Integer quantity,
                             @NotNull @PositiveOrZero Long expectedOfferVersion) {}
    public record ManualOrderRequest(@NotNull UUID customerId,@NotNull UUID contactId,
            @NotNull @PositiveOrZero Long expectedContactVersion,
            @NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey,
            @NotEmpty @Size(max=100) List<@NotNull @Valid ManualLine> lines) {}

    @PostMapping
    public kz.rm.autoorder.AutoOrderService.CheckoutResult create(HttpServletRequest request,@PathVariable UUID tenantId,
            @Valid @RequestBody ManualOrderRequest body){
        return manualOrders.create(NativeSessionCookie.require(request),tenantId,body.customerId(),body.contactId(),
            body.expectedContactVersion(),body.requestKey(),body.lines().stream().map(line->
                new kz.rm.autoorder.NativeManualOrderCheckout.Line(line.offerId(),line.quantity(),line.expectedOfferVersion())).toList());
    }

    /** CRM preflight failures cross the Sales adapter, not a CRM controller.
     * Preserve the reviewed manual-order 404 without exposing exception text. */
    @ExceptionHandler(kz.rm.crm.CrmNotFoundException.class)
    public org.springframework.http.ResponseEntity<org.springframework.http.ProblemDetail> manualContactNotFound(
            kz.rm.crm.CrmNotFoundException error) {
        return kz.rm.http.RmProblems.response(org.springframework.http.HttpStatus.NOT_FOUND,error.code().name());
    }

    @GetMapping
    public BusinessHttpPage<SalesOrderDto> search(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) @Pattern(regexp="PLACED|CONFIRMED|PREPARING|READY_FOR_PICKUP|REVERSE_PICK_PENDING|OUT_FOR_DELIVERY|COMPLETED|CANCELLED|REJECTED") String status,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant before,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(queries.search(a,tenantId,new SalesOrderSearch(status,from,before),page,size)));
    }

    @GetMapping(ApiRoutes.ORDER_DETAIL)
    public SalesOrderDetail get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID orderId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.detail(a,tenantId,orderId));
    }

    @GetMapping("/{orderId}/events")
    public List<SalesOrderDetail.StatusEvent> events(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID orderId,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.history(a,tenantId,orderId,page,size));
    }

    @PostMapping("/{orderId}/confirm")
    public SalesInventoryCommandService.CommandResult confirm(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID orderId,@Valid @RequestBody Confirm body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.confirm(a,tenantId,orderId,body.warehouseId()));
    }

    @PostMapping("/{orderId}/cancel")
    public SalesInventoryCommandService.CommandResult cancel(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID orderId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.cancel(a,tenantId,orderId));
    }

    @PostMapping("/{orderId}/fulfill")
    public SalesInventoryCommandService.CommandResult fulfill(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID orderId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.fulfill(a,tenantId,orderId));
    }

}
