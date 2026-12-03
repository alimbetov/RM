package kz.rm.security.kms;

import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Archive only a drained previous generation, using the existing registry and fence. */
@Service
class KmsKeyArchivalService {
    private final KmsFencedJobService fenced;
    private final TenantKeyService keys;
    private final KeyWrappingService wrapping;
    private final TenantCryptoService crypto;
    KmsKeyArchivalService(KmsFencedJobService fenced,TenantKeyService keys,KeyWrappingService wrapping,TenantCryptoService crypto){
        this.fenced=fenced;this.keys=keys;this.wrapping=wrapping;this.crypto=crypto;
    }
    enum Outcome { BUSY, NO_PREVIOUS, REFERENCES_REMAIN, ARCHIVED }
    private record Previous(String slot,long generation,byte[] wrapped,String root){}
    Outcome archiveDrained(UUID tenant){
        if(tenant==null||TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalArgumentException("Standalone tenant maintenance required");
        var lease=fenced.acquire(tenant,Duration.ofMinutes(1));
        if(lease==null)return Outcome.BUSY;
        try{return fenced.executeFenced(lease,jdbc->{
            var previous=jdbc.query("""
                SELECT generation_a,status_a,key_a,wrapping_key_id_a,
                       generation_b,status_b,key_b,wrapping_key_id_b,
                       generation_c,status_c,key_c,wrapping_key_id_c
                FROM security.kms_tenant_key WHERE tenant_id=?
                """,rs->{
                    if(!rs.next())throw new IllegalStateException("KMS tenant unavailable");
                    for(int i=0;i<3;i++){
                        int c=1+4*i;
                        if("DECRYPT_ONLY".equals(rs.getString(c+1)))
                            return new Previous(java.util.List.of("a","b","c").get(i),rs.getLong(c),rs.getBytes(c+2),rs.getString(c+3));
                    }
                    return null;
                },tenant);
            if(previous==null)return Outcome.NO_PREVIOUS;
            long active=keys.active(tenant).generation();
            keys.personnelSearchKey(tenant);
            // Filename metadata was never admitted to the relational migration.
            // Unknown legacy structured envelopes must block archival.
            if(jdbc.queryForObject("SELECT count(*) FROM crm.file_object WHERE tenant_id=? AND original_name_envelope IS NOT NULL",Long.class,tenant)!=0)
                return Outcome.REFERENCES_REMAIN;
            for(var field:KmsRelationalReencryptionService.Field.values()){
                // Stream a bounded page at a time under the existing exclusive key
                // fence. All admitted encryption writers hold the same row lock.
                UUID cursor=null;
                while(true){
                    String sql="SELECT "+field.id+","+field.column+" FROM "+field.table+
                        " WHERE tenant_id=? AND "+field.column+" IS NOT NULL"+
                        (cursor==null?"":" AND "+field.id+">?")+" ORDER BY "+field.id+" LIMIT 100";
                    var rows=jdbc.query(sql,(rs,n)->new java.util.AbstractMap.SimpleImmutableEntry<>(rs.getObject(1,UUID.class),rs.getBytes(2)),
                        cursor==null?new Object[]{tenant}:new Object[]{tenant,cursor});
                    for(var row:rows){
                        EncryptedValue value;
                        try{value=EncryptedValueCodec.decode(row.getValue());}
                        catch(IllegalArgumentException malformed){return Outcome.REFERENCES_REMAIN;}
                        if(value.keyGeneration()!=active)return Outcome.REFERENCES_REMAIN;
                        // Authenticate the generation, not just the untrusted prefix.
                        crypto.decrypt(new CryptoContext(tenant,field.entity,row.getKey(),field.field),value);
                        cursor=row.getKey();
                    }
                    if(rows.size()<100)break;
                }
            }
            if(!"root-v1".equals(previous.root()))throw new IllegalStateException("Unknown wrapping key");
            wrapping.unwrap(tenant,previous.generation(),previous.wrapped());
            jdbc.update("""
                INSERT INTO security.kms_tenant_key_archive(tenant_id,key_generation,wrapped_key,wrapping_key_id,archived_at)
                VALUES (?,?,?,?,CURRENT_TIMESTAMP)
                """,tenant,previous.generation(),previous.wrapped(),previous.root());
            String slot=previous.slot();
            int changed=jdbc.update("UPDATE security.kms_tenant_key SET status_"+slot+"='EMPTY',key_"+slot+
                "=NULL,generation_"+slot+"=NULL,wrapping_key_id_"+slot+"=NULL,remaining_"+slot+
                "=0,migrated_"+slot+"=0,last_scan_"+slot+"=NULL,row_version=row_version+1,updated_at=CURRENT_TIMESTAMP"+
                " WHERE tenant_id=? AND status_"+slot+"='DECRYPT_ONLY' AND generation_"+slot+"=? AND job_fence_token=?",
                tenant,previous.generation(),lease.fencingToken());
            if(changed!=1)throw new IllegalStateException("KMS archival conflict");
            return Outcome.ARCHIVED;
        });}finally{fenced.release(lease);}
    }
}
