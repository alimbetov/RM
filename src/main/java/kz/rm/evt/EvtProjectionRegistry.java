package kz.rm.evt;

import kz.rm.iam.EvtPreviewAdmission;
import kz.rm.intelligence.CanonicalFactKey;
import kz.rm.sales.SalesPlacedEventReadPort;
import kz.rm.inventory.InventoryEvtMovementReadPort;
import kz.rm.iam.VerifiedActor;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

/** Explicit typed owner projection routing. No generic SQL or payload maps.
 * Registry entries do not grant access or activate rules.
 * SALES PLACED remains the only delivery-admitted route; inventory is draft/evaluation only.
 */
@Service
class EvtProjectionRegistry {
    private final SalesPlacedEventReadPort sales;
    private final InventoryEvtMovementReadPort inventory;
    private final EvtPreviewAdmission admission;
    EvtProjectionRegistry(SalesPlacedEventReadPort sales,InventoryEvtMovementReadPort inventory,EvtPreviewAdmission admission){
        this.sales=sales;this.inventory=inventory;this.admission=admission;
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public SalesPlacedEventReadPort.BookedProjection requireBooked(EvtPreviewAdmission.Permit permit,
            UUID tenant,UUID recipient,CanonicalFactKey key,int schemaVersion){
        if(permit==null||tenant==null||recipient==null||key==null||!tenant.equals(key.tenantId()))
            throw new SecurityException("EVT_PROJECTION_SCOPE_DENIED");
        permit.assertCurrent(tenant,recipient);
        boolean supported=EventFieldCatalog.events().stream().anyMatch(e->e.ruleSupported()
            &&e.owner()==key.owner()&&e.kind()==key.kind()&&e.schemaVersion()==schemaVersion);
        if(!supported||key.owner()!=CanonicalFactKey.Owner.SALES||key.kind()!=CanonicalFactKey.Kind.ORDER_PLACED)
            throw new SecurityException("EVT_PROJECTION_NOT_ADMITTED");
        return sales.requireBookedProjection(permit,tenant,recipient,key.sourceId());
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public SalesPlacedEventReadPort.LifecycleProjection requireLifecycle(EvtPreviewAdmission.Permit permit,UUID tenant,UUID recipient,CanonicalFactKey key,int schemaVersion){
        requireScope(tenant,key,CanonicalFactKey.Owner.SALES,schemaVersion);
        return sales.requireLifecycleProjection(permit,tenant,recipient,key);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public InventoryEvtMovementReadPort.Projection requireInventory(EvtPreviewAdmission.InventoryPermit permit,UUID tenant,UUID recipient,CanonicalFactKey key,int schemaVersion){
        return requireVerifiedInventory(permit,tenant,recipient,key,schemaVersion).facts();
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public InventoryEvtMovementReadPort.VerifiedProjection requireVerifiedInventory(
            EvtPreviewAdmission.InventoryPermit permit,UUID tenant,UUID recipient,CanonicalFactKey key,int schemaVersion){
        requireScope(tenant,key,CanonicalFactKey.Owner.INVENTORY,schemaVersion);
        if(permit==null||recipient==null||key.kind()!=CanonicalFactKey.Kind.STOCK_MOVEMENT
                ||EventFieldCatalog.events().stream().noneMatch(e->e.ruleSupported()
                    &&e.owner()==key.owner()&&e.kind()==key.kind()&&e.schemaVersion()==schemaVersion))
            throw new SecurityException("EVT_PROJECTION_NOT_ADMITTED");
        return inventory.requireVerifiedMovement(permit,tenant,recipient,key);
    }
    // Independent qualification entry points; not delivery.
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED,timeout=15)
    public SalesPlacedEventReadPort.LifecycleProjection qualifySales(VerifiedActor actor,UUID tenant,UUID recipient,
            CanonicalFactKey key,int schemaVersion){
        requireScope(tenant,key,CanonicalFactKey.Owner.SALES,schemaVersion);
        return sales.requireLifecycleProjection(admission.require(actor,tenant,recipient),tenant,recipient,key);
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED,timeout=15)
    public InventoryEvtMovementReadPort.Projection qualifyInventory(VerifiedActor actor,UUID tenant,UUID recipient,
            CanonicalFactKey key,int schemaVersion){
        requireScope(tenant,key,CanonicalFactKey.Owner.INVENTORY,schemaVersion);
        return requireVerifiedInventory(admission.requireInventory(actor,tenant,recipient),tenant,recipient,key,schemaVersion).facts();
    }
    private static void requireScope(UUID tenant,CanonicalFactKey key,CanonicalFactKey.Owner owner,int schemaVersion){
        if(tenant==null||key==null||!tenant.equals(key.tenantId())||owner!=key.owner()||schemaVersion!=2)
            throw new SecurityException("EVT_PROJECTION_NOT_ADMITTED");
    }
}
