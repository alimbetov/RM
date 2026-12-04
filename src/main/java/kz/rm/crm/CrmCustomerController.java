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
@RequestMapping("/api/v1/tenants/{tenantId}/crm/customers")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class CrmCustomerController {
    private final NativeSessionService sessions;
    private final AuthenticatedCrmCommands commands;
    private final AuthenticatedCrmQueries queries;
    private final CrmCategoryService categories;
    private final CrmHistoryService history;
    public CrmCustomerController(NativeSessionService sessions,AuthenticatedCrmCommands commands,AuthenticatedCrmQueries queries,CrmCategoryService categories,CrmHistoryService history) {
        this.sessions=sessions;
        this.commands=commands;
        this.queries=queries;
        this.categories=categories;
        this.history=history;
    }
    public record Create(@NotBlank @Size(max=RmValidationRules.NAME_MAX) String name,@Pattern(regexp=RmValidationRules.KATO_CODE) String katoCode) {
        @Override public String toString(){return "Create[REDACTED]";}
    }
    public record Update(@NotBlank @Size(max=RmValidationRules.NAME_MAX) String name,@Pattern(regexp=RmValidationRules.KATO_CODE) String katoCode,@NotNull @PositiveOrZero Long expectedVersion) {
        @Override public String toString(){return "Update[REDACTED]";}
    }
    public record Version(@NotNull @PositiveOrZero Long expectedVersion) {}
    public record CategoryAssignment(UUID categoryId,@NotNull @PositiveOrZero Long expectedVersion) {}

    @GetMapping
    public CrmHttpPage<CustomerSummary> list(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) @Pattern(regexp="PERSON|COMPANY") String type,@RequestParam(required=false) @Pattern(regexp="ACTIVE|ARCHIVED") String status,@RequestParam(required=false) @Pattern(regexp="[0-9]{2}") String regionZoneId,@RequestParam(required=false) @Size(max=100) String companyNameContains,@RequestParam(required=false) @Pattern(regexp=RmValidationRules.CATEGORY_CODE) String categoryCode,@RequestParam(required=false) Instant createdFrom,@RequestParam(required=false) Instant createdTo,@RequestParam(required=false) LocalDate asOfDate,@RequestParam(required=false) @Min(0) @Max(RmValidationRules.EXPIRY_DAYS_MAX) Integer expiresWithinDays,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->CrmHttpPage.from(queries.customers(a,tenantId,new CustomerSearch(type,status,regionZoneId,companyNameContains,categoryCode,createdFrom,createdTo,asOfDate,expiresWithinDays),page,size)));
    }
    @GetMapping("/{id}")
    public CrmCustomerService.Customer get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.getCustomer(a,tenantId,id));
    }
    @GetMapping("/{id}/status")
    public CrmCustomerEntity.Status status(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id) {
        return sessions.withActor(NativeSessionCookie.require(request),a->queries.customerStatus(a,tenantId,id));
    }
    @PostMapping("/persons")
    @ResponseStatus(HttpStatus.CREATED)
    public CrmCustomerService.Customer person(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Create body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.createPerson(a,tenantId,body.name(),body.katoCode()));
    }
    @PostMapping("/companies")
    @ResponseStatus(HttpStatus.CREATED)
    public CrmCustomerService.Customer company(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Create body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.createCompany(a,tenantId,body.name(),body.katoCode()));
    }
    @PutMapping("/{id}/person")
    public CrmCustomerService.Customer updatePerson(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Update body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.updatePerson(a,tenantId,id,body.name(),body.katoCode(),body.expectedVersion()));
    }
    @PutMapping("/{id}/company")
    public CrmCustomerService.Customer updateCompany(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Update body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->commands.updateCompany(a,tenantId,id,body.name(),body.katoCode(),body.expectedVersion()));
    }
    @PostMapping("/{id}/archive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archive(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Version body) {
        sessions.withActor(NativeSessionCookie.require(request),a->{commands.archiveCustomer(a,tenantId,id,body.expectedVersion());return null;});
    }
    @PostMapping("/{id}/restore")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restore(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Version body) {
        sessions.withActor(NativeSessionCookie.require(request),a->{commands.restoreCustomer(a,tenantId,id,body.expectedVersion());return null;});
    }
    @PutMapping("/{id}/primary-category")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void assignCategory(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody CategoryAssignment body) {
        sessions.withActor(NativeSessionCookie.require(request),a->{categories.assignPrimary(a,tenantId,id,body.categoryId(),body.expectedVersion());return null;});
    }
    @GetMapping("/{id}/history")
    public List<CrmHistoryService.CustomerChange> history(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@RequestParam(defaultValue="50") @Min(1) @Max(RmValidationRules.HISTORY_LIMIT_MAX) int limit) {
        return sessions.withActor(NativeSessionCookie.require(request),a->history.customerHistory(a,tenantId,id,limit));
    }
}
