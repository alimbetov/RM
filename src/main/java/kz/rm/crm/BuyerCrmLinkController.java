package kz.rm.crm;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.time.*;
import java.util.*;

@kz.rm.http.BusinessApiAudit(status=kz.rm.http.BusinessApiAudit.Status.NEEDS_REWORK,
    findings={"FE-CRM-002"},journeys={"CRM_BUYER_CONSENT_LIFECYCLE"})
@RestController
@RequestMapping("/api/v1/buyer")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class BuyerCrmLinkController {
    private final NativeSessionService sessions;
    private final CrmBuyerLinkService links;
    public BuyerCrmLinkController(NativeSessionService sessions,CrmBuyerLinkService links) {
        this.sessions=sessions;
        this.links=links;
    }
    public record Version(@NotNull @PositiveOrZero Long expectedVersion) {}

    @GetMapping("/crm-links")
    public List<CrmBuyerLinkService.OwnLink> list(HttpServletRequest request,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit,@RequestParam(defaultValue="0") @Min(0) @Max(100000) int offset) {
        return sessions.withActor(NativeSessionCookie.require(request),a->links.listOwn(a,limit,offset));
    }

    @PostMapping("/tenants/{tenantId}/crm-links/{linkId}/confirm")
    public CrmBuyerLinkService.Link confirm(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID linkId,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->links.confirm(a,tenantId,linkId,body.expectedVersion()));
    }

    @PostMapping("/tenants/{tenantId}/crm-links/{linkId}/dispute")
    public CrmBuyerLinkService.Link dispute(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID linkId,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->links.disputeByBuyer(a,tenantId,linkId,body.expectedVersion()));
    }

    @PostMapping("/tenants/{tenantId}/crm-links/{linkId}/revoke")
    public CrmBuyerLinkService.Link revoke(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID linkId,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->links.revokeByBuyer(a,tenantId,linkId,body.expectedVersion()));
    }

}
