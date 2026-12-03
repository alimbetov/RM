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
@RequestMapping("/api/v1/buyer")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class BuyerReturnController {
    private final NativeSessionService sessions;
    private final SalesReturnRequestService requests;
    private final SalesReturnReceptionProofService proofs;
    private final SalesReturnQueryService queries;
    public BuyerReturnController(NativeSessionService sessions,SalesReturnRequestService requests,SalesReturnReceptionProofService proofs,SalesReturnQueryService queries) {
        this.sessions=sessions;
        this.requests=requests;
        this.proofs=proofs;
        this.queries=queries;
    }
    public record Create(@NotNull UUID orderLineId,@NotNull @Positive Integer quantity,@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_.:-]{0,39}") String reasonCode,@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_.:-]{0,39}") String policyVersion,@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}") String requestKey) {}
    public record Issue(@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}

    @PostMapping("/orders/by-qr/{publicRef}/returns")
    public SalesReturnRequestService.Created create(HttpServletRequest request,@PathVariable @Pattern(regexp="[A-Za-z0-9_-]{32}") String publicRef,@Valid @RequestBody Create body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->requests.request(a,publicRef,body.orderLineId(),body.quantity(),body.reasonCode(),body.policyVersion(),body.requestKey()));
    }

    @GetMapping("/returns")
    public List<SalesReturnQueryService.Summary> list(HttpServletRequest request,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.buyerList(a,page,size));
    }

    @GetMapping("/tenants/{tenantId}/returns/{returnId}")
    public SalesReturnQueryService.Detail detail(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID returnId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.buyerDetail(a,tenantId,returnId));
    }

    @PostMapping("/tenants/{tenantId}/returns/{returnId}/reception-proof")
    public ResponseEntity<SalesReturnReceptionProofService.Issued> issue(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID returnId,@Valid @RequestBody Issue body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(proofs.issue(a,tenantId,returnId,body.requestKey())));
    }

}
