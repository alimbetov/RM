package kz.rm.sales;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/picking")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class PickingResponsibilityController {
    private final NativeSessionService sessions;
    private final SalesOrderPreparationService picking;
    public PickingResponsibilityController(NativeSessionService sessions,SalesOrderPreparationService picking) {
        this.sessions=sessions;
        this.picking=picking;
    }

    @GetMapping("/responsibility")
    public List<SalesOrderPreparationService.QueueItem> list(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@RequestParam UUID assigneeUserId,@RequestParam(defaultValue="20") @Min(1) @Max(100) int limit,@RequestParam(defaultValue="0") @Min(0) @Max(100000) int offset) {
        return sessions.withActor(NativeSessionCookie.require(request),a->picking.responsibility(a,tenantId,warehouseId,assigneeUserId,limit,offset));
    }

}
