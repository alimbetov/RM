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
    @GetMapping("/preferences/{token}")
    public ResponseEntity<java.util.List<CrmEmailUnsubscribeService.Preference>> preferences(
            @PathVariable String token,HttpServletRequest request){
        if(request.getQueryString()!=null)return ResponseEntity.badRequest()
                .header("Cache-Control","no-store").header("Referrer-Policy","no-referrer").build();
        var preferences=service.preferences(token);
        if(preferences==null)return ResponseEntity.notFound()
                .header("Cache-Control","no-store").header("Referrer-Policy","no-referrer").build();
        return ResponseEntity.ok().header("Cache-Control","no-store")
                .header("Referrer-Policy","no-referrer").body(preferences);
    }

    @PostMapping(value="/preferences/{token}",consumes="application/x-www-form-urlencoded")
    public ResponseEntity<Void> revokePreferences(@PathVariable String token,HttpServletRequest request){
        String[] values=request.getParameterValues("category");
        if(request.getQueryString()!=null || request.getParameterMap().size()!=1
                || values==null || values.length<1 || values.length>CrmEmailUnsubscribeService.Category.values().length)
            return invalidForm();
        var categories=java.util.EnumSet.noneOf(CrmEmailUnsubscribeService.Category.class);
        for(String value:values){
            try{
                if(!categories.add(CrmEmailUnsubscribeService.Category.valueOf(value)))return invalidForm();
            }catch(IllegalArgumentException invalid){return invalidForm();}
        }
        service.revokePreferences(token,categories);
        return accepted();
    }

    @PostMapping(value="/unsubscribe-all/{token}",consumes="application/x-www-form-urlencoded")
    public ResponseEntity<Void> unsubscribeAll(@PathVariable String token,HttpServletRequest request){
        String[] action=request.getParameterValues("action");
        if(request.getQueryString()!=null || request.getParameterMap().size()!=1
                || action==null || action.length!=1 || !"unsubscribe-all".equals(action[0]))return invalidForm();
        service.unsubscribeAll(token);
        return accepted();
    }

    private ResponseEntity<Void> accepted(){
        return ResponseEntity.noContent().header("Cache-Control","no-store")
                .header("Referrer-Policy","no-referrer").build();
    }

    private ResponseEntity<Void> invalidForm(){
        return ResponseEntity.badRequest().header("Cache-Control","no-store")
                .header("Referrer-Policy","no-referrer").build();
    }

}
