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
@kz.rm.http.BusinessApiAudit(status=kz.rm.http.BusinessApiAudit.Status.NEEDS_REWORK,
    findings={"FE-CRM-001"},journeys={"CRM_CUSTOMER_CONTACT_LIFECYCLE"})
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/crm/contacts")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class CrmContactController {
    private final NativeSessionService sessions;
    private final AuthenticatedCrmCommands commands;
    private final AuthenticatedCrmQueries queries;
    private final CrmHistoryService history;
    public CrmContactController(NativeSessionService sessions,AuthenticatedCrmCommands commands,AuthenticatedCrmQueries queries,CrmHistoryService history) {
        this.sessions=sessions;
        this.commands=commands;
        this.queries=queries;
        this.history=history;
    }
    public record Create(@NotNull UUID customerId,@NotBlank @Size(max=RmValidationRules.NAME_MAX) String name,@Size(max=RmValidationRules.EMAIL_MAX) String email,@Size(max=RmValidationRules.CRM_PHONE_MAX) String phone) {
        @Override public String toString(){return "Create[REDACTED]";}
    }
    public record Update(@NotBlank @Size(max=RmValidationRules.NAME_MAX) String name,@Size(max=RmValidationRules.EMAIL_MAX) String email,@Size(max=RmValidationRules.CRM_PHONE_MAX) String phone,@NotNull @PositiveOrZero Long expectedVersion) {
        @Override public String toString(){return "Update[REDACTED]";}
    }
    public record Consent(@NotNull Boolean granted,@NotBlank @Size(max=RmValidationRules.CONSENT_PURPOSE_MAX) String purpose,@NotBlank @Size(max=RmValidationRules.CONSENT_POLICY_MAX) String policyVersion,@NotBlank @Size(max=RmValidationRules.CONSENT_SOURCE_MAX) String source,@NotBlank @Pattern(regexp=RmValidationRules.REQUEST_KEY) String requestKey) {
        @Override public String toString(){return "Consent[REDACTED]";}
    }
    public record Version(@NotNull @PositiveOrZero Long expectedVersion) {}

    @GetMapping
    public CrmHttpPage<ContactSummary> list(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) UUID customerId,@RequestParam(required=false) @Pattern(regexp="ACTIVE|ARCHIVED") String status,@RequestParam(required=false) Boolean primaryOnly,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->CrmHttpPage.from(queries.contacts(a,tenantId,new ContactSearch(customerId,status,primaryOnly),page,size)));
    }
    @GetMapping("/{id}")
    public CrmCustomerService.Contact get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.getContact(a,tenantId,id));
    }
    @GetMapping("/{id}/status")
    public CrmContactEntity.Status status(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.contactStatus(a,tenantId,id));
    }
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CrmCustomerService.Contact create(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Create body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.addContact(a,tenantId,body.customerId(),body.name(),body.email(),body.phone()));
    }
    @PutMapping("/{id}")
    public CrmCustomerService.Contact update(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Update body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.updateContact(a,tenantId,id,body.name(),body.email(),body.phone(),body.expectedVersion()));
    }
    @PostMapping("/{id}/archive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archive(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Version body) {
        sessions.withActor(NativeSessionCookie.require(request),a->{commands.archiveContact(a,tenantId,id,body.expectedVersion());return null;});
    }
    @PostMapping("/{id}/restore")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restore(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Version body) {
        sessions.withActor(NativeSessionCookie.require(request),a->{commands.restoreContact(a,tenantId,id,body.expectedVersion());return null;});
    }
    @PostMapping("/{id}/email-consents")
    public UUID consent(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Consent body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.recordEmailConsentOnce(a,tenantId,id,body.granted(),body.purpose(),body.policyVersion(),body.source(),body.requestKey()));
    }
    @GetMapping("/{id}/email-consents")
    public boolean hasConsent(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@RequestParam @NotBlank @Size(max=RmValidationRules.CONSENT_PURPOSE_MAX) String purpose) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.hasEmailConsent(a,tenantId,id,purpose));
    }
    @GetMapping("/{id}/history")
    public List<CrmHistoryService.ContactChange> history(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@RequestParam(defaultValue="50") @Min(1) @Max(RmValidationRules.HISTORY_LIMIT_MAX) int limit) {
        return sessions.withActor(NativeSessionCookie.require(request),a->history.contactHistory(a,tenantId,id,limit));
    }
}
