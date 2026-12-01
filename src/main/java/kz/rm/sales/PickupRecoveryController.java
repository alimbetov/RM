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
@RequestMapping("/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class PickupRecoveryController {
    private final NativeSessionService sessions;
    private final SalesPickupHandoverService pickup;
    public PickupRecoveryController(NativeSessionService sessions,SalesPickupHandoverService pickup) {
        this.sessions=sessions;
        this.pickup=pickup;
    }
    public record Command(@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Reverse(@NotNull UUID itemId,@NotNull @Min(1) @Max(1000) Integer quantity,@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @PostMapping("/no-show")
    public SalesOrderPreparationService.Receipt noShow(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->pickup.startPickupNoShowRecovery(a,tenantId,orderId,warehouseId,body.expectedVersion(),body.requestKey()));
    }

    @PostMapping("/buyer-change")
    public SalesOrderPreparationService.Receipt change(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->pickup.startBuyerChangeRecovery(a,tenantId,orderId,warehouseId,body.expectedVersion(),body.requestKey()));
    }

    @PostMapping("/lines/{lineId}/reverse")
    public SalesOrderPreparationService.Receipt reverse(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@PathVariable UUID lineId,@Valid @RequestBody Reverse body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->pickup.confirmReversePickLine(a,tenantId,orderId,warehouseId,lineId,body.itemId(),body.quantity(),body.expectedVersion(),body.requestKey()));
    }

    @PostMapping("/complete")
    public SalesOrderPreparationService.Receipt complete(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->pickup.completePickupNoShowRecovery(a,tenantId,orderId,warehouseId,body.expectedVersion(),body.requestKey()));
    }

}
