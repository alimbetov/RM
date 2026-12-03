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
@RequestMapping("/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class PickupHandoverController {
    private final NativeSessionService sessions;
    private final SalesPickupHandoverService pickup;
    public PickupHandoverController(NativeSessionService sessions,SalesPickupHandoverService pickup) {
        this.sessions=sessions;
        this.pickup=pickup;
    }
    public record Proof(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{43}") String rawProof) {
        @Override public String toString(){return "Proof[rawProof=REDACTED]";}
    }
    public record Complete(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{43}") String rawProof,@NotNull @AssertTrue Boolean explicitConfirm,@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {
        @Override public String toString(){return "Complete[rawProof=REDACTED]";}
    }

    @PostMapping("/preview")
    public ResponseEntity<SalesPickupHandoverService.Preview> preview(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@Valid @RequestBody Proof body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(pickup.preview(a,tenantId,warehouseId,body.rawProof())));
    }

    @PostMapping("/complete")
    public SalesPickupHandoverService.Handover complete(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@Valid @RequestBody Complete body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->pickup.complete(a,tenantId,warehouseId,body.rawProof(),body.explicitConfirm(),body.expectedVersion(),body.requestKey()));
    }

}
