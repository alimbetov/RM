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
@RequestMapping("/api/v1/buyer/orders")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class BuyerPackagingController {
    private final NativeSessionService sessions;
    private final OrderPackagingService packaging;
    public BuyerPackagingController(NativeSessionService sessions,OrderPackagingService packaging) {
        this.sessions=sessions;
        this.packaging=packaging;
    }

    public record Decide(@NotNull @PositiveOrZero Long expectedRevision,@NotNull OrderPackagingService.Choice choice,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @GetMapping("/{publicRef}/packaging")
    public List<OrderPackagingService.ServiceLineView> list(HttpServletRequest request,
            @PathVariable @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->packaging.buyerList(a,publicRef,page,size));
    }

    @PostMapping("/{publicRef}/packaging/{serviceLineId}/decision")
    public OrderPackagingService.Result decide(HttpServletRequest request,@PathVariable @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef,@PathVariable UUID serviceLineId,@Valid @RequestBody Decide body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->packaging.decide(a,publicRef,serviceLineId,body.expectedRevision(),body.choice(),body.requestKey()));
    }

}
