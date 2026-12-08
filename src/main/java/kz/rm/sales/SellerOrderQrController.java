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
@RequestMapping(ApiRoutes.SALES)
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class SellerOrderQrController {
    private final NativeSessionService sessions;
    private final SalesOrderQrReferenceService qr;
    public SellerOrderQrController(NativeSessionService sessions,SalesOrderQrReferenceService qr) {
        this.sessions=sessions;
        this.qr=qr;
    }

    @GetMapping("/orders/{orderId}/qr")
    public ResponseEntity<SalesOrderQrReferenceService.Reference> reprint(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID orderId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(qr.sellerReprint(a,tenantId,orderId)));
    }

    @GetMapping(ApiRoutes.ORDER_BY_QR)
    public ResponseEntity<SalesOrderQrReferenceService.OrderView> detail(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef) {
        return sessions.withActor(NativeSessionCookie.require(request),a->ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(qr.readSeller(a,tenantId,publicRef)));
    }

}
