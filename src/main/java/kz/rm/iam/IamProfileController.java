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
@RequestMapping("/api/v1/iam/me")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IamProfileController {
    private final NativeSessionService sessions;
    private final NativeAuthHttpAdmission auth;
    private final EmailIdentityService emails;
    private final GlobalUserProfileService profiles;
    public IamProfileController(NativeSessionService sessions, NativeAuthHttpAdmission auth, EmailIdentityService emails, GlobalUserProfileService profiles) {
        this.sessions=sessions;
        this.auth=auth;
        this.emails=emails;
        this.profiles=profiles;
    }

    public record ProfileRequest(@NotBlank @Size(max=200) String displayName,
        @Size(max=16) String phoneE164,@NotNull @PositiveOrZero Long expectedVersion) {
        @Override public String toString(){return "ProfileRequest[REDACTED]";}
    }
    public record PasswordRequest(@NotBlank @Email @Size(max=320) String email,
        @NotNull @Size(min=1,max=256) String oldPassword,@NotNull @Size(min=15,max=256) String newPassword) {
        @Override public String toString(){return "PasswordRequest[REDACTED]";}
    }
    public record EmailProof(@NotNull UUID challengeId,@NotBlank @Size(min=32,max=256) String proof) {
        @Override public String toString(){return "EmailProof[REDACTED]";}
    }
    @GetMapping("/profile")
    public GlobalUserProfileService.Profile profile(HttpServletRequest request){
        return sessions.withActor(NativeSessionCookie.require(request),profiles::myProfile);
    }
    @PutMapping("/profile")
    public GlobalUserProfileService.Profile save(HttpServletRequest request,@Valid @RequestBody ProfileRequest body){
        return sessions.withActor(NativeSessionCookie.require(request),a->profiles.saveOwnProfile(a,body.displayName(),body.phoneE164(),body.expectedVersion()));
    }
    @GetMapping("/email-verification")
    public EmailIdentityService.EmailVerificationStatus verification(HttpServletRequest request){
        return sessions.withActor(NativeSessionCookie.require(request),emails::myVerificationStatus);
    }
    @PostMapping("/password/change")
    public ResponseEntity<Void> password(HttpServletRequest request,@Valid @RequestBody PasswordRequest body){
        auth.changePassword(request,body.email(),body.oldPassword(),body.newPassword());return clear();
    }
    @PostMapping("/email-change-requests")
    public EmailIdentityService.EmailChangeStatus changeEmail(HttpServletRequest request,@Valid @RequestBody IamAuthController.EmailRequest body){
        return auth.requestEmailChange(request,body.email());
    }
    @PostMapping("/email-change-confirmations")
    public ResponseEntity<Void> confirmEmail(HttpServletRequest request,@Valid @RequestBody EmailProof body){
        auth.confirmEmailChange(request,body.challengeId(),body.proof());return clear();
    }
    @DeleteMapping("/email-change-requests")
    public ResponseEntity<Void> cancel(HttpServletRequest request){
        sessions.cancelEmailChange(NativeSessionCookie.require(request));return ResponseEntity.noContent().build();
    }
    private ResponseEntity<Void> clear(){
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE,NativeSessionCookie.clear().toString()).build();
    }
}
