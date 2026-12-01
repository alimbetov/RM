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
import java.util.*;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/picking")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class PickingQueueController {
    private final NativeSessionService sessions;
    private final SalesOrderPreparationService picking;
    public PickingQueueController(NativeSessionService sessions,SalesOrderPreparationService picking) {
        this.sessions=sessions;
        this.picking=picking;
    }

    @GetMapping("/queue")
    public List<SalesOrderPreparationService.QueueItem> queue(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID warehouseId,@RequestParam(defaultValue="0") @PositiveOrZero int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return sessions.withActor(NativeSessionCookie.require(request),a->picking.queue(a,tenantId,warehouseId,page,size));
    }

}
