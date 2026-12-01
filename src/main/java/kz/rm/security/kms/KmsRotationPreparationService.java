package kz.rm.security.kms;

import org.springframework.stereotype.Service;
import java.time.Duration;
import java.util.UUID;

/** Internal automatic READY preparation only. Never promotes, destroys or
 * archives a key. The existing key row is the durable checkpoint. */
@Service
class KmsRotationPreparationService {
    private final KmsFencedJobService fenced;
    private final KeyWrappingService wrapping;
    private final TenantKeyService keys;
    KmsRotationPreparationService(KmsFencedJobService fenced,KeyWrappingService wrapping,TenantKeyService keys){
        this.fenced=fenced;this.wrapping=wrapping;this.keys=keys;
    }

    enum Outcome { BUSY, NOT_DUE, ALREADY_READY, NO_FREE_SLOT, PREPARED }
    private record State(String ready,String a,String b,String c,long next,boolean due){}
    Outcome prepareDue(UUID tenant){
        if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("KMS preparation requires standalone maintenance");
        var lease=fenced.acquire(tenant,Duration.ofMinutes(1));
        if(lease==null)return Outcome.BUSY;
        try{
            return fenced.executeFenced(lease,jdbc->{
                State state=jdbc.query("""
                    SELECT ready_slot,status_a,status_b,status_c,next_generation,
                        CASE WHEN rotate_after<=CURRENT_TIMESTAMP THEN TRUE ELSE FALSE END
                    FROM security.kms_tenant_key WHERE tenant_id=?
                    """,rs->rs.next()?new State(rs.getString(1),rs.getString(2),rs.getString(3),
                        rs.getString(4),rs.getLong(5),rs.getBoolean(6)):null,tenant);
                if(state==null)throw new IllegalStateException("KMS tenant unavailable");
                if(state.ready()!=null)return Outcome.ALREADY_READY;
                if(!state.due())return Outcome.NOT_DUE;
                // Preserve the legacy index key BEFORE any future generation promotion.
                // The nested REQUIRED search bootstrap joins this fenced transaction.
                keys.personnelSearchKey(tenant);
                String slot="EMPTY".equals(state.a())?"a":"EMPTY".equals(state.b())?"b":
                        "EMPTY".equals(state.c())?"c":null;
                if(slot==null)return Outcome.NO_FREE_SLOT;
                var dek=wrapping.generateTenantKey();
                byte[] wrapped=wrapping.wrap(tenant,state.next(),dek);
                if(!java.security.MessageDigest.isEqual(dek.getEncoded(),
                        wrapping.unwrap(tenant,state.next(),wrapped).getEncoded()))
                    throw new IllegalStateException("KMS prepared key verification failed");
                // Slot suffix selected exclusively from fixed internal constants.
                String sql="UPDATE security.kms_tenant_key SET key_"+slot+"=?,generation_"+slot+
                    "=?,wrapping_key_id_"+slot+"='root-v1',status_"+slot+"='READY',ready_slot=?,"+
                    "next_generation=?,row_version=row_version+1,updated_at=CURRENT_TIMESTAMP "+
                    "WHERE tenant_id=? AND ready_slot IS NULL AND next_generation=? AND status_"+slot+"='EMPTY'";
                int changed=jdbc.update(sql,wrapped,state.next(),slot.toUpperCase(java.util.Locale.ROOT),
                    Math.addExact(state.next(),1L),tenant,state.next());
                if(changed!=1)throw new IllegalStateException("KMS prepare state conflict");
                return Outcome.PREPARED;
            });
        }finally{fenced.release(lease);}
    }
}
