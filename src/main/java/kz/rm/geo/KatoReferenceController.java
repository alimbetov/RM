package kz.rm.geo;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/** Shared authenticated read-only reference; no tenant mutation or grant implied. */
@RestController
@RequestMapping("/api/v1/reference/kato")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class KatoReferenceController {
    private final NativeSessionService sessions;
    private final KatoReferenceService reference;
    public KatoReferenceController(NativeSessionService sessions,KatoReferenceService reference){
        this.sessions=sessions;this.reference=reference;
    }
    @GetMapping("/regions")
    public List<KatoReferenceService.Territory> regions(HttpServletRequest request){
        return sessions.withActor(NativeSessionCookie.require(request),a->reference.regions());
    }
    @GetMapping("/territories")
    public KatoReferenceService.TerritoryPage search(HttpServletRequest request,
            @RequestParam(required=false) @Pattern(regexp=RmValidationRules.KATO_CODE) String regionCode,
            @RequestParam(required=false) @Pattern(regexp=RmValidationRules.KATO_CODE) String parentCode,
            @RequestParam(required=false) KatoTerritoryType type,
            @RequestParam(required=false) @Size(max=100) String q,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->reference.search(regionCode,parentCode,type,q,page,size));
    }
    @GetMapping("/territories/{code}")
    public KatoReferenceService.Territory get(HttpServletRequest request,
            @PathVariable @Pattern(regexp=RmValidationRules.KATO_CODE) String code){
        return sessions.withActor(NativeSessionCookie.require(request),a->reference.get(code));
    }
    @GetMapping("/territories/{code}/ancestors")
    public List<KatoReferenceService.Territory> ancestors(HttpServletRequest request,
            @PathVariable @Pattern(regexp=RmValidationRules.KATO_CODE) String code){
        return sessions.withActor(NativeSessionCookie.require(request),a->reference.ancestors(code));
    }
}
