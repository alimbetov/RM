package kz.rm.sales;

import kz.rm.url.ApiRoutes;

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
@RequestMapping(ApiRoutes.BUYER)
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class BuyerOrderQrController {
    private final NativeSessionService sessions;
    private final SalesOrderQrReferenceService qr;
    public BuyerOrderQrController(NativeSessionService sessions,SalesOrderQrReferenceService qr) {
        this.sessions=sessions;
        this.qr=qr;
    }
    public record Rotate(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{32}") String expectedPublicRef,@NotNull @PositiveOrZero Long expectedVersion) {}

    @GetMapping("/tenants/{tenantId}/orders/{orderId}/qr")
    public ResponseEntity<SalesOrderQrReferenceService.Reference> own(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID orderId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(qr.ownReference(a,tenantId,orderId)));
    }

    @PostMapping("/tenants/{tenantId}/orders/{orderId}/qr/rotate")
    public ResponseEntity<SalesOrderQrReferenceService.Reference> rotate(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID orderId,@Valid @RequestBody Rotate body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(qr.rotateOwned(a,tenantId,orderId,body.expectedPublicRef(),body.expectedVersion())));
    }

    @GetMapping(ApiRoutes.ORDER_BY_QR)
    public ResponseEntity<SalesOrderQrReferenceService.OrderView> detail(HttpServletRequest request,@PathVariable @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef) {
        return sessions.withActor(NativeSessionCookie.require(request),a->ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(qr.readOwn(a,publicRef)));
    }

}
