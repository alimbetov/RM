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
@RequestMapping("/api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IamWarehouseScopeController {
    private final NativeSessionService sessions;
    private final WarehouseStaffScopeService scope;
    public IamWarehouseScopeController(NativeSessionService sessions, WarehouseStaffScopeService scope) {
        this.sessions=sessions;
        this.scope=scope;
    }

    @PutMapping("/{userId}")
    public ResponseEntity<Void> assign(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID userId){
        sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(userId),a->{scope.assign(a,tenantId,warehouseId,userId);return null;});return ResponseEntity.noContent().build();
    }
    @DeleteMapping("/{userId}")
    public ResponseEntity<Void> revoke(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@PathVariable UUID userId){
        sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(userId),a->{scope.revoke(a,tenantId,warehouseId,userId);return null;});return ResponseEntity.noContent().build();
    }
}
