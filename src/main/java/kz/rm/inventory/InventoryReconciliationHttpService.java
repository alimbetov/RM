package kz.rm.inventory;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import java.util.UUID;
import java.util.List;

/** Tenant-wide diagnostic access is deliberately owner-only, never a stock repair API. */
@Service
@Transactional(propagation=Propagation.MANDATORY)
public class InventoryReconciliationHttpService {
    private final TenantAuthorization authorization;
    private final AuthenticatedInventoryReconciliation diagnostics;
    private final AuthenticatedInventoryReconciliationRuns runs;
    public InventoryReconciliationHttpService(TenantAuthorization authorization,AuthenticatedInventoryReconciliation diagnostics,AuthenticatedInventoryReconciliationRuns runs) {
        this.authorization=authorization;this.diagnostics=diagnostics;this.runs=runs;
    }
    private void admit(VerifiedActor actor,UUID tenant) {
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.TENANT_RBAC_MANAGE);
    }
    public AuthenticatedInventoryReconciliation.Result inspect(VerifiedActor a,UUID tenant,UUID location,UUID item){admit(a,tenant);return diagnostics.inspect(a,tenant,location,item);}
    public AuthenticatedInventoryReconciliation.Batch scan(VerifiedActor a,UUID tenant,UUID location,UUID item,int size){
        admit(a,tenant);
        if((location==null)!=(item==null))throw new IllegalArgumentException("Incomplete cursor");
        return diagnostics.scan(a,tenant,location==null?null:new AuthenticatedInventoryReconciliation.Cursor(location,item),size);
    }
    public AuthenticatedInventoryReconciliationRuns.Run start(VerifiedActor a,UUID tenant){admit(a,tenant);return runs.start(a,tenant);}
    public AuthenticatedInventoryReconciliationRuns.Step advance(VerifiedActor a,UUID tenant,UUID run,int size){admit(a,tenant);return runs.advance(a,tenant,run,size);}
    public AuthenticatedInventoryReconciliationRuns.Run fail(VerifiedActor a,UUID tenant,UUID run){admit(a,tenant);return runs.fail(a,tenant,run);}
    public List<AuthenticatedInventoryReconciliationRuns.Run> list(VerifiedActor a,UUID tenant,
            AuthenticatedInventoryReconciliationRuns.Status status,int page,int size){
        admit(a,tenant);return runs.list(a,tenant,status,page,size);
    }
    public AuthenticatedInventoryReconciliationRuns.Run get(VerifiedActor a,UUID tenant,UUID run){admit(a,tenant);return runs.get(a,tenant,run);}
    public List<AuthenticatedInventoryReconciliationRuns.Finding> findings(VerifiedActor a,UUID tenant,UUID run,int page,int size){admit(a,tenant);return runs.findings(a,tenant,run,page,size);}
}
