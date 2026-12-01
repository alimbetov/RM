package kz.rm.security.kms;

import org.springframework.stereotype.Service;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Internal promotion primitive. No HTTP adapter or business permission.
 * The production scheduler remains gated until all writers, migrations and
 * external publication paths are qualified. One transition and its audit
 * receipt commit in the same fenced database transaction.
 */
@Service
class KmsKeyPromotionService {
    private final KmsFencedJobService fenced;
    private final KeyWrappingService wrapping;
    private final TenantKeyService keys;
    KmsKeyPromotionService(KmsFencedJobService fenced,KeyWrappingService wrapping,TenantKeyService keys){
        this.fenced=fenced;this.wrapping=wrapping;this.keys=keys;
    }
    enum Outcome { BUSY, NO_READY, NOT_DUE, PREVIOUS_GENERATION_RETAINED, PROMOTED }
    private record Slot(String name,Long generation,String state,String root,byte[] wrapped){}
    private record Registry(String active,String ready,long next,Instant rotateAfter,
                            Instant dbNow,List<Slot> slots){
        Slot slot(String name){
            return slots.stream().filter(s->s.name().equals(name)).findFirst()
                .orElseThrow(()->new IllegalStateException("KMS invalid slot pointer"));
        }
    }

    /**
     * Intended for a standalone maintenance worker only. Never suspend a
     * business transaction that might already own the KMS row lock.
     */
    Outcome promoteDue(UUID tenant){
        if(tenant==null)throw new IllegalArgumentException("Tenant required");
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("KMS promotion requires standalone maintenance");
        var lease=fenced.acquire(tenant,Duration.ofMinutes(1));
        if(lease==null)return Outcome.BUSY;
        try{
            return fenced.executeFenced(lease,jdbc->{
                Registry state=jdbc.query("""
                    SELECT active_slot,ready_slot,next_generation,rotate_after,CURRENT_TIMESTAMP,
                        generation_a,status_a,wrapping_key_id_a,key_a,
                        generation_b,status_b,wrapping_key_id_b,key_b,
                        generation_c,status_c,wrapping_key_id_c,key_c
                    FROM security.kms_tenant_key WHERE tenant_id=?
                    """,rs->rs.next()?new Registry(rs.getString(1),rs.getString(2),rs.getLong(3),
                    rs.getTimestamp(4).toInstant(),rs.getTimestamp(5).toInstant(),
                    List.of(readSlot(rs,"A",6),readSlot(rs,"B",10),readSlot(rs,"C",14))):null,tenant);
                if(state==null)throw new IllegalStateException("KMS tenant unavailable");
                if(state.ready()==null)return Outcome.NO_READY;
                if(state.rotateAfter().isAfter(state.dbNow()))return Outcome.NOT_DUE;
                if(state.slots().stream().anyMatch(s->"DECRYPT_ONLY".equals(s.state())))
                    return Outcome.PREVIOUS_GENERATION_RETAINED;
                var old=state.slot(state.active());
                var next=state.slot(state.ready());
                if(!"ACTIVE".equals(old.state())||!"READY".equals(next.state())||
                    old.generation()==null||next.generation()==null||
                    old.generation()>=next.generation()||
                    next.generation()!=state.next()-1||
                    !old.root().equals("root-v1")||!next.root().equals("root-v1"))
                    throw new IllegalStateException("KMS promotion state invalid");
                // Verify both envelopes; do not strand old ciphertext. A missing
                // independent search key is bootstrapped only from admitted G1.
                wrapping.unwrap(tenant,old.generation(),old.wrapped());
                wrapping.unwrap(tenant,next.generation(),next.wrapped());
                keys.personnelSearchKey(tenant);
                String oldSuffix=suffix(old.name()),newSuffix=suffix(next.name());
                // Both statuses/pointers change in a single SQL statement so
                // the existing exactly-one-ACTIVE constraint always holds.
                String sql="UPDATE security.kms_tenant_key SET status_"+oldSuffix+
                    "='DECRYPT_ONLY',status_"+newSuffix+"='ACTIVE',active_slot=?,ready_slot=NULL,"+
                    "rotate_after=?,updated_at=?,row_version=row_version+1 "+
                    "WHERE tenant_id=? AND active_slot=? AND ready_slot=? "+
                    "AND generation_"+oldSuffix+"=? AND generation_"+newSuffix+"=? "+
                    "AND status_"+oldSuffix+"='ACTIVE' AND status_"+newSuffix+"='READY' "+
                    "AND job_fence_token=?";
                Timestamp now=Timestamp.from(state.dbNow());
                int changed=jdbc.update(sql,next.name(),
                    Timestamp.from(state.dbNow().plus(Duration.ofDays(90))),now,tenant,
                    old.name(),next.name(),old.generation(),next.generation(),lease.fencingToken());
                if(changed!=1)throw new IllegalStateException("KMS promotion state conflict");
                jdbc.update("""
                    INSERT INTO security.kms_key_promotion_event
                        (tenant_id,from_generation,to_generation,fence_token,promoted_at)
                    VALUES (?,?,?,?,?)
                    """,tenant,old.generation(),next.generation(),lease.fencingToken(),now);
                return Outcome.PROMOTED;
            });
        }finally{fenced.release(lease);}
    }

    private static Slot readSlot(java.sql.ResultSet rs,String name,int offset)throws java.sql.SQLException{
        return new Slot(name,rs.getObject(offset,Long.class),rs.getString(offset+1),
            rs.getString(offset+2),rs.getBytes(offset+3));
    }
    private static String suffix(String name){
        return switch(name){case "A"->"a";case "B"->"b";case "C"->"c";
            default->throw new IllegalStateException("KMS invalid slot name");};
    }
}
