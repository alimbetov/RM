package kz.rm.evt;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Recipient-only qualification inbox. No supplied recipient identity.
 * Fresh permission checks on every read/ack, no external delivery.
 */
@Service
@ConditionalOnProperty(name="rm.evt.inapp-qualification.enabled",havingValue="true")
@Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
class NotificationInboxService {
    public record Item(UUID id,UUID rule,long revision,UUID event,String plainText,Instant createdAt,Instant readAt) {}
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final kz.rm.sales.SalesNotificationTargetReadPort targets;
    NotificationInboxService(JdbcTemplate jdbc,TenantAuthorization authorization,
            kz.rm.sales.SalesNotificationTargetReadPort targets){
        this.jdbc=jdbc;this.authorization=authorization;this.targets=targets;
    }
    public List<Item> list(VerifiedActor actor,UUID tenant,int limit){
        if(limit<1 || limit>100)throw new IllegalArgumentException("EVT_INBOX_LIMIT");
        UUID recipient=admit(actor,tenant);
        var items=jdbc.query("""
            SELECT id,rule_id,revision,source_id,plain_text,created_at,read_at
            FROM crm.evt_notification WHERE tenant_id=? AND recipient_id=?
            ORDER BY created_at DESC,id LIMIT ?
            """,(rs,n)->{
                var read=rs.getTimestamp(7);
                return new Item(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getLong(3),
                    rs.getObject(4,UUID.class),rs.getString(5),rs.getTimestamp(6).toInstant(),
                    read==null?null:read.toInstant());
            },tenant,recipient,limit);
        actor.userId();
        return List.copyOf(items);
    }
    public boolean markRead(VerifiedActor actor,UUID tenant,UUID id){
        if(id==null)throw new SecurityException("EVT_INBOX_DENIED");
        UUID recipient=admit(actor,tenant);
        jdbc.update("""
            UPDATE crm.evt_notification SET read_at=clock_timestamp()
            WHERE tenant_id=? AND recipient_id=? AND id=? AND read_at IS NULL
            """,tenant,recipient,id);
        boolean exists=Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM crm.evt_notification WHERE tenant_id=? AND recipient_id=? AND id=?)
            """,Boolean.class,tenant,recipient,id));
        actor.userId();
        return exists;
    }
    public record Unread(long count) {}
    public record Acknowledgement(UUID id,boolean read) {}

    // Native actors are transaction-bound. Never suspend the session transaction.
    @Transactional(propagation=Propagation.MANDATORY)
    public kz.rm.http.BusinessHttpPage<Item> nativeList(VerifiedActor actor,UUID tenant,boolean unreadOnly,int page,int size){
        requireNative(actor);
        if(page<0||page>10000||size<1||size>100)throw new IllegalArgumentException("EVT_INBOX_PAGE");
        UUID recipient=admit(actor,tenant);
        String filter=unreadOnly?" AND read_at IS NULL":"";
        long total=jdbc.queryForObject("SELECT count(*) FROM crm.evt_notification WHERE tenant_id=? AND recipient_id=?"+filter,Long.class,tenant,recipient);
        var rows=jdbc.query("""
            SELECT id,rule_id,revision,source_id,plain_text,created_at,read_at
            FROM crm.evt_notification WHERE tenant_id=? AND recipient_id=?
            """+filter+" ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",(rs,n)->map(rs),tenant,recipient,size,(long)page*size);
        actor.userId();
        return kz.rm.http.BusinessHttpPage.from(new org.springframework.data.domain.PageImpl<>(rows,
            org.springframework.data.domain.PageRequest.of(page,size),total));
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public NotificationDetailDto nativeDetail(VerifiedActor actor,UUID tenant,UUID id){
        requireNative(actor);
        UUID recipient=admit(actor,tenant);
        Item item=jdbc.query("""
            SELECT id,rule_id,revision,source_id,plain_text,created_at,read_at
            FROM crm.evt_notification WHERE tenant_id=? AND recipient_id=? AND id=?
            """,rs->rs.next()?map(rs):null,tenant,recipient,id);
        if(item==null)throw new SecurityException("EVT_INBOX_DENIED");
        // Recipient ownership is established before resolving the persisted event.
        UUID order=targets.requirePlacedOrder(actor,tenant,item.event());
        actor.userId();
        return new NotificationDetailDto(item.id(),item.rule(),item.revision(),item.event(),
            item.plainText(),item.createdAt(),item.readAt(),
            new NotificationDetailDto.Target(NotificationDetailDto.TargetType.SALES_ORDER,order));
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public Unread nativeUnread(VerifiedActor actor,UUID tenant){
        requireNative(actor);
        UUID recipient=admit(actor,tenant);
        long count=jdbc.queryForObject("""
            SELECT count(*) FROM crm.evt_notification
            WHERE tenant_id=? AND recipient_id=? AND read_at IS NULL
            """,Long.class,tenant,recipient);
        actor.userId();
        return new Unread(count);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public Acknowledgement nativeMarkRead(VerifiedActor actor,UUID tenant,UUID id){
        requireNative(actor);
        // Self invocation deliberately joins the existing Native transaction.
        if(!markRead(actor,tenant,id))throw new SecurityException("EVT_INBOX_DENIED");
        return new Acknowledgement(id,true);
    }

    private static void requireNative(VerifiedActor actor){
        if(actor==null||!actor.isNativeSession())throw new SecurityException("EVT_NATIVE_REQUIRED");
    }

    private static Item map(java.sql.ResultSet rs) throws java.sql.SQLException{
        var read=rs.getTimestamp(7);
        return new Item(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getLong(3),
            rs.getObject(4,UUID.class),rs.getString(5),rs.getTimestamp(6).toInstant(),
            read==null?null:read.toInstant());
    }

    private UUID admit(VerifiedActor actor,UUID tenant){
        if(actor==null || tenant==null)throw new SecurityException("EVT_INBOX_DENIED");
        UUID id=actor.userId();
        authorization.requireForCommand(id,tenant,DomainPermission.EVT_INBOX_READ);
        authorization.requireForCommand(id,tenant,DomainPermission.SALES_ORDER_READ);
        actor.userId();
        return id;
    }
}
