package kz.rm.iam;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseCookie;
import java.time.Duration;

/** Host-only Secure cookie. Never accept session token from query/body/bearer. */
public final class NativeSessionCookie {
    public static final String NAME="__Host-rm-session";
    private NativeSessionCookie(){}
    public static ResponseCookie issue(NativeSessionService.LoginSession session) {
        return base(session.token()).maxAge(Duration.ofHours(12)).build();
    }
    public static ResponseCookie clear() {
        return base("").maxAge(Duration.ZERO).build();
    }
    private static ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(NAME,value).httpOnly(true).secure(true)
                .sameSite("Strict").path("/");
    }
    public static String require(HttpServletRequest request) {
        String token=optional(request);
        if(token==null)throw invalid();
        return token;
    }
    /** Missing cookie is allowed only for idempotent logout. Malformed/duplicate cookies fail. */
    static String optional(HttpServletRequest request) {
        String token=null;
        if(request.getCookies()!=null)for(Cookie c:request.getCookies()) {
            if(!NAME.equals(c.getName()))continue;
            if(token!=null || c.getValue()==null || !c.getValue().matches("[A-Za-z0-9_-]{43}"))
                throw invalid();
            token=c.getValue();
        }
        return token;
    }
    private static IamAccessException invalid(){
        return new IamAccessException(IamAccessException.Code.INVALID_SESSION,"Invalid session");
    }
}
