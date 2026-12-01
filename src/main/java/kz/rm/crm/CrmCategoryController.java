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
@RequestMapping("/api/v1/tenants/{tenantId}/crm/categories")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class CrmCategoryController {
    private final NativeSessionService sessions;
    private final CrmCategoryService categories;
    public CrmCategoryController(NativeSessionService sessions,CrmCategoryService categories) {
        this.sessions=sessions;
        this.categories=categories;
    }
    public record Create(@NotBlank @Pattern(regexp=RmValidationRules.CATEGORY_CODE) String code,@NotBlank @Size(max=120) String name) {}
    public record Rename(@NotBlank @Size(max=120) String name,@NotNull @PositiveOrZero Long expectedVersion) {}
    public record Version(@NotNull @PositiveOrZero Long expectedVersion) {}

    @GetMapping
    public CrmHttpPage<CrmCategoryService.Category> list(HttpServletRequest request,@PathVariable UUID tenantId,@RequestParam(defaultValue="false") boolean activeOnly,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->CrmHttpPage.from(categories.list(a,tenantId,activeOnly,page,size)));
    }
    @GetMapping("/{id}")
    public CrmCategoryService.Category get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id) {
        return sessions.withActor(NativeSessionCookie.require(request),a->categories.get(a,tenantId,id));
    }
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CrmCategoryService.Category create(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Create body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->categories.create(a,tenantId,body.code(),body.name()));
    }
    @PutMapping("/{id}")
    public CrmCategoryService.Category rename(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Rename body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->categories.rename(a,tenantId,id,body.name(),body.expectedVersion()));
    }
    @PostMapping("/{id}/archive")
    public CrmCategoryService.Category archive(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID id,@Valid @RequestBody Version body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->categories.archive(a,tenantId,id,body.expectedVersion()));
    }
}
