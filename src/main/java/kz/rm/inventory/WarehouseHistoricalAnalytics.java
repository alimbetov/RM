package kz.rm.inventory;

import kz.rm.iam.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** Recorded ledger time, not backdated business time. Bounded and conservative on missing history. */
@Service
public class WarehouseHistoricalAnalytics {
    static final int MAX_MOVEMENTS=5000;
    private final TenantAuthorization authorization;
    private final WarehouseStaffScopeService scopes;
    private final JdbcTemplate jdbc;
    public WarehouseHistoricalAnalytics(TenantAuthorization authorization,WarehouseStaffScopeService scopes,JdbcTemplate jdbc){
        this.authorization=authorization;this.scopes=scopes;this.jdbc=jdbc;
    }
    public enum Quality { RECONCILED_RECORDED_LEDGER, NO_BASELINE, HISTORY_LIMIT, UNVERIFIED_ORDER, CHAIN_BREAK, ZERO_AVERAGE }
    record Leg(Long version,Instant at,BigDecimal before,BigDecimal after,BigDecimal delta,String reason){}
    public record Result(UUID warehouseId,UUID itemId,Instant fromInclusive,Instant toExclusive,Quality quality,
        BigDecimal openingOnHand,BigDecimal closingOnHand,BigDecimal averageOnHand,
        BigDecimal fulfilledQuantity,BigDecimal fulfillmentTurnover){}
    @Transactional
    public Result read(VerifiedActor actor,UUID tenant,UUID warehouse,UUID item,Instant from,Instant to){
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.INVENTORY_STOCK_READ);
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.ORGANIZATION_LOCATION_READ);
        scopes.requireAssigned(actor.userId(),tenant,warehouse);
        if(from==null||to==null||!from.isBefore(to)||to.isAfter(Instant.now())||
            Duration.between(from,to).compareTo(Duration.ofDays(366))>0||
            Duration.between(from,to).compareTo(Duration.ofSeconds(1))<0)
            throw new IllegalArgumentException("Invalid historical interval");
        // Single statement: the live balance and every sampled movement share one MVCC snapshot.
        return jdbc.query("""
            SELECT b.on_hand,b.row_version,m.posting_version,m.recorded_at,m.balance_before,
                   m.balance_after,m.delta_quantity,m.reason_code,m.id
            FROM crm.inv_stock_balance b LEFT JOIN crm.inv_stock_movement m
              ON m.tenant_id=b.tenant_id AND m.location_id=b.location_id AND m.item_id=b.item_id
            WHERE b.tenant_id=? AND b.location_id=? AND b.item_id=?
            ORDER BY m.posting_version ASC NULLS FIRST,m.id LIMIT ?
            """,rs->{
                if(!rs.next())throw new IllegalArgumentException("Position not found in tenant");
                BigDecimal live=rs.getBigDecimal(1);long version=rs.getLong(2);
                var legs=new ArrayList<Leg>();
                do{
                    if(rs.getObject(9)!=null){
                        Timestamp at=rs.getTimestamp(4);
                        legs.add(new Leg(rs.getObject(3,Long.class),at==null?null:at.toInstant(),
                            rs.getBigDecimal(5),rs.getBigDecimal(6),rs.getBigDecimal(7),rs.getString(8)));
                    }
                }while(rs.next());
                return calculate(warehouse,item,from,to,live,version,legs);
            },tenant,warehouse,item,MAX_MOVEMENTS+1);
    }
    static Result calculate(UUID warehouse,UUID item,Instant from,Instant to,BigDecimal live,long version,List<Leg> legs){
        if(legs.size()>MAX_MOVEMENTS)return unavailable(warehouse,item,from,to,Quality.HISTORY_LIMIT);
        if(legs.isEmpty())return unavailable(warehouse,item,from,to,Quality.NO_BASELINE);
        Leg first=legs.getFirst();
        if(first.at()==null||first.version()==null)return unavailable(warehouse,item,from,to,Quality.UNVERIFIED_ORDER);
        // Do not extrapolate before the first recorded posting or assume a legacy imported opening.
        if(first.at().isAfter(from)||first.before()==null||first.before().signum()!=0)
            return unavailable(warehouse,item,from,to,Quality.NO_BASELINE);
        long previousVersion=0;Instant previousAt=null;BigDecimal balance=BigDecimal.ZERO;
        for(Leg leg:legs){
            if(leg.version()==null||leg.version()<=previousVersion||leg.version()>version||leg.at()==null||
                previousAt!=null&&leg.at().isBefore(previousAt))
                return unavailable(warehouse,item,from,to,Quality.UNVERIFIED_ORDER);
            if(leg.before()==null||leg.after()==null||leg.delta()==null||leg.before().compareTo(balance)!=0||
                leg.after().signum()<0||leg.before().add(leg.delta()).compareTo(leg.after())!=0||
                "ORDER_FULFILLMENT".equals(leg.reason())&&leg.delta().signum()>=0)
                return unavailable(warehouse,item,from,to,Quality.CHAIN_BREAK);
            previousVersion=leg.version();previousAt=leg.at();balance=leg.after();
        }
        if(balance.compareTo(live)!=0)return unavailable(warehouse,item,from,to,Quality.CHAIN_BREAK);
        BigDecimal opening=BigDecimal.ZERO;
        for(Leg leg:legs)if(leg.at().isBefore(from))opening=leg.after();
        balance=opening;Instant cursor=from;BigDecimal integral=BigDecimal.ZERO,fulfilled=BigDecimal.ZERO;
        for(Leg leg:legs){
            if(leg.at().isBefore(from))continue;
            if(!leg.at().isBefore(to))break;
            integral=integral.add(balance.multiply(seconds(cursor,leg.at())));
            balance=leg.after();cursor=leg.at();
            if("ORDER_FULFILLMENT".equals(leg.reason()))fulfilled=fulfilled.subtract(leg.delta());
        }
        integral=integral.add(balance.multiply(seconds(cursor,to)));
        BigDecimal average=integral.divide(seconds(from,to),8,RoundingMode.HALF_UP);
        return new Result(warehouse,item,from,to,average.signum()==0?Quality.ZERO_AVERAGE:Quality.RECONCILED_RECORDED_LEDGER,
            opening,balance,average,fulfilled,average.signum()==0?null:
                fulfilled.multiply(seconds(from,to)).divide(integral,8,RoundingMode.HALF_UP));
    }
    private static BigDecimal seconds(Instant a,Instant b){
        Duration d=Duration.between(a,b);
        return BigDecimal.valueOf(d.getSeconds()).add(BigDecimal.valueOf(d.getNano(),9));
    }
    private static Result unavailable(UUID warehouse,UUID item,Instant from,Instant to,Quality quality){
        return new Result(warehouse,item,from,to,quality,null,null,null,null,null);
    }
}
