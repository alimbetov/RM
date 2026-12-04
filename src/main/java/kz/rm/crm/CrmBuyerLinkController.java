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
@RequestMapping("/api/v1/tenants/{tenantId}/crm")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class CrmBuyerLinkController {
    private final NativeSessionService sessions;
    private final CrmBuyerLinkService links;
    private final NativeBuyerOrderHistory orderHistory;
    public CrmBuyerLinkController(NativeSessionService sessions,CrmBuyerLinkService links, NativeBuyerOrderHistory orderHistory) {
        this.sessions=sessions;
        this.links=links;
        this.orderHistory=orderHistory;
    }
    public record Version(@NotNull @PositiveOrZero Long expectedVersion) {}
    public record Propose(@NotNull UUID buyerUserId,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Adjudicate(@NotNull @PositiveOrZero Long expectedVersion,@NotNull CrmBuyerLinkService.DisputeReason reason) {}

    @GetMapping("/customers/{customerId}/buyer-link")
    public ResponseEntity<CrmBuyerLinkService.Link> get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID customerId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->ResponseEntity.ofNullable(links.linkForCustomer(a,tenantId,customerId)));
    }

    @PostMapping("/customers/{customerId}/buyer-link")
    public CrmBuyerLinkService.Link propose(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID customerId,@Valid @RequestBody Propose body) {
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(body.buyerUserId()),a->links.propose(a,tenantId,customerId,body.buyerUserId(),body.requestKey()));
    }

    @GetMapping("/customers/{customerId}/buyer-link/history")
    public List<CrmBuyerLinkService.LinkEvent> history(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID customerId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->links.linkHistory(a,tenantId,customerId));
    }

    @GetMapping("/customers/{customerId}/buyer-orders")
    public List<CrmBuyerLinkService.BuyerOrder> orders(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID customerId,@RequestParam UUID expectedBuyerUserId,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit) {
        return orderHistory.read(NativeSessionCookie.require(request),tenantId,customerId,expectedBuyerUserId,limit);
    }

    @PostMapping("/buyer-links/{linkId}/release")
    public CrmBuyerLinkService.Link release(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID linkId,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->links.releaseBySeller(a,tenantId,linkId,body.expectedVersion()));
    }

    @PostMapping("/buyer-links/{linkId}/adjudicate")
    public CrmBuyerLinkService.Link adjudicate(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID linkId,@Valid @RequestBody Adjudicate body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->links.adjudicateDispute(a,tenantId,linkId,body.expectedVersion(),body.reason()));
    }

}
