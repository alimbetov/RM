package kz.rm.iam;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/iam")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IamEmployeeController {
    private final NativeSessionService sessions;
    private final TenantEmployeeDirectory employees;
    private final TenantReadinessService readiness;
    public IamEmployeeController(NativeSessionService sessions,TenantEmployeeDirectory employees,TenantReadinessService readiness){
        this.sessions=sessions;this.employees=employees;this.readiness=readiness;
    }
    public record Personnel(@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_-]{0,39}") String employeeNumber,
        @NotBlank @Size(max=100) String lastName,@NotBlank @Size(max=100) String firstName,
        @Size(max=100) String middleName,@NotNull @PositiveOrZero Long expectedVersion){
        @Override public String toString(){return "Personnel[REDACTED]";}
    }
    public record Search(@Pattern(regexp="[A-Za-z0-9][A-Za-z0-9_-]{0,39}") String employeeNumber,
        @Size(max=302) String fullName,IamManagementQueryService.MemberStatus status,OrganizationMembershipEntity.Role role,
        @NotNull @PositiveOrZero Integer page,@NotNull @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) Integer size){
        @Override public String toString(){return "Search[REDACTED]";}
    }
    @GetMapping("/members/{userId}/personnel")
    public ResponseEntity<TenantEmployeeDirectory.Employee> get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID userId){
        return privateResult(sessions.withActor(NativeSessionCookie.require(request),a->employees.get(a,tenantId,userId)));
    }
    @PutMapping("/members/{userId}/personnel")
    public ResponseEntity<TenantEmployeeDirectory.Employee> save(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID userId,@Valid @RequestBody Personnel body){
        return privateResult(sessions.withActor(NativeSessionCookie.require(request),a->employees.save(a,tenantId,userId,
                body.employeeNumber(),body.lastName(),body.firstName(),body.middleName(),body.expectedVersion())));
    }
    @PostMapping("/members/search")
    public ResponseEntity<IamManagementQueryService.Page<TenantEmployeeDirectory.Employee>> search(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Search body){
        return privateResult(sessions.withActor(NativeSessionCookie.require(request),a->employees.search(a,tenantId,
                body.employeeNumber(),body.fullName(),body.status(),body.role(),body.page(),body.size())));
    }
    @PostMapping("/readiness/prepare")
    public TenantReadinessService.Readiness prepare(HttpServletRequest request,@PathVariable UUID tenantId){
        return sessions.withActor(NativeSessionCookie.require(request),a->readiness.prepare(a,tenantId));
    }
    private static <T> ResponseEntity<T> privateResult(T body){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
