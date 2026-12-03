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
@RequestMapping("/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class PickingController {
    private final NativeSessionService sessions;
    private final SalesOrderPreparationService picking;
    public PickingController(NativeSessionService sessions,SalesOrderPreparationService picking) {
        this.sessions=sessions;
        this.picking=picking;
    }
    public record Command(@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Assign(@NotNull UUID recipientId,@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Pick(@NotNull @Min(1) @Max(1000) Integer quantity,@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @GetMapping
    public SalesOrderPreparationService.Progress progress(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->picking.progress(a,tenantId,orderId,warehouseId));
    }

    @PutMapping("/assignee")
    public SalesOrderPreparationService.Receipt assign(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@Valid @RequestBody Assign body) {
        String token=NativeSessionCookie.require(request);
        UUID previous=picking.assignmentParticipantHint(tenantId,orderId);
        var participants=new HashSet<UUID>();
        participants.add(body.recipientId());
        if(previous!=null)participants.add(previous);
        return sessions.withActorAndAccounts(token,participants,a->picking.assignPicker(a,tenantId,orderId,warehouseId,
                body.recipientId(),body.expectedVersion(),body.requestKey(),previous));
    }

    @PostMapping("/start")
    public SalesOrderPreparationService.Receipt start(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->picking.startPreparing(a,tenantId,orderId,warehouseId,body.expectedVersion(),body.requestKey()));
    }

    @PostMapping("/lines/{lineId}/confirm")
    public SalesOrderPreparationService.Receipt confirm(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@PathVariable UUID lineId,@Valid @RequestBody Pick body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->picking.confirmPicked(a,tenantId,orderId,warehouseId,lineId,body.quantity(),body.expectedVersion(),body.requestKey()));
    }

    @PostMapping("/ready")
    public SalesOrderPreparationService.Receipt ready(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID orderId,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->picking.markReadyForPickup(a,tenantId,orderId,warehouseId,body.expectedVersion(),body.requestKey()));
    }

}
