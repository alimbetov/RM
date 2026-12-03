package kz.rm.sales;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class PickingRecoveryController {
    private final NativeSessionService sessions;
    private final SalesOrderPreparationService picking;
    public PickingRecoveryController(NativeSessionService sessions,SalesOrderPreparationService picking) {
        this.sessions=sessions;
        this.picking=picking;
    }
    public record Command(@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Report(@NotNull SalesOrderPreparationService.ExceptionReason reason,UUID lineId,@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Physical(@NotNull @PositiveOrZero Integer verifiedQuantity,@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Repack(@NotNull UUID itemId,@NotNull @Min(1) @Max(1000) Integer quantity,@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @GetMapping("/current")
    public ResponseEntity<SalesOrderPreparationService.PreparationException> current(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->ResponseEntity.ofNullable(picking.getOpenException(a,tenantId,orderId,warehouseId)));
    }

    @PostMapping
    public SalesOrderPreparationService.Receipt report(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@Valid @RequestBody Report body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->picking.reportException(a,tenantId,orderId,warehouseId,body.reason(),body.lineId(),body.expectedVersion(),body.requestKey()));
    }

    @PostMapping("/{incidentId}/resolve-physical")
    public SalesOrderPreparationService.Receipt resolve(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@PathVariable UUID incidentId,@Valid @RequestBody Physical body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->picking.resolvePhysicalException(a,tenantId,orderId,warehouseId,incidentId,body.verifiedQuantity(),body.expectedVersion(),body.requestKey()));
    }

    @PostMapping("/{incidentId}/repack/{lineId}")
    public SalesOrderPreparationService.Receipt repack(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@PathVariable UUID incidentId,@PathVariable UUID lineId,@Valid @RequestBody Repack body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->picking.confirmRepackReturn(a,tenantId,orderId,warehouseId,incidentId,lineId,body.itemId(),body.quantity(),body.expectedVersion(),body.requestKey()));
    }

    @PostMapping("/{incidentId}/restart")
    public SalesOrderPreparationService.Receipt restart(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@PathVariable UUID incidentId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->picking.restartInterruptedPreparation(a,tenantId,orderId,warehouseId,incidentId,body.expectedVersion(),body.requestKey()));
    }

    @PostMapping("/{incidentId}/decline-buyer-change")
    public SalesOrderPreparationService.Receipt decline(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@PathVariable UUID incidentId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->picking.declineBuyerChange(a,tenantId,orderId,warehouseId,incidentId,body.expectedVersion(),body.requestKey()));
    }

}
