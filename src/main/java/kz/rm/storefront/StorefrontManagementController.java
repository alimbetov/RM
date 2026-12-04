package kz.rm.storefront;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.http.BusinessHttpPage;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** Qualification-only REST adapter. Authorization and invariants remain in existing services. */
@kz.rm.http.BusinessApiAudit(status=kz.rm.http.BusinessApiAudit.Status.NEEDS_REWORK,
    findings={"FE-STO-001","FE-STO-003","FE-STO-005"},journeys={"SELLER_STOREFRONT_REOPEN"})
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/storefront")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class StorefrontManagementController {
    private final NativeSessionService sessions;
    private final StorefrontManagementService storefronts;
    public StorefrontManagementController(NativeSessionService sessions,StorefrontManagementService storefronts) {
        this.sessions=sessions;
        this.storefronts=storefronts;
    }

    public record Create(@NotBlank @Pattern(regexp="[a-z0-9][a-z0-9-]{2,99}") String slug) {}
    public record Version(@NotNull @PositiveOrZero Long expectedVersion) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StorefrontManagementService.Storefront create(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Create body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->storefronts.createDraft(a,tenantId,body.slug()));
    }

    @GetMapping
    public List<StorefrontManagementService.Storefront> discover(HttpServletRequest request,@PathVariable UUID tenantId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->storefronts.discover(a,tenantId));
    }

    @GetMapping("/{storefrontId}")
    public StorefrontManagementService.Storefront get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID storefrontId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->storefronts.get(a,tenantId,storefrontId));
    }

    @PostMapping("/{storefrontId}/publish")
    public StorefrontManagementService.Storefront publish(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID storefrontId,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->storefronts.publish(a,tenantId,storefrontId,body.expectedVersion()));
    }

    @PostMapping("/{storefrontId}/pause")
    public StorefrontManagementService.Storefront pause(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID storefrontId,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->storefronts.pause(a,tenantId,storefrontId,body.expectedVersion()));
    }

}
