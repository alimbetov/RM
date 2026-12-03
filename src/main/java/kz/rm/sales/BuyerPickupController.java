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
@RequestMapping("/api/v1/buyer/orders/by-qr/{publicRef}")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class BuyerPickupController {
    private final NativeSessionService sessions;
    private final SalesPickupHandoverService pickup;
    public BuyerPickupController(NativeSessionService sessions,SalesPickupHandoverService pickup) {
        this.sessions=sessions;
        this.pickup=pickup;
    }
    public record Command(@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Issue(@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @PostMapping("/pickup-proof")
    public ResponseEntity<SalesPickupHandoverService.Issued> issue(HttpServletRequest request,@PathVariable @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef,@Valid @RequestBody Issue body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(pickup.issue(a,publicRef,body.requestKey())));
    }

    @PostMapping("/request-change")
    public SalesOrderPreparationService.Receipt change(HttpServletRequest request,@PathVariable @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef,@Valid @RequestBody Command body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->pickup.requestReadyOrderChange(a,publicRef,body.expectedVersion(),body.requestKey()));
    }

}
