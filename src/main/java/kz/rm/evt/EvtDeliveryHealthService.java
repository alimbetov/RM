package kz.rm.evt;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.UUID;

/** Tenant-authorized operational counters, adapted from Collectra
 * DeliveryHealthSnapshotService. No payload, user IDs or automatic action. */
@Service
@Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED,timeout=15)
class EvtDeliveryHealthService {
    record Snapshot(Instant observedAt,long pending,long due,long liveLeases,long expiredLeases,
                    long simulated,long dead,long unknown,long oldestPendingSeconds,
                    long oldestDueSeconds,long expiredOldestSeconds,long attempts,long retryableAttempts,
                    long candidates,long appliedReceipts,long rejectedReceipts,long notifications,long unread,
                    int maxOutstanding,int maxLiveLeases,int maxDiscoveryPerMinute,int discoveryUsed){}
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    EvtDeliveryHealthService(JdbcTemplate jdbc,TenantAuthorization authorization){
        this.jdbc=jdbc;this.authorization=authorization;
    }
    public Snapshot snapshot(VerifiedActor actor,UUID tenant){
        if(actor==null||tenant==null)throw new SecurityException("EVT_OBSERVE_DENIED");
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.EVT_OBSERVE);
        var result=jdbc.queryForObject("""
            WITH clock AS (SELECT statement_timestamp() AS ts),
            q AS (
              SELECT count(*) FILTER(WHERE state='PENDING') pending,
                     count(*) FILTER(WHERE state='PENDING' AND next_attempt_at<=ts) due,
                     count(*) FILTER(WHERE state='LEASED' AND leased_until>ts) live,
                     count(*) FILTER(WHERE state='LEASED' AND leased_until<=ts) expired,
                     count(*) FILTER(WHERE state='SIMULATED') simulated,
                     count(*) FILTER(WHERE state='DEAD') dead,
                     count(*) FILTER(WHERE state='UNKNOWN') unknown,
                     coalesce(floor(extract(epoch FROM (max(ts)-min(created_at) FILTER(WHERE state='PENDING')))),0)::bigint oldest,
                     coalesce(floor(extract(epoch FROM (max(ts)-min(next_attempt_at) FILTER(WHERE state='PENDING' AND next_attempt_at<=ts)))),0)::bigint oldest_due,
                     coalesce(floor(extract(epoch FROM (max(ts)-min(leased_until) FILTER(WHERE state='LEASED' AND leased_until<=ts)))),0)::bigint oldest_expired
              FROM crm.evt_delivery_intent CROSS JOIN clock WHERE tenant_id=?
            ), attempts AS (
              SELECT count(*) total,count(*) FILTER(WHERE result='RETRYABLE') retries
              FROM crm.evt_delivery_attempt WHERE tenant_id=?
            ), receipts AS (
              SELECT count(*) FILTER(WHERE disposition='APPLIED') applied,
                     count(*) FILTER(WHERE disposition='REJECTED') rejected
              FROM crm.int_fact_consumer_receipt WHERE tenant_id=? AND consumer_code='evt:placed:qualification:v1'
            ), inbox AS (
              SELECT count(*) total,count(*) FILTER(WHERE read_at IS NULL) unread
              FROM crm.evt_notification WHERE tenant_id=?
            )
            SELECT ts,pending,due,live,expired,simulated,dead,unknown,greatest(oldest,0),
              greatest(oldest_due,0),greatest(oldest_expired,0),attempts.total,retries,
              (SELECT count(*) FROM crm.evt_event_candidate WHERE tenant_id=?),
              applied,rejected,inbox.total,unread,
              coalesce(b.max_outstanding,1000),coalesce(b.max_live_leases,16),coalesce(b.max_discovery_per_minute,60),
              CASE WHEN b.discovery_window>=date_trunc('minute',ts) THEN b.discovery_count ELSE 0 END
            FROM clock CROSS JOIN q CROSS JOIN attempts CROSS JOIN receipts CROSS JOIN inbox
            LEFT JOIN crm.evt_tenant_resource_budget b ON b.tenant_id=?
            """,(rs,n)->new Snapshot(rs.getTimestamp(1).toInstant(),rs.getLong(2),rs.getLong(3),
                rs.getLong(4),rs.getLong(5),rs.getLong(6),rs.getLong(7),rs.getLong(8),rs.getLong(9),
                rs.getLong(10),rs.getLong(11),rs.getLong(12),rs.getLong(13),rs.getLong(14),
                rs.getLong(15),rs.getLong(16),rs.getLong(17),rs.getLong(18),rs.getInt(19),rs.getInt(20),
                rs.getInt(21),rs.getInt(22)),tenant,tenant,tenant,tenant,tenant,tenant);
        actor.userId();
        return result;
    }
}
