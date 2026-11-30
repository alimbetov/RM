package kz.rm.iam;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import java.util.Set;
import java.util.List;

/** Qualification-only HTTP adapter. All authority remains in existing services. */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/iam/ownership-transfers")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IamOwnershipController {
    private final NativeSessionService sessions;
    private final TenantOwnershipTransferService ownership;
    public IamOwnershipController(NativeSessionService sessions, TenantOwnershipTransferService ownership) {
        this.sessions=sessions;
        this.ownership=ownership;
    }

    public record TransferRequest(@NotNull UUID successorUserId) {}
    @PostMapping
    public TenantOwnershipTransferService.Transfer request(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody TransferRequest body){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(body.successorUserId()),a->ownership.requestTransfer(a,tenantId,body.successorUserId()));
    }
    @PostMapping("/{requestId}/accept")
    public TenantOwnershipTransferService.Transfer accept(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID requestId){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),ownership.participatingAccounts(tenantId,requestId),
            a->ownership.acceptTransfer(a,tenantId,requestId));
    }
    @DeleteMapping("/{requestId}")
    public ResponseEntity<Void> cancel(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID requestId){
        sessions.withActorAndAccounts(NativeSessionCookie.require(request),ownership.participatingAccounts(tenantId,requestId),
            a->{ownership.cancelTransfer(a,tenantId,requestId);return null;});return ResponseEntity.noContent().build();
    }
}
