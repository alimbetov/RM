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
import java.util.List;

/** Live position and active reservation age, never a historical balance or cross-SKU quantity. */
@Service
public class WarehouseReservationAnalytics {
    private final TenantAuthorization authorization;
    private final WarehouseStaffScopeService scopes;
    private final JdbcTemplate jdbc;
    public WarehouseReservationAnalytics(TenantAuthorization authorization,WarehouseStaffScopeService scopes,JdbcTemplate jdbc){
        this.authorization=authorization;this.scopes=scopes;this.jdbc=jdbc;
    }
    public record AgeBucket(String code,long reservationCount,BigDecimal quantity){}
    public record Summary(UUID warehouseId,UUID itemId,Instant observedAt,BigDecimal onHand,
        BigDecimal reserved,BigDecimal available,long rowVersion,long activeReservationCount,
        BigDecimal activeReservationQuantity,Instant oldestReservationCreatedAt,
        Long oldestReservationAgeSeconds,boolean reservationQuantityMatchesBalance,List<AgeBucket> ageBuckets){}
    @Transactional
    public Summary read(VerifiedActor actor,UUID tenant,UUID warehouse,UUID item){
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.INVENTORY_STOCK_READ);
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.ORGANIZATION_LOCATION_READ);
        scopes.requireAssigned(actor.userId(),tenant,warehouse);
        Instant now=Instant.now();
        Timestamp oneDay=Timestamp.from(now.minus(Duration.ofDays(1))),threeDays=Timestamp.from(now.minus(Duration.ofDays(3))),cutoff=Timestamp.from(now);
        return jdbc.query("""
            SELECT b.on_hand,b.reserved,b.row_version,count(r.id),
                   coalesce(sum(r.quantity),0),min(r.created_at),
                   count(CASE WHEN r.created_at>? AND r.created_at<=? THEN 1 END),
                   coalesce(sum(CASE WHEN r.created_at>? AND r.created_at<=? THEN r.quantity ELSE 0 END),0),
                   count(CASE WHEN r.created_at>? AND r.created_at<=? THEN 1 END),
                   coalesce(sum(CASE WHEN r.created_at>? AND r.created_at<=? THEN r.quantity ELSE 0 END),0),
                   count(CASE WHEN r.created_at<=? THEN 1 END),
                   coalesce(sum(CASE WHEN r.created_at<=? THEN r.quantity ELSE 0 END),0)
            FROM crm.inv_stock_balance b
            LEFT JOIN crm.inv_stock_reservation r ON r.tenant_id=b.tenant_id
              AND r.location_id=b.location_id AND r.item_id=b.item_id AND r.state='ACTIVE'
            WHERE b.tenant_id=? AND b.location_id=? AND b.item_id=?
            GROUP BY b.on_hand,b.reserved,b.row_version
            """,rs->{
                if(!rs.next())throw new IllegalArgumentException("Position not found in tenant");
                BigDecimal hand=rs.getBigDecimal(1),reserved=rs.getBigDecimal(2),quantity=rs.getBigDecimal(5);
                Timestamp first=rs.getTimestamp(6);
                Instant oldest=first==null?null:first.toInstant();
                Long age=oldest==null||oldest.isAfter(now)?null:Duration.between(oldest,now).getSeconds();
                return new Summary(warehouse,item,now,hand,reserved,hand.subtract(reserved),rs.getLong(3),
                    rs.getLong(4),quantity,oldest,age,reserved.compareTo(quantity)==0,List.of(
                        new AgeBucket("UNDER_24H",rs.getLong(7),rs.getBigDecimal(8)),
                        new AgeBucket("24_TO_72H",rs.getLong(9),rs.getBigDecimal(10)),
                        new AgeBucket("AT_LEAST_72H",rs.getLong(11),rs.getBigDecimal(12)),
                        new AgeBucket("UNKNOWN",rs.getLong(4)-rs.getLong(7)-rs.getLong(9)-rs.getLong(11),
                            quantity.subtract(rs.getBigDecimal(8)).subtract(rs.getBigDecimal(10)).subtract(rs.getBigDecimal(12)))));
            },oneDay,cutoff,oneDay,cutoff,threeDays,oneDay,threeDays,oneDay,threeDays,threeDays,tenant,warehouse,item);
    }
    public record MovementSummary(UUID warehouseId,UUID itemId,Instant recordedFromInclusive,
        Instant recordedToExclusive,Instant observedAt,String coverage,long movementCount,
        BigDecimal incomingQuantity,BigDecimal outgoingQuantity,BigDecimal netQuantity){}
    @Transactional
    public MovementSummary movements(VerifiedActor actor,UUID tenant,UUID warehouse,UUID item,Instant from,Instant to){
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.INVENTORY_STOCK_READ);
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.ORGANIZATION_LOCATION_READ);
        scopes.requireAssigned(actor.userId(),tenant,warehouse);
        if(from==null||to==null||!from.isBefore(to)||Duration.between(from,to).compareTo(Duration.ofDays(366))>0)
            throw new IllegalArgumentException("Movement interval must be increasing and at most 366 days");
        return jdbc.query("""
            SELECT count(m.id),
                coalesce(sum(CASE WHEN m.delta_quantity>0 THEN m.delta_quantity ELSE 0 END),0),
                coalesce(sum(CASE WHEN m.delta_quantity<0 THEN -m.delta_quantity ELSE 0 END),0)
            FROM crm.inv_stock_balance b
            LEFT JOIN crm.inv_stock_movement m ON m.tenant_id=b.tenant_id AND m.location_id=b.location_id
                AND m.item_id=b.item_id AND m.recorded_at>=? AND m.recorded_at<?
            WHERE b.tenant_id=? AND b.location_id=? AND b.item_id=?
            GROUP BY b.tenant_id,b.location_id,b.item_id
            """,rs->{
                if(!rs.next())throw new IllegalArgumentException("Position not found in tenant");
                BigDecimal incoming=rs.getBigDecimal(2),outgoing=rs.getBigDecimal(3);
                return new MovementSummary(warehouse,item,from,to,Instant.now(),"RECORDED_MOVEMENTS_ONLY",
                    rs.getLong(1),incoming,outgoing,incoming.subtract(outgoing));
            },Timestamp.from(from),Timestamp.from(to),tenant,warehouse,item);
    }
}
