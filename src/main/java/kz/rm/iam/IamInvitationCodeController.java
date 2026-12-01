package kz.rm.iam;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IamInvitationCodeController {
    private final NativeSessionService sessions;
    private final TenantInvitationCodeService codes;
    public IamInvitationCodeController(NativeSessionService sessions,TenantInvitationCodeService codes){
        this.sessions=sessions;this.codes=codes;
    }
    public record Issue(@NotNull UUID tenantId){}
    public record Redeem(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{43}") String token){
        @Override public String toString(){return "Redeem[REDACTED]";}
    }
    @PostMapping("/iam/me/invitation-code")
    public ResponseEntity<TenantInvitationCodeService.ShareCode> issue(HttpServletRequest request,@Valid @RequestBody Issue body){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
            sessions.withActor(NativeSessionCookie.require(request),a->codes.issue(a,body.tenantId())));
    }
    @DeleteMapping("/iam/me/invitation-code")
    public ResponseEntity<Void> revoke(HttpServletRequest request){
        sessions.withActor(NativeSessionCookie.require(request),a->{codes.revoke(a);return null;});
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/tenants/{tenantId}/iam/invitations/redeem-code")
    public ResponseEntity<TenantMemberEnrollmentService.Member> redeem(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Redeem body){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(sessions.withActorAndAccounts(
            NativeSessionCookie.require(request),codes.participants(tenantId,body.token()),
            a->codes.redeem(a,tenantId,body.token())));
    }
}
