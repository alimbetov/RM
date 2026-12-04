package kz.rm.inventory;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Qualification-only REST boundary; services own authorization and business rules. */
@kz.rm.http.BusinessApiAudit(status=kz.rm.http.BusinessApiAudit.Status.NEEDS_REWORK,
    findings={"FE-INV-001"},journeys={"INVENTORY_RECONCILIATION_REOPEN"})
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/inventory/reconciliation")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class InventoryReconciliationController {
    private final NativeSessionService sessions;
    private final InventoryReconciliationHttpService reconciliation;
    public InventoryReconciliationController(NativeSessionService sessions,InventoryReconciliationHttpService reconciliation) {
        this.sessions=sessions;
        this.reconciliation=reconciliation;
    }

    public record Advance(@NotNull @Min(1) @Max(20) Integer size) {}

    @GetMapping("/positions/{locationId}/{itemId}")
    public AuthenticatedInventoryReconciliation.Result inspect(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID locationId,@PathVariable UUID itemId) {
        return sessions.withActorRepeatableRead(NativeSessionCookie.require(request),a->reconciliation.inspect(a,tenantId,locationId,itemId));
    }

    @GetMapping("/positions")
    public AuthenticatedInventoryReconciliation.Batch scan(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) UUID afterLocationId,@RequestParam(required=false) UUID afterItemId,@RequestParam(defaultValue="20") @Min(1) @Max(50) int size) {
        return sessions.withActorRepeatableRead(NativeSessionCookie.require(request),a->reconciliation.scan(a,tenantId,afterLocationId,afterItemId,size));
    }

    @PostMapping("/runs")
    public AuthenticatedInventoryReconciliationRuns.Run start(HttpServletRequest request,@PathVariable UUID tenantId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->reconciliation.start(a,tenantId));
    }

    @GetMapping("/runs")
    public List<AuthenticatedInventoryReconciliationRuns.Run> list(HttpServletRequest request,
            @PathVariable UUID tenantId,@RequestParam(required=false) AuthenticatedInventoryReconciliationRuns.Status status,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->reconciliation.list(a,tenantId,status,page,size));
    }

    @GetMapping("/runs/{runId}")
    public AuthenticatedInventoryReconciliationRuns.Run get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID runId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->reconciliation.get(a,tenantId,runId));
    }

    @PostMapping("/runs/{runId}/advance")
    public AuthenticatedInventoryReconciliationRuns.Step advance(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID runId,@Valid @RequestBody Advance body) {
        return sessions.withActorRepeatableRead(NativeSessionCookie.require(request),a->reconciliation.advance(a,tenantId,runId,body.size()));
    }

    @PostMapping("/runs/{runId}/fail")
    public AuthenticatedInventoryReconciliationRuns.Run fail(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID runId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->reconciliation.fail(a,tenantId,runId));
    }

    @GetMapping("/runs/{runId}/findings")
    public List<AuthenticatedInventoryReconciliationRuns.Finding> findings(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID runId,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->reconciliation.findings(a,tenantId,runId,page,size));
    }

}
