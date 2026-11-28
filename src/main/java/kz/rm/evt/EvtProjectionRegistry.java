package kz.rm.evt;

import kz.rm.iam.EvtPreviewAdmission;
import kz.rm.intelligence.CanonicalFactKey;
import kz.rm.sales.SalesPlacedEventReadPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

/** Explicit typed owner projection routing. No generic SQL or payload maps.
 * Registry entries do not grant access or activate rules.
 * Only the existing SALES PLACED schema 2 route is admitted.
 */
@Service
class EvtProjectionRegistry {
    private final SalesPlacedEventReadPort sales;
    EvtProjectionRegistry(SalesPlacedEventReadPort sales){this.sales=sales;}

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
}
