package kz.rm.catalog;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.http.BusinessHttpPage;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** Qualification-only REST adapter. Authorization and invariants remain in existing services. */
@kz.rm.http.BusinessApiAudit(status=kz.rm.http.BusinessApiAudit.Status.NEEDS_REWORK,
    findings={"FE-CAT-001","FE-CAT-002"},journeys={"CATALOG_GROUP_EDITOR"})
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/catalog/groups")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class CatalogGroupController {
    private final NativeSessionService sessions;
    private final CatalogGroupService groups;
    public CatalogGroupController(NativeSessionService sessions,CatalogGroupService groups) {
        this.sessions=sessions;
        this.groups=groups;
    }

    public record Node(@NotNull CatalogItem.Kind kind,@NotBlank @Pattern(regexp="[A-Z0-9][A-Z0-9._/-]{0,79}") String code,@NotBlank @Size(max=240) String label,UUID parentId,@NotNull @PositiveOrZero Long expectedRevision) {}
    public record Assignment(@NotNull UUID groupId,@NotNull @PositiveOrZero Long expectedRevision) {}

    @GetMapping
    public BusinessHttpPage<CatalogGroupService.Node> search(HttpServletRequest request,@PathVariable UUID tenantId,
        @RequestParam CatalogItem.Kind kind,@RequestParam(defaultValue="true") boolean currentOnly,
        @RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),
            a->BusinessHttpPage.from(groups.search(a,tenantId,kind,currentOnly,page,size)));
    }

    @GetMapping("/{groupId}")
    public CatalogGroupService.Node get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID groupId){
        return sessions.withActor(NativeSessionCookie.require(request),a->groups.getNode(a,tenantId,groupId));
    }

    @GetMapping("/items/{itemId}/assignment")
    public CatalogGroupService.Assignment assignment(HttpServletRequest request,@PathVariable UUID tenantId,
        @PathVariable UUID itemId,@RequestParam(required=false) @Positive Long revision){
        return sessions.withActor(NativeSessionCookie.require(request),a->groups.getAssignment(a,tenantId,itemId,revision));
    }

    @PostMapping
    public CatalogGroupService.Node append(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Node body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->groups.appendNode(a,tenantId,body.kind(),body.code(),body.label(),body.parentId(),body.expectedRevision()));
    }

    @PutMapping("/items/{itemId}/assignment")
    public CatalogGroupService.Assignment assign(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID itemId,@Valid @RequestBody Assignment body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->groups.assign(a,tenantId,itemId,body.groupId(),body.expectedRevision()));
    }

}
