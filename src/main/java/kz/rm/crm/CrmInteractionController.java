package kz.rm.crm;

import kz.rm.validation.RmValidationRules;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.crm.dto.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.time.*;
import java.util.*;

/** Qualification-only native adapter; verified service owns all authority. */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/crm/interactions")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class CrmInteractionController {
    private final NativeSessionService sessions;
    private final CrmInteractionService interactions;
    public CrmInteractionController(NativeSessionService sessions,CrmInteractionService interactions) {
        this.sessions=sessions;
        this.interactions=interactions;
    }
    public record Create(@NotNull UUID customerId,UUID contactId,@NotNull CrmInteractionService.Kind kind,UUID responsibleUserId,@NotNull Instant occurredAt,Instant nextActionAt,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {}
    public record Responsible(@NotNull UUID userId,@NotNull @PositiveOrZero Long expectedVersion) {}
    public record NextAction(@NotNull Instant nextActionAt,@NotNull @PositiveOrZero Long expectedVersion) {}
    public record Version(@NotNull @PositiveOrZero Long expectedVersion) {}

    @GetMapping
    public CrmHttpPage<CrmInteractionService.Interaction> list(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) UUID customerId,@RequestParam(required=false) UUID responsibleUserId,@RequestParam(required=false) CrmInteractionService.Status status,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->CrmHttpPage.from(interactions.search(a,tenantId,customerId,responsibleUserId,status,page,size)));
    }
    @GetMapping("/{id}")
    public CrmInteractionService.Interaction get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id) {
        return sessions.withActor(NativeSessionCookie.require(request),a->interactions.get(a,tenantId,id));
    }
    @PostMapping
    public CrmInteractionService.Interaction create(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Create body) {
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),body.responsibleUserId()==null?Set.of():Set.of(body.responsibleUserId()),a->interactions.record(a,tenantId,body.customerId(),body.contactId(),body.kind(),body.responsibleUserId(),body.occurredAt(),body.nextActionAt(),body.requestKey()));
    }
    @PutMapping("/{id}/responsible")
    public CrmInteractionService.Interaction assign(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Responsible body) {
        return sessions.withActorAndAccounts(NativeSessionCookie.require(request),Set.of(body.userId()),a->interactions.assignResponsible(a,tenantId,id,body.userId(),body.expectedVersion()));
    }
    @PutMapping("/{id}/next-action")
    public CrmInteractionService.Interaction next(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody NextAction body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->interactions.setNextAction(a,tenantId,id,body.nextActionAt(),body.expectedVersion()));
    }
    @PostMapping("/{id}/complete")
    public CrmInteractionService.Interaction complete(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->interactions.complete(a,tenantId,id,body.expectedVersion()));
    }
    @PostMapping("/{id}/cancel")
    public CrmInteractionService.Interaction cancel(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->interactions.cancel(a,tenantId,id,body.expectedVersion()));
    }
    @GetMapping("/{id}/history")
    public List<CrmInteractionService.Event> history(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@RequestParam(defaultValue="50") @Min(1) @Max(RmValidationRules.HISTORY_LIMIT_MAX) int limit) {
        return sessions.withActor(NativeSessionCookie.require(request),a->interactions.history(a,tenantId,id,limit));
    }
}
