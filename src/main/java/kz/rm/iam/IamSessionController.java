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
@RequestMapping("/api/v1/iam/me/sessions")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class IamSessionController {
    private final NativeSessionService sessions;
    public IamSessionController(NativeSessionService sessions) {
        this.sessions=sessions;
    }

    @GetMapping
    public List<NativeSessionService.SessionView> list(HttpServletRequest request){
        return sessions.mySessions(NativeSessionCookie.require(request));
    }
    @DeleteMapping("/{sessionId}")
    public ResponseEntity<Void> revoke(HttpServletRequest request,@PathVariable UUID sessionId){
        sessions.revokeOwnSession(NativeSessionCookie.require(request),sessionId);return ResponseEntity.noContent().build();
    }
    @DeleteMapping
    public ResponseEntity<Void> all(HttpServletRequest request){
        sessions.logoutAll(NativeSessionCookie.require(request));
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE,NativeSessionCookie.clear().toString()).build();
    }
}
