package kz.rm.sales;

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
@RequestMapping("/api/v1/tenants/{tenantId}/sales/orders")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class SalesOrderController {
    private final NativeSessionService sessions;
    private final AuthenticatedSalesCommands commands;
    private final AuthenticatedSalesQueries queries;
    public SalesOrderController(NativeSessionService sessions,AuthenticatedSalesCommands commands,AuthenticatedSalesQueries queries) {
        this.sessions=sessions;
        this.commands=commands;
        this.queries=queries;
    }

    public record Confirm(@NotNull UUID warehouseId) {}

    @GetMapping
    public BusinessHttpPage<SalesOrderDto> search(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) @Pattern(regexp="PLACED|CONFIRMED|PREPARING|READY_FOR_PICKUP|REVERSE_PICK_PENDING|OUT_FOR_DELIVERY|COMPLETED|CANCELLED|REJECTED") String status,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant before,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->BusinessHttpPage.from(queries.search(a,tenantId,new SalesOrderSearch(status,from,before),page,size)));
    }

    @GetMapping("/{orderId}")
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
