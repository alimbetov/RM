package kz.rm.iam;

import kz.rm.validation.RmValidationRules;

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
@RequestMapping("/api/v1/tenants/{tenantId}/iam/roles")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IamRoleController {
    private final NativeSessionService sessions;
    private final VerifiedTenantRoleCommands roles;
    public IamRoleController(NativeSessionService sessions, VerifiedTenantRoleCommands roles) {
        this.sessions=sessions;
        this.roles=roles;
    }

    public record RoleRequest(@NotBlank @Pattern(regexp=RmValidationRules.ROLE_CODE) String code,@NotBlank @Size(max=RmValidationRules.ROLE_NAME_MAX) String displayName) {}
    public record ActiveRequest(@NotNull Boolean active) {}
    @GetMapping
    public List<TenantRoleService.TenantRole> list(HttpServletRequest request,@PathVariable UUID tenantId){
        return sessions.withActor(NativeSessionCookie.require(request),a->roles.listRoles(a,tenantId));
    }
    @PostMapping
    public TenantRoleService.TenantRole create(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody RoleRequest body){
        return sessions.withActor(NativeSessionCookie.require(request),a->roles.createRole(a,tenantId,body.code(),body.displayName()));
    }
    @PutMapping("/{roleId}/active")
    public ResponseEntity<Void> active(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID roleId,@Valid @RequestBody ActiveRequest body){
        sessions.withActor(NativeSessionCookie.require(request),a->{roles.activateRole(a,tenantId,roleId,body.active());return null;});return ResponseEntity.noContent().build();
    }
    @GetMapping("/{roleId}/permissions")
    public List<DomainPermission> grants(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID roleId){
        return sessions.withActor(NativeSessionCookie.require(request),a->roles.listGrants(a,tenantId,roleId));
    }
    @PutMapping("/{roleId}/permissions/{permission}")
    public ResponseEntity<Void> grant(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID roleId,@PathVariable DomainPermission permission){
        sessions.withActor(NativeSessionCookie.require(request),a->{roles.grant(a,tenantId,roleId,permission);return null;});return ResponseEntity.noContent().build();
    }
    @DeleteMapping("/{roleId}/permissions/{permission}")
    public ResponseEntity<Void> revoke(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID roleId,@PathVariable DomainPermission permission){
        sessions.withActor(NativeSessionCookie.require(request),a->{roles.revoke(a,tenantId,roleId,permission);return null;});return ResponseEntity.noContent().build();
    }
    @GetMapping("/assignments")
    public List<TenantRoleService.RoleAssignment> assignments(HttpServletRequest request,@PathVariable UUID tenantId){
        return sessions.withActor(NativeSessionCookie.require(request),a->roles.listAssignments(a,tenantId));
    }
    @PutMapping("/{roleId}/members/{userId}")
    public ResponseEntity<Void> assign(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID roleId,@PathVariable UUID userId){
        sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(userId),a->{roles.assign(a,tenantId,userId,roleId);return null;});return ResponseEntity.noContent().build();
    }
    @DeleteMapping("/{roleId}/members/{userId}")
    public ResponseEntity<Void> unassign(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID roleId,@PathVariable UUID userId){
        sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(userId),a->{roles.unassign(a,tenantId,userId,roleId);return null;});return ResponseEntity.noContent().build();
    }
    @PutMapping("/{roleId}/own-working-role")
    public ResponseEntity<Void> own(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID roleId){
        sessions.withActor(NativeSessionCookie.require(request),a->{roles.assignOwnWorkingRole(a,tenantId,roleId);return null;});return ResponseEntity.noContent().build();
    }
    @DeleteMapping("/{roleId}/own-working-role")
    public ResponseEntity<Void> removeOwn(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID roleId){
        sessions.withActor(NativeSessionCookie.require(request),a->{roles.unassignOwnWorkingRole(a,tenantId,roleId);return null;});return ResponseEntity.noContent().build();
    }
}
