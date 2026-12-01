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
@RequestMapping("/api/v1/tenants/{tenantId}/crm/contracts")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class CrmContractController {
    private final NativeSessionService sessions;
    private final CrmContractService contracts;
    private final CrmHistoryService history;
    public CrmContractController(NativeSessionService sessions,CrmContractService contracts,CrmHistoryService history) {
        this.sessions=sessions;
        this.contracts=contracts;
        this.history=history;
    }
    public record Create(@NotNull UUID customerId,@NotBlank @Pattern(regexp=RmValidationRules.CONTRACT_CODE) String code,@NotNull LocalDate startsOn,LocalDate endsOn,@NotNull LocalDate asOf) {}
    public record Dates(@NotNull LocalDate startsOn,LocalDate endsOn,@NotNull @PositiveOrZero Long expectedVersion,@NotNull LocalDate asOf) {}
    public record State(@NotNull CustomerContractEntity.Status status,@NotNull @PositiveOrZero Long expectedVersion,@NotNull LocalDate asOf) {}
    public record Renew(@NotNull LocalDate extendedEnd,@NotNull @PositiveOrZero Long expectedVersion,@NotNull LocalDate asOf) {}

    @GetMapping
    public CrmHttpPage<CrmContractService.Contract> list(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(required=false) UUID customerId,@RequestParam LocalDate asOf,@RequestParam(defaultValue="30") @Min(0) @Max(RmValidationRules.EXPIRY_DAYS_MAX) int warningDays,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->CrmHttpPage.from(contracts.list(a,tenantId,customerId,asOf,warningDays,page,size)));
    }
    @GetMapping("/{id}")
    public CrmContractService.Contract get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@RequestParam LocalDate asOf,@RequestParam(defaultValue="30") @Min(0) @Max(RmValidationRules.EXPIRY_DAYS_MAX) int warningDays) {
        return sessions.withActor(NativeSessionCookie.require(request),a->contracts.get(a,tenantId,id,asOf,warningDays));
    }
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CrmContractService.Contract create(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Create body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->contracts.create(a,tenantId,body.customerId(),body.code(),body.startsOn(),body.endsOn(),body.asOf()));
    }
    @PutMapping("/{id}/dates")
    public CrmContractService.Contract dates(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Dates body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->contracts.changeDates(a,tenantId,id,body.startsOn(),body.endsOn(),body.expectedVersion(),body.asOf()));
    }
    @PutMapping("/{id}/status")
    public CrmContractService.Contract state(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody State body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->contracts.changeStatus(a,tenantId,id,body.status(),body.expectedVersion(),body.asOf()));
    }
    @PostMapping("/{id}/renew")
    public CrmContractService.Contract renew(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Renew body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->contracts.renew(a,tenantId,id,body.extendedEnd(),body.expectedVersion(),body.asOf()));
    }
    @GetMapping("/{id}/history")
    public List<CrmHistoryService.ContractRevision> history(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@RequestParam(defaultValue="50") @Min(1) @Max(RmValidationRules.HISTORY_LIMIT_MAX) int limit) {
        return sessions.withActor(NativeSessionCookie.require(request),a->history.contractHistory(a,tenantId,id,limit));
    }
}
