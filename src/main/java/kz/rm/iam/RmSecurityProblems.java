package kz.rm.iam;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

/** Security-filter response uses the same public RFC 9457 fields as MVC.
 * All inputs are fixed server constants, never request strings or exception text.
 */
final class RmSecurityProblems {
    private RmSecurityProblems(){}
    static void write(HttpServletResponse response,int status,String code) throws IOException {
        String title=switch(status){case 401->"Unauthorized";case 403->"Forbidden";case 503->"Service Unavailable";default->throw new IllegalArgumentException("Unsupported status");};
        if(!code.matches("[A-Z_]+"))throw new IllegalArgumentException("Invalid code");
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control","no-store");
        if(status==503)response.setHeader("Retry-After","60");
        response.getWriter().write("{\"type\":\"urn:rm:problem:"+code.toLowerCase(java.util.Locale.ROOT).replace('_','-')
                +"\",\"title\":\""+title+"\",\"status\":"+status+",\"detail\":\""+title+"\",\"code\":\""+code+"\"}");
    }
}
