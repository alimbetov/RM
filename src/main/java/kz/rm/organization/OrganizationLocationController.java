package kz.rm.organization;

import kz.rm.validation.RmValidationRules;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.organization.dto.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

/** Qualification-only adapter; all business authority remains in the verified service. */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/organization/locations")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class OrganizationLocationController {
    private final NativeSessionService sessions;
    private final AuthenticatedOrganizationLocations locations;
    public OrganizationLocationController(NativeSessionService sessions, AuthenticatedOrganizationLocations locations) {
        this.sessions=sessions;
        this.locations=locations;
    }
    public record Create(@NotNull OrganizationLocationEntity.Type type,@NotBlank String name,
                         @NotBlank @Pattern(regexp=RmValidationRules.KATO_CODE) String katoCode,String addressLine) {}
    public record Update(@NotBlank String name,@NotBlank @Pattern(regexp=RmValidationRules.KATO_CODE) String katoCode,String addressLine,
                         @NotNull @PositiveOrZero Long expectedVersion) {}
    public record Transition(@NotNull @PositiveOrZero Long expectedVersion) {}
    public record LocationPage(List<LocationDto> items,int page,int size,long totalElements,int totalPages) {}

    @GetMapping
    public LocationPage search(HttpServletRequest request,@PathVariable UUID tenantId,
            @RequestParam(required=false) OrganizationLocationEntity.Type type,
            @RequestParam(required=false) OrganizationLocationEntity.Status status,
            @RequestParam(required=false) @Size(max=100) String name,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(RmValidationRules.PAGE_SIZE_MAX) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->{
            var result=locations.search(a,tenantId,new LocationSearch(type,status,name),page,size);
            return new LocationPage(result.getContent(),result.getNumber(),result.getSize(),
                    result.getTotalElements(),result.getTotalPages());
        });
    }
    @GetMapping("/{locationId}")
    public LocationDto get(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID locationId) {
        return sessions.withActor(NativeSessionCookie.require(request),a->locations.get(a,tenantId,locationId));
    }
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public LocationDto create(HttpServletRequest request,@PathVariable UUID tenantId,@Valid @RequestBody Create body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->locations.create(a,tenantId,
                new LocationCreateRequest(body.type(),body.name(),body.katoCode(),body.addressLine())));
    }
    @PutMapping("/{locationId}")
    public LocationDto update(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID locationId,
                              @Valid @RequestBody Update body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->locations.update(a,tenantId,locationId,
                new LocationUpdateRequest(body.name(),body.katoCode(),body.addressLine(),body.expectedVersion())));
    }
    @PostMapping("/{locationId}/deactivate")
    public LocationDto deactivate(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID locationId,
                                  @Valid @RequestBody Transition body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->locations.deactivate(a,tenantId,locationId,body.expectedVersion()));
    }
    @PostMapping("/{locationId}/reactivate")
    public LocationDto reactivate(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID locationId,
                                  @Valid @RequestBody Transition body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->locations.reactivate(a,tenantId,locationId,body.expectedVersion()));
    }
    @PostMapping("/{locationId}/close")
    public LocationDto close(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID locationId,
                             @Valid @RequestBody Transition body) {
        return sessions.withActor(NativeSessionCookie.require(request),a->locations.close(a,tenantId,locationId,body.expectedVersion()));
    }
}
