package kz.rm.evt;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.intelligence.CanonicalFactKey;
import kz.rm.url.ApiRoutes;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Staged G2 candidate. Reserved namespace remains denied by the Native
 * security chain until explicit admission; no activation or delivery. */
@RestController
@RequestMapping(ApiRoutes.EVT_POLICIES)
@ConditionalOnProperty(name={"rm.security.native.qualification-enabled","rm.evt.management.qualification-enabled"},havingValue="true")
public class NativeEventPolicyController {
    private final NativeSessionService sessions;
    private final EventPolicyService policies;
    private final AuthorizedPlacedPreviewService previews;
    NativeEventPolicyController(NativeSessionService sessions,EventPolicyService policies,AuthorizedPlacedPreviewService previews){
        this.sessions=sessions;this.policies=policies;this.previews=previews;
    }
    public record Draft(UUID exactOrderId,@NotBlank @Size(max=4096) String body,
        @NotEmpty @Size(max=100) List<@NotNull UUID> recipients,
        @Size(max=4096) String conditionExpression,@NotNull CanonicalFactKey.Kind eventKind){
        EventPolicyService.DraftInput input(){
            return new EventPolicyService.DraftInput(exactOrderId,body,Set.copyOf(recipients),conditionExpression,eventKind);
        }
    }
    public record Revision(@NotNull @PositiveOrZero Long expectedVersion,@NotNull @Valid Draft draft){}
    public record Transition(@NotNull @PositiveOrZero Long expectedVersion,@NotNull EventPolicyService.State state){}
    public record Preview(@NotNull @Positive Long revision,@NotNull UUID eventId,@NotNull UUID recipientId){}
    public record PreviewResult(boolean matched,String plainText){}
    public record Field(String key,EventFieldCatalog.Type type,Set<EventFieldCatalog.Operator> operators){}
    public record Event(CanonicalFactKey.Owner owner,CanonicalFactKey.Kind kind,int schemaVersion,boolean ruleSupported,List<Field> fields){}
    @GetMapping(ApiRoutes.EVT_CATALOG)
    public List<Event> catalog(HttpServletRequest request,@PathVariable UUID tenantId){
        return sessions.withActor(NativeSessionCookie.require(request),a->policies.nativeCatalog(a,tenantId).stream()
            .map(e->new Event(e.owner(),e.kind(),e.schemaVersion(),e.ruleSupported(),e.fields().stream()
                .map(f->new Field(f.key(),f.type(),f.operators())).toList())).toList());
    }
    @GetMapping
    public EventPolicyService.PolicyPage list(HttpServletRequest request,@PathVariable UUID tenantId,
        @RequestParam(required=false) UUID afterRuleId,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit){
        return sessions.withActor(NativeSessionCookie.require(request),a->policies.nativeList(a,tenantId,afterRuleId,limit));
    }
    @GetMapping(ApiRoutes.EVT_RULE)
    public EventPolicyService.Snapshot get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID ruleId,
        @RequestParam(required=false) @Positive Long revision){
        return sessions.withActor(NativeSessionCookie.require(request),a->revision==null?
            policies.nativeCurrent(a,tenantId,ruleId):policies.nativeGet(a,tenantId,ruleId,revision));
    }
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EventPolicyService.Snapshot create(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Draft body){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.copyOf(body.recipients()),
            a->policies.nativeCreate(a,tenantId,body.input()));
    }
    @PutMapping(ApiRoutes.EVT_RULE)
    public EventPolicyService.Snapshot revise(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID ruleId,
        @Valid @RequestBody Revision body){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.copyOf(body.draft().recipients()),
            a->policies.nativeRevise(a,tenantId,ruleId,body.expectedVersion(),body.draft().input()));
    }
    @GetMapping(ApiRoutes.EVT_HISTORY)
    public EventPolicyService.HistoryPage history(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID ruleId,
        @RequestParam(defaultValue="-1") @Min(-1) long afterVersion,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit){
        return sessions.withActor(NativeSessionCookie.require(request),a->policies.nativeHistory(a,tenantId,ruleId,afterVersion,limit));
    }
    @PutMapping(ApiRoutes.EVT_TRANSITION)
    public EventPolicyService.Snapshot transition(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID ruleId,
        @Valid @RequestBody Transition body){
        return sessions.withActor(NativeSessionCookie.require(request),
            a->policies.nativeTransition(a,tenantId,ruleId,body.expectedVersion(),body.state()));
    }
    @PostMapping(ApiRoutes.EVT_PREVIEW)
    public PreviewResult preview(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID ruleId,
        @Valid @RequestBody Preview body){
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(body.recipientId()),
            a->previews.nativePreviewStored(a,tenantId,ruleId,body.revision(),body.eventId(),body.recipientId())
                .map(p->new PreviewResult(true,p.plainText())).orElseGet(()->new PreviewResult(false,null)));
    }
}
