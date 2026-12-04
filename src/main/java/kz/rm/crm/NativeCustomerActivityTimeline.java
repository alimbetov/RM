package kz.rm.crm;

import kz.rm.iam.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** Live, bounded event timeline. No free text or actor/buyer identity in the projection. */
@Service
public class NativeCustomerActivityTimeline {
    private final NativeSessionService sessions;
    private final CrmBuyerLinkService links;
    private final AuthenticatedCrmQueries crm;
    private final TenantAuthorization authorization;
    private final JdbcTemplate jdbc;
    public NativeCustomerActivityTimeline(NativeSessionService sessions,CrmBuyerLinkService links,
            AuthenticatedCrmQueries crm,TenantAuthorization authorization,JdbcTemplate jdbc){
        this.sessions=sessions;this.links=links;this.crm=crm;this.authorization=authorization;this.jdbc=jdbc;
    }
    public enum Source { CUSTOMER, INTERACTION, CONTRACT, TASK, ORDER }
    public record Event(Source source,UUID eventId,UUID objectId,String action,Instant occurredAt){}
    public record Cursor(Instant occurredAt,Source source,UUID eventId){}
    public record Page(Instant fromInclusive,Instant toExclusive,List<Event> items,Cursor nextCursor){}
    public Page read(String token,UUID tenant,UUID customer,Instant from,Instant to,int limit,
                     Instant afterAt,Source afterSource,UUID afterId){
        if(from==null||to==null||!from.isBefore(to)||Duration.between(from,to).compareTo(Duration.ofDays(366))>0
            ||limit<1||limit>100||(afterAt==null)!=(afterSource==null)||(afterAt==null)!=(afterId==null)
            ||afterAt!=null&&(afterAt.isBefore(from)||!afterAt.isBefore(to)))
            throw new IllegalArgumentException("Invalid activity interval or cursor");
        UUID buyer=sessions.withActor(token,actor->admit(actor,tenant,customer));
        return sessions.withActorAndAccounts(token,buyer==null?Set.of():Set.of(buyer),actor->{
            UUID current=admit(actor,tenant,customer);
            UUID eligible=buyer!=null&&buyer.equals(current)?buyer:null;
            // The order branch repeats current link and active account/customer predicates
            // in the SAME statement as the event read. Never infer a customer from buyer PII.
            String sql="""
                SELECT source_kind,event_id,object_id,action_code,event_at FROM (
                    SELECT 'CUSTOMER' AS source_kind,e.id AS event_id,e.customer_id AS object_id,e.action_code,e.occurred_at AS event_at
                    FROM crm.customer_change_event e WHERE e.tenant_id=? AND e.customer_id=?
                    UNION ALL
                    SELECT 'INTERACTION',e.id,i.id,e.action_code,e.occurred_at
                    FROM crm.customer_interaction_event e JOIN crm.customer_interaction i
                      ON i.tenant_id=e.tenant_id AND i.id=e.interaction_id
                    WHERE i.tenant_id=? AND i.customer_id=?
                    UNION ALL
                    SELECT 'CONTRACT',e.id,c.id,e.action_code,e.occurred_at
                    FROM crm.contract_revision e JOIN crm.customer_contract c
                      ON c.tenant_id=e.tenant_id AND c.id=e.contract_id
                    WHERE c.tenant_id=? AND c.customer_id=?
                    UNION ALL
                    SELECT 'TASK',e.id,t.id,e.action_code,e.occurred_at
                    FROM crm.task_event e JOIN crm.task_item t ON t.tenant_id=e.tenant_id AND t.id=e.task_id
                    JOIN crm.task_crm_followup l ON l.tenant_id=t.tenant_id AND l.task_id=t.id
                    JOIN crm.customer_interaction i ON i.tenant_id=l.tenant_id AND i.id=l.interaction_id
                    WHERE t.tenant_id=? AND i.customer_id=? AND (t.created_by=? OR t.assignee_user_id=?)
                    UNION ALL
                    SELECT 'ORDER',e.id,o.id,e.event_type,e.occurred_at
                    FROM crm.sales_order_status_event e JOIN crm.sales_order o ON o.tenant_id=e.tenant_id AND o.id=e.order_id
                    JOIN crm.customer_buyer_link l ON l.tenant_id=o.tenant_id AND l.buyer_user_id=o.buyer_user_id
                    JOIN crm.customer c ON c.tenant_id=l.tenant_id AND c.id=l.customer_id
                    JOIN public.iam_user_account a ON a.id=l.buyer_user_id
                    WHERE l.tenant_id=? AND l.customer_id=? AND l.buyer_user_id=?
                      AND l.status='CONFIRMED' AND c.status='ACTIVE' AND a.status='ACTIVE'
                ) events WHERE event_at>=? AND event_at<?
                """;
            var args=new ArrayList<Object>(Arrays.asList(tenant,customer,tenant,customer,tenant,customer,
                tenant,customer,actor.userId(),actor.userId(),tenant,customer,eligible,Timestamp.from(from),Timestamp.from(to)));
            if(afterAt!=null){
                sql+=" AND (event_at<? OR (event_at=? AND (source_kind<? OR (source_kind=? AND event_id<?))))";
                args.addAll(List.of(Timestamp.from(afterAt),Timestamp.from(afterAt),afterSource.name(),afterSource.name(),afterId));
            }
            sql+=" ORDER BY event_at DESC,source_kind DESC,event_id DESC LIMIT ?";
            args.add(limit+1);
            var rows=jdbc.query(sql,(rs,n)->new Event(Source.valueOf(rs.getString(1)),rs.getObject(2,UUID.class),
                rs.getObject(3,UUID.class),rs.getString(4),rs.getTimestamp(5).toInstant()),args.toArray());
            var items=List.copyOf(rows.subList(0,Math.min(limit,rows.size())));
            Event last=rows.size()>limit?items.getLast():null;
            return new Page(from,to,items,last==null?null:new Cursor(last.occurredAt(),last.source(),last.eventId()));
        });
    }
    private UUID admit(VerifiedActor actor,UUID tenant,UUID customer){
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.TASK_READ);
        UUID buyer=links.confirmedBuyerForHistory(actor,tenant,customer);
        crm.getCustomer(actor,tenant,customer);
        return buyer;
    }
}
