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
    private Detail detail(Summary s){
        var lines=jdbc.query("""
            SELECT order_line_id,quantity FROM crm.sales_return_line
            WHERE tenant_id=? AND return_id=? ORDER BY order_line_id
            """,(rs,n)->new Line(rs.getObject(1,UUID.class),rs.getInt(2)),s.tenantId(),s.returnId());
        var events=jdbc.query("""
            SELECT event_type,occurred_at FROM crm.sales_return_event
            WHERE tenant_id=? AND return_id=? ORDER BY occurred_at,id
            """,(rs,n)->new Event(rs.getString(1),rs.getTimestamp(2).toInstant()),s.tenantId(),s.returnId());
        return new Detail(s,List.copyOf(lines),List.copyOf(events));
    }
    private Summary single(List<Summary> rows){
        if(rows.size()!=1)throw new SecurityException("RETURN_NOT_ACCESSIBLE");
        return rows.getFirst();
    }
    @Transactional
    public List<Summary> buyerList(VerifiedActor actor,int page,int size){
        return rows(" WHERE rr.buyer_user_id=?",List.of(actor.userId()),page,size);
    }
    @Transactional
    public Detail buyerDetail(VerifiedActor actor,UUID tenant,UUID id){
        return detail(single(rows(" WHERE rr.tenant_id=? AND rr.id=? AND rr.buyer_user_id=?",
                List.of(tenant,id,actor.userId()),0,1)));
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
        return detail(single(rows(" WHERE rr.tenant_id=? AND rr.id=?",List.of(tenant,id),0,1)));
    }
    @Transactional
    public List<Summary> warehouseList(VerifiedActor actor,UUID tenant,UUID warehouse,SalesReturnState state,int page,int size){
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.SALES_ORDER_READ);
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.INVENTORY_STOCK_READ);
        scopes.requireAssigned(actor.userId(),tenant,warehouse);
        return state==null?rows(" WHERE rr.tenant_id=? AND h.warehouse_id=?",List.of(tenant,warehouse),page,size):
                rows(" WHERE rr.tenant_id=? AND h.warehouse_id=? AND rr.state=?",List.of(tenant,warehouse,state.name()),page,size);
    }
    @Transactional
    public Detail warehouseDetail(VerifiedActor actor,UUID tenant,UUID warehouse,UUID id){
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.SALES_ORDER_READ);
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.INVENTORY_STOCK_READ);
        scopes.requireAssigned(actor.userId(),tenant,warehouse);
        return detail(single(rows(" WHERE rr.tenant_id=? AND h.warehouse_id=? AND rr.id=?",List.of(tenant,warehouse,id),0,1)));
    }
}
