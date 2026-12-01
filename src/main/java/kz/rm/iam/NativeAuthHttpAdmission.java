package kz.rm.iam;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;
import java.util.UUID;

/** Narrow HTTP application boundary. All attempt budgets are consumed before
 * KDF or email writes, outside their transaction. No arbitrary callbacks here.
 * Endpoint admission, bean validation and real mail delivery remain separate gates.
 */
@Service
public class NativeAuthHttpAdmission {
    private final NativeAuthRateLimiter limits;
    private final EmailIdentityService emails;
    private final NativeSessionService sessions;
    public NativeAuthHttpAdmission(NativeAuthRateLimiter limits,EmailIdentityService emails,
            NativeSessionService sessions) {
        this.limits=limits;this.emails=emails;this.sessions=sessions;
    }
    private String mailbox(String raw) {
        try {return emails.normalize(raw);}
        catch(IllegalArgumentException ex){return "invalid-mailbox";}
    }
    private void attempt(HttpServletRequest request,NativeAuthRateLimiter.Operation operation,String subject) {
        if(!limits.acquire(operation,request.getRemoteAddr(),subject))
            throw new NativeRateLimitException();
    }
    public NativeSessionService.LoginSession login(HttpServletRequest request,String email,String password) {
        attempt(request,NativeAuthRateLimiter.Operation.LOGIN,mailbox(email));
        return sessions.login(email,password);
    }
    public void register(HttpServletRequest request,String email) {
        attempt(request,NativeAuthRateLimiter.Operation.REGISTER,mailbox(email));
        emails.registerNativeEmail(email);
    }
    public void confirmRegistration(HttpServletRequest request,UUID id,String proof,String password) {
        attempt(request,NativeAuthRateLimiter.Operation.REGISTRATION_CONFIRM,String.valueOf(id));
        emails.confirmNativeRegistration(id,proof,password);
    }
    public void requestReset(HttpServletRequest request,String email) {
        attempt(request,NativeAuthRateLimiter.Operation.RESET_REQUEST,mailbox(email));
        emails.requestNativePasswordReset(email);
    }
    public void confirmReset(HttpServletRequest request,UUID id,String proof,String password) {
        attempt(request,NativeAuthRateLimiter.Operation.RESET_CONFIRM,String.valueOf(id));
        emails.confirmNativePasswordReset(id,proof,password);
    }
    public void changePassword(HttpServletRequest request,String email,String oldPassword,String newPassword) {
        String token=NativeSessionCookie.require(request);
        attempt(request,NativeAuthRateLimiter.Operation.PASSWORD_CHANGE,sessions.rateSubject(token));
        sessions.changePassword(token,email,oldPassword,newPassword);
    }
    public EmailIdentityService.EmailChangeStatus requestEmailChange(HttpServletRequest request,String email) {
        String token=NativeSessionCookie.require(request);
        attempt(request,NativeAuthRateLimiter.Operation.EMAIL_CHANGE_REQUEST,sessions.rateSubject(token));
        return sessions.requestEmailChange(token,email);
    }
    public EmailIdentityService.EmailChangeStatus confirmEmailChange(HttpServletRequest request,UUID id,String proof) {
        String token=NativeSessionCookie.require(request);
        attempt(request,NativeAuthRateLimiter.Operation.EMAIL_CHANGE_CONFIRM,sessions.rateSubject(token));
        return sessions.confirmEmailChange(token,id,proof);
    }
}
