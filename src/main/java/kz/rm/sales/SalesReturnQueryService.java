package kz.rm.sales;

import kz.rm.iam.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;

@Service
public class SalesReturnQueryService {
    public record Summary(UUID tenantId,UUID returnId,UUID orderId,UUID warehouseId,
                          SalesReturnState state,long rowVersion,String reasonCode,String policyVersion,Instant createdAt) {}
    public record Line(UUID orderLineId,int quantity) {}
    public record Event(String eventType,Instant occurredAt) {}
    public record Detail(Summary summary,List<Line> lines,List<Event> events) {}
    private final JdbcTemplate jdbc;
    private final TenantAuthorization auth;
    private final WarehouseStaffScopeService scopes;
    public SalesReturnQueryService(JdbcTemplate jdbc,TenantAuthorization auth,WarehouseStaffScopeService scopes){
        this.jdbc=jdbc;this.auth=auth;this.scopes=scopes;
    }
    private static final String BASE="""
        SELECT rr.tenant_id,rr.id,rr.order_id,h.warehouse_id,rr.state,rr.row_version,
               rr.reason_code,rr.policy_version,rr.created_at
        FROM crm.sales_return_request rr
        JOIN crm.sales_pickup_handover h ON h.tenant_id=rr.tenant_id AND h.id=rr.source_handover_id
        """;
    private List<Summary> rows(String where,List<Object> args,int page,int size){
        if(page<0||size<1||size>100)throw new IllegalArgumentException("Invalid page");
        var params=new ArrayList<>(args);params.add(size);params.add((long)page*size);
        return jdbc.query(BASE+where+" ORDER BY rr.created_at DESC,rr.id DESC LIMIT ? OFFSET ?",
            (rs,n)->new Summary(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),
                rs.getObject(4,UUID.class),SalesReturnState.valueOf(rs.getString(5)),rs.getLong(6),
                rs.getString(7),rs.getString(8),rs.getTimestamp(9).toInstant()),params.toArray());
    }
    /** One SQL statement: summary, immutable lines and event history share a snapshot.
     * Deduplicate the line/event join by their stable identifiers. */
    private Detail detail(String where,List<Object> args){
        return jdbc.query("""
            SELECT rr.tenant_id,rr.id,rr.order_id,h.warehouse_id,rr.state,rr.row_version,
                   rr.reason_code,rr.policy_version,rr.created_at,
                   rl.order_line_id,rl.quantity,e.id,e.event_type,e.occurred_at
            FROM crm.sales_return_request rr
            JOIN crm.sales_pickup_handover h ON h.tenant_id=rr.tenant_id AND h.id=rr.source_handover_id
            LEFT JOIN crm.sales_return_line rl ON rl.tenant_id=rr.tenant_id AND rl.return_id=rr.id
            LEFT JOIN crm.sales_return_event e ON e.tenant_id=rr.tenant_id AND e.return_id=rr.id
            """+where+" ORDER BY rl.order_line_id,e.occurred_at,e.id",rs->{
            Summary summary=null;
            var lines=new LinkedHashMap<UUID,Line>();
            var events=new LinkedHashMap<UUID,Event>();
            while(rs.next()){
                if(summary==null)summary=new Summary(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                    rs.getObject(3,UUID.class),rs.getObject(4,UUID.class),SalesReturnState.valueOf(rs.getString(5)),
                    rs.getLong(6),rs.getString(7),rs.getString(8),rs.getTimestamp(9).toInstant());
                UUID line=rs.getObject(10,UUID.class),event=rs.getObject(12,UUID.class);
                if(line!=null)lines.putIfAbsent(line,new Line(line,rs.getInt(11)));
                if(event!=null)events.putIfAbsent(event,new Event(rs.getString(13),rs.getTimestamp(14).toInstant()));
            }
            if(summary==null)throw new SecurityException("RETURN_NOT_ACCESSIBLE");
            return new Detail(summary,List.copyOf(lines.values()),List.copyOf(events.values()));
        },args.toArray());
    }
    @Transactional
    public List<Summary> buyerList(VerifiedActor actor,int page,int size){
        return rows(" WHERE rr.buyer_user_id=?",List.of(actor.userId()),page,size);
    }
    @Transactional
    public Detail buyerDetail(VerifiedActor actor,UUID tenant,UUID id){
        return detail(" WHERE rr.tenant_id=? AND rr.id=? AND rr.buyer_user_id=?",
                List.of(tenant,id,actor.userId()));
    }
    @Transactional
    public List<Summary> sellerList(VerifiedActor actor,UUID tenant,SalesReturnState state,int page,int size){
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.SALES_RETURN_REVIEW);
        return state==null?rows(" WHERE rr.tenant_id=?",List.of(tenant),page,size):
                rows(" WHERE rr.tenant_id=? AND rr.state=?",List.of(tenant,state.name()),page,size);
    }
    @Transactional
    public Detail sellerDetail(VerifiedActor actor,UUID tenant,UUID id){
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.SALES_RETURN_REVIEW);
        return detail(" WHERE rr.tenant_id=? AND rr.id=?",List.of(tenant,id));
    }
    @Transactional
    public List<Summary> warehouseList(VerifiedActor actor,UUID tenant,UUID warehouse,SalesReturnState state,int page,int size){
        return warehouseList(actor,tenant,warehouse,state,null,null,page,size);
    }
    @Transactional
    public List<Summary> warehouseList(VerifiedActor actor,UUID tenant,UUID warehouse,SalesReturnState state,
            UUID itemId,UUID orderId,int page,int size){
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.SALES_ORDER_READ);
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.INVENTORY_STOCK_READ);
        scopes.requireAssigned(actor.userId(),tenant,warehouse);
        var where=new StringBuilder(" WHERE rr.tenant_id=? AND h.warehouse_id=?");
        var args=new ArrayList<Object>();args.add(tenant);args.add(warehouse);
        if(state!=null){where.append(" AND rr.state=?");args.add(state.name());}
        if(orderId!=null){where.append(" AND rr.order_id=?");args.add(orderId);}
        // Match the returned line, not any unrelated SKU in the original order.
        // Immutable booked catalog identity survives subsequent catalog lifecycle changes.
        if(itemId!=null){
            where.append("""
                 AND EXISTS (SELECT 1 FROM crm.sales_return_line rl
                    JOIN crm.sales_order_line ol ON ol.tenant_id=rl.tenant_id
                      AND ol.order_id=rr.order_id AND ol.id=rl.order_line_id
                    WHERE rl.tenant_id=rr.tenant_id AND rl.return_id=rr.id
                      AND ol.catalog_item_id_snapshot=?)
                """);
            args.add(itemId);
        }
        return rows(where.toString(),args,page,size);
    }
    @Transactional
    public Detail warehouseDetail(VerifiedActor actor,UUID tenant,UUID warehouse,UUID id){
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.SALES_ORDER_READ);
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.INVENTORY_STOCK_READ);
        scopes.requireAssigned(actor.userId(),tenant,warehouse);
        return detail(" WHERE rr.tenant_id=? AND h.warehouse_id=? AND rr.id=?",List.of(tenant,warehouse,id));
    }
}
