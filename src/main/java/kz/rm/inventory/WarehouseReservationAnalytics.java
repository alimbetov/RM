package kz.rm.inventory;

import kz.rm.iam.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.Duration;
import java.util.UUID;

/** Live position and active reservation age, never a historical balance or cross-SKU quantity. */
@Service
public class WarehouseReservationAnalytics {
    private final TenantAuthorization authorization;
    private final WarehouseStaffScopeService scopes;
    private final JdbcTemplate jdbc;
    public WarehouseReservationAnalytics(TenantAuthorization authorization,WarehouseStaffScopeService scopes,JdbcTemplate jdbc){
        this.authorization=authorization;this.scopes=scopes;this.jdbc=jdbc;
    }
    public record Summary(UUID warehouseId,UUID itemId,Instant observedAt,BigDecimal onHand,
        BigDecimal reserved,BigDecimal available,long rowVersion,long activeReservationCount,
        BigDecimal activeReservationQuantity,Instant oldestReservationCreatedAt,
        Long oldestReservationAgeSeconds,boolean reservationQuantityMatchesBalance){}
    @Transactional
    public Summary read(VerifiedActor actor,UUID tenant,UUID warehouse,UUID item){
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.INVENTORY_STOCK_READ);
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.ORGANIZATION_LOCATION_READ);
        scopes.requireAssigned(actor.userId(),tenant,warehouse);
        return jdbc.query("""
            SELECT b.on_hand,b.reserved,b.row_version,count(r.id),
                   coalesce(sum(r.quantity),0),min(r.created_at)
            FROM crm.inv_stock_balance b
            LEFT JOIN crm.inv_stock_reservation r ON r.tenant_id=b.tenant_id
              AND r.location_id=b.location_id AND r.item_id=b.item_id AND r.state='ACTIVE'
            WHERE b.tenant_id=? AND b.location_id=? AND b.item_id=?
            GROUP BY b.on_hand,b.reserved,b.row_version
            """,rs->{
                if(!rs.next())throw new IllegalArgumentException("Position not found in tenant");
                BigDecimal hand=rs.getBigDecimal(1),reserved=rs.getBigDecimal(2),quantity=rs.getBigDecimal(5);
                Timestamp first=rs.getTimestamp(6);
                Instant oldest=first==null?null:first.toInstant(),now=Instant.now();
                Long age=oldest==null||oldest.isAfter(now)?null:Duration.between(oldest,now).getSeconds();
                return new Summary(warehouse,item,now,hand,reserved,hand.subtract(reserved),rs.getLong(3),
                    rs.getLong(4),quantity,oldest,age,reserved.compareTo(quantity)==0);
            },tenant,warehouse,item);
    }
}
