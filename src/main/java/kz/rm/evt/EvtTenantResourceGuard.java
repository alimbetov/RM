package kz.rm.evt;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

/** Shared tenant row, adapted from RM FX budget guard. Not an IAM permit. */
@Component
class EvtTenantResourceGuard {
    record Limits(int maxOutstanding,int maxLiveLeases){}
    private final JdbcTemplate jdbc;
    EvtTenantResourceGuard(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @Transactional(propagation=Propagation.MANDATORY)
    public Limits lock(UUID tenant){
        jdbc.update("INSERT INTO crm.evt_tenant_resource_budget(tenant_id) VALUES(?) ON CONFLICT(tenant_id) DO NOTHING",tenant);
        return jdbc.queryForObject("""
            SELECT max_outstanding,max_live_leases FROM crm.evt_tenant_resource_budget WHERE tenant_id=? FOR UPDATE
            """,(rs,n)->new Limits(rs.getInt(1),rs.getInt(2)),tenant);
    }
    long outstanding(UUID tenant){
        return jdbc.queryForObject("""
            SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=? AND state IN ('PENDING','LEASED')
            """,Long.class,tenant);
    }
    long liveLeases(UUID tenant){
        return jdbc.queryForObject("""
            SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=? AND state='LEASED' AND leased_until>clock_timestamp()
            """,Long.class,tenant);
    }
}
