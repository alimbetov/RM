package kz.rm.crm;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** No session or ambient authority: the capability permits only a scoped revoke.
 * Qualification-only until ingress redaction, rate limits and delivery are qualified.
 */
@RestController
@RequestMapping("/api/v1/public/communications")
@ConditionalOnProperty(name="rm.security.public-communications.qualification-enabled",havingValue="true")
public class CrmPublicUnsubscribeController {
    private final CrmEmailUnsubscribeService service;
    public CrmPublicUnsubscribeController(CrmEmailUnsubscribeService service){this.service=service;}

    @PostMapping(value="/unsubscribe/{token}",consumes={"application/x-www-form-urlencoded","multipart/form-data"})
    public ResponseEntity<Void> unsubscribe(@PathVariable String token,HttpServletRequest request){
        // Inspect raw servlet values; do not let MVC's comma-to-array conversion
        // reinterpret a single malformed form field as a valid command.
        String[] action=request.getParameterValues("List-Unsubscribe");
        // One-click form only; never accept action from a query string.
        if(request.getQueryString()!=null || request.getParameterMap().size()!=1
                || action==null || action.length!=1 || !"One-Click".equals(action[0]))
            return ResponseEntity.badRequest().header("Cache-Control","no-store")
                    .header("Referrer-Policy","no-referrer").build();
        service.unsubscribe(token);
        // Uniform response for valid, stale, unknown and replayed capabilities.
        return ResponseEntity.noContent().header("Cache-Control","no-store")
                .header("Referrer-Policy","no-referrer").build();
    }
}
