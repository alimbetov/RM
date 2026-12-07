package kz.rm.sales;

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
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/sales/orders")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class SellerPackagingController {
    private final NativeSessionService sessions;
    private final OrderPackagingService packaging;
    public SellerPackagingController(NativeSessionService sessions,OrderPackagingService packaging) {
        this.sessions=sessions;
        this.packaging=packaging;
    }

    public record Offer(@NotBlank @Pattern(regexp="[A-Z][A-Z0-9_]{1,39}") String serviceCode,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @GetMapping("/{orderId}/packaging")
    public List<OrderPackagingService.ServiceLineView> list(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable UUID orderId,@RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->packaging.sellerList(a,tenantId,orderId,page,size));
    }

    @PostMapping("/{orderId}/packaging")
    public OrderPackagingService.Result offer(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID orderId,@Valid @RequestBody Offer body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->packaging.offer(a,tenantId,orderId,body.serviceCode(),body.requestKey()));
    }

}
