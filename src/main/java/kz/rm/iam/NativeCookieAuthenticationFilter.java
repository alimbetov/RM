package kz.rm.iam;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.List;

/** Cookie preflight only. The principal is a marker, not a user ID or a permission.
 * Controllers must extract the cookie and execute through NativeSessionService.
 * The filter is constructed inside the native security chain, not a global servlet bean.
 */
final class NativeCookieAuthenticationFilter extends OncePerRequestFilter {
    private final NativeSessionService sessions;
    private final NativeOriginPolicy origin;
    NativeCookieAuthenticationFilter(NativeSessionService sessions,NativeOriginPolicy origin) {
        this.sessions=sessions;this.origin=origin;
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,
            FilterChain chain) throws IOException,ServletException {
        response.setHeader("Cache-Control","no-store");
        if(!origin.permits(request)) {
            RmSecurityProblems.write(response,403,"ACCESS_DENIED");return;
        }
        // Never accept a bearer token on a native namespace, even with a cookie.
        if(request.getHeader("Authorization")!=null) {
            RmSecurityProblems.write(response,401,"INVALID_SESSION");return;
        }
        // Cookie CSRF uses a header-only contract for unsafe native API requests.
        if(!"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod())
                && (request.getHeader("X-RM-CSRF")==null || request.getHeader("X-RM-CSRF").isBlank())) {
            RmSecurityProblems.write(response,403,"ACCESS_DENIED");return;
        }
        String path=request.getServletPath();
        if(path.isEmpty())path=request.getRequestURI().substring(request.getContextPath().length());
        if(("GET".equals(request.getMethod()) && "/api/v1/iam/auth/csrf".equals(path))
                || ("POST".equals(request.getMethod()) && java.util.Set.of(
                    "/api/v1/iam/auth/registrations","/api/v1/iam/auth/registrations/verify",
                    "/api/v1/iam/auth/login","/api/v1/iam/auth/password-reset-requests",
                    "/api/v1/iam/auth/password-reset-confirmations",
                    "/api/v1/iam/auth/logout").contains(path))) {
            chain.doFilter(request,response);return;
        }
        boolean cookiePresent=false;
        if(request.getCookies()!=null)for(var c:request.getCookies())
            if(NativeSessionCookie.NAME.equals(c.getName()))cookiePresent=true;
        if(cookiePresent) {
            try {
                sessions.verifySessionCookie(NativeSessionCookie.require(request));
            } catch(IamAccessException denied) {
                RmSecurityProblems.write(response,401,"INVALID_SESSION");return;
            } catch(RuntimeException unavailable) {
                RmSecurityProblems.write(response,503,"AUTHENTICATION_UNAVAILABLE");return;
            }
            var context=SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    "NATIVE_SESSION_PREFLIGHT",null,List.of()));
            SecurityContextHolder.setContext(context);
        }
        chain.doFilter(request,response);
    }
}
