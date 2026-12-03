package kz.rm.inventory;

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

/** Qualification-only adapter; existing services enforce domain authorization. */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/inventory/settings")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class InventorySettingsController {
    private final NativeSessionService sessions;
    private final AuthenticatedInventorySettings settings;
    public InventorySettingsController(NativeSessionService sessions,AuthenticatedInventorySettings settings) {
        this.sessions=sessions;
        this.settings=settings;
    }

    public record CostPolicy(@NotNull AuthenticatedInventorySettings.ValuationMethod method,@NotBlank @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String currency,@NotNull @PositiveOrZero Long expectedVersion) {}

    @GetMapping
    public AuthenticatedInventorySettings.OperationalSettings get(HttpServletRequest request,@PathVariable UUID tenantId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->settings.get(a,tenantId));
    }

    @PostMapping("/initialize")
    public AuthenticatedInventorySettings.OperationalSettings initialize(HttpServletRequest request,@PathVariable UUID tenantId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->settings.initialize(a,tenantId));
    }

    @PutMapping("/cost-policy")
    public AuthenticatedInventorySettings.OperationalSettings costPolicy(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody CostPolicy body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->settings.approveCostPolicy(a,tenantId,body.method(),body.currency(),body.expectedVersion()));
    }

}
