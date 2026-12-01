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
@RequestMapping("/api/v1/iam/auth")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IamAuthController {
    private final NativeSessionService sessions;
    private final NativeAuthHttpAdmission auth;
    private final org.springframework.security.web.csrf.CookieCsrfTokenRepository csrfRepository;
    public IamAuthController(NativeSessionService sessions, NativeAuthHttpAdmission auth,
            org.springframework.security.web.csrf.CookieCsrfTokenRepository csrfRepository) {
        this.sessions=sessions;
        this.auth=auth;
        this.csrfRepository=csrfRepository;
    }

    public record EmailRequest(@NotBlank @Email @Size(max=320) String email) {
        @Override public String toString(){return "EmailRequest[REDACTED]";}
    }
    public record LoginRequest(@NotBlank @Email @Size(max=320) String email,
        @NotNull @Size(min=1,max=256) String password) {
        @Override public String toString(){return "LoginRequest[REDACTED]";}
    }
    public record ProofRequest(@NotNull UUID challengeId,@NotBlank @Size(min=32,max=256) String proof,
        @NotNull @Size(min=15,max=256) String password) {
        @Override public String toString(){return "ProofRequest[REDACTED]";}
    }
    @GetMapping("/csrf")
    public CsrfResponse csrf(org.springframework.security.web.csrf.CsrfToken csrf){
        return new CsrfResponse(csrf.getHeaderName(),csrf.getToken());
    }
    public record CsrfResponse(String headerName,String token) {
        @Override public String toString(){return "CsrfResponse[REDACTED]";}
    }
    @PostMapping("/registrations")
    public ResponseEntity<Void> register(HttpServletRequest request,@Valid @RequestBody EmailRequest body){
        auth.register(request,body.email());return ResponseEntity.accepted().build();
    }
    @PostMapping("/registrations/verify")
    public ResponseEntity<Void> verify(HttpServletRequest request,@Valid @RequestBody ProofRequest body){
        auth.confirmRegistration(request,body.challengeId(),body.proof(),body.password());
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/login")
    public ResponseEntity<Void> login(HttpServletRequest request,jakarta.servlet.http.HttpServletResponse response,
            @Valid @RequestBody LoginRequest body){
        var login=auth.login(request,body.email(),body.password());
        csrfRepository.saveToken(null,request,response);
        response.addHeader(HttpHeaders.SET_COOKIE,NativeSessionCookie.issue(login).toString());
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request,jakarta.servlet.http.HttpServletResponse response){
        sessions.logout(NativeSessionCookie.optional(request));
        csrfRepository.saveToken(null,request,response);
        response.addHeader(HttpHeaders.SET_COOKIE,NativeSessionCookie.clear().toString());
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/password-reset-requests")
    public ResponseEntity<Void> reset(HttpServletRequest request,@Valid @RequestBody EmailRequest body){
        auth.requestReset(request,body.email());return ResponseEntity.accepted().build();
    }
    @PostMapping("/password-reset-confirmations")
    public ResponseEntity<Void> confirmReset(HttpServletRequest request,@Valid @RequestBody ProofRequest body){
        auth.confirmReset(request,body.challengeId(),body.proof(),body.password());return ResponseEntity.noContent().build();
    }
}
