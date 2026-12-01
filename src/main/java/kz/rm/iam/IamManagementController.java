package kz.rm.iam;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.*;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/iam")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IamManagementController {
    private final NativeSessionService sessions;
    private final IamManagementQueryService queries;
    public IamManagementController(NativeSessionService sessions,IamManagementQueryService queries){
        this.sessions=sessions;this.queries=queries;
    }
    @GetMapping("/members/search")
    public IamManagementQueryService.Page<IamManagementQueryService.Member> members(HttpServletRequest request,
            @PathVariable UUID tenantId,@RequestParam(required=false) UUID userId,
            @RequestParam(required=false) IamManagementQueryService.MemberStatus status,
            @RequestParam(required=false) OrganizationMembershipEntity.Role role,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.members(a,tenantId,userId,status,role,page,size));
    }
    @GetMapping("/members/{userId}")
    public IamManagementQueryService.MemberDetail member(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID userId){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.member(a,tenantId,userId));
    }
    @GetMapping("/members/{userId}/effective-access")
    public IamManagementQueryService.MemberAccess effective(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID userId){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.memberAccess(a,tenantId,userId));
    }
    @GetMapping("/roles/page")
    public IamManagementQueryService.Page<TenantRoleService.TenantRole> roles(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(required=false) Boolean active,@RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.roles(a,tenantId,active,page,size));
    }
    @GetMapping("/roles/assignments/page")
    public IamManagementQueryService.Page<TenantRoleService.RoleAssignment> assignments(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(required=false) UUID userId,@RequestParam(required=false) UUID roleId,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.assignments(a,tenantId,userId,roleId,page,size));
    }
    @GetMapping("/management-audit")
    public IamManagementQueryService.Page<IamManagementQueryService.ManagementEvent> managementAudit(HttpServletRequest request,
            @PathVariable UUID tenantId,@RequestParam(required=false) IamManagementQueryService.AuditSource source,
            @RequestParam(required=false) @Pattern(regexp="[A-Z][A-Z0-9_]{0,79}") String actionCode,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.managementAudit(a,tenantId,source,actionCode,page,size));
    }
    @GetMapping("/members/{userId}/warehouse-scopes")
    public IamManagementQueryService.Page<IamManagementQueryService.WarehouseScope> memberScopes(HttpServletRequest request,
            @PathVariable UUID tenantId,@PathVariable UUID userId,
            @RequestParam(required=false) IamManagementQueryService.ScopeState state,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.scopes(a,tenantId,null,userId,state,page,size));
    }
    @GetMapping("/warehouses/{warehouseId}/staff")
    public IamManagementQueryService.Page<IamManagementQueryService.WarehouseScope> warehouseScopes(HttpServletRequest request,
            @PathVariable UUID tenantId,@PathVariable UUID warehouseId,
            @RequestParam(required=false) IamManagementQueryService.ScopeState state,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.scopes(a,tenantId,warehouseId,null,state,page,size));
    }
    @GetMapping("/ownership-transfers/current")
    public List<IamManagementQueryService.Ownership> current(HttpServletRequest request,@PathVariable UUID tenantId){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.ownership(a,tenantId,null));
    }
    @GetMapping("/ownership-transfers/{requestId}")
    public IamManagementQueryService.Ownership ownership(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID requestId){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.ownership(a,tenantId,requestId).stream()
                .findFirst().orElseThrow(()->new IamManagementNotFoundException("IAM_OWNERSHIP_REQUEST_NOT_FOUND")));
    }
    @GetMapping("/audit-events")
    public IamManagementQueryService.Page<IamManagementQueryService.AuditEvent> audit(HttpServletRequest request,
            @PathVariable UUID tenantId,@RequestParam(required=false) UUID targetUserId,
            @RequestParam(required=false) @Pattern(regexp="[A-Z][A-Z0-9_]{0,39}") String actionCode,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.audit(a,tenantId,targetUserId,actionCode,page,size));
    }
}
