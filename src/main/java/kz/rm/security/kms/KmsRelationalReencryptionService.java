package kz.rm.security.kms;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Qualification-only, PostgreSQL relational migration. The ciphertext generation
 * itself is the durable progress marker; no offset or volatile cursor is trusted.
 * An empty batch is NOT reference/archival proof (malformed headers, external
 * files, unregistered fields and mixed binaries require independent qualification).
 */
@Service
class KmsRelationalReencryptionService {
    enum Field {
        CUSTOMER_NAME("crm_pii.customer_secret","customer_id","crm_customer","name"),
        CONTACT_NAME("crm_pii.contact_secret","contact_id","crm_contact","name"),
        CONTACT_EMAIL("crm_pii.contact_secret","contact_id","crm_contact","email"),
        CONTACT_PHONE("crm_pii.contact_secret","contact_id","crm_contact","phone"),
        EMPLOYEE_NUMBER("iam_pii.tenant_employee_profile","user_id","IAM_EMPLOYEE","employee_number"),
        EMPLOYEE_LAST("iam_pii.tenant_employee_profile","user_id","IAM_EMPLOYEE","last_name"),
        EMPLOYEE_FIRST("iam_pii.tenant_employee_profile","user_id","IAM_EMPLOYEE","first_name"),
        EMPLOYEE_MIDDLE("iam_pii.tenant_employee_profile","user_id","IAM_EMPLOYEE","middle_name");

        final String table,id,entity,field,column;
        Field(String table,String id,String entity,String field) {
            this.table=table;this.id=id;this.entity=entity;this.field=field;
            this.column=field+"_envelope";
        }
    }
    enum State { BUSY, BATCH_COMMITTED, NO_MATCHING_ROWS }
    record Result(State state,int migrated) {}
    private record Row(UUID id,byte[] bytes) {}
    private final JdbcTemplate jdbc;
    private final KmsFencedJobService fenced;
    private final TenantKeyService keys;
    private final TenantCryptoService crypto;

    KmsRelationalReencryptionService(JdbcTemplate jdbc,KmsFencedJobService fenced,
                                    TenantKeyService keys,TenantCryptoService crypto) {
        this.jdbc=jdbc;this.fenced=fenced;this.keys=keys;this.crypto=crypto;
    }

    Result migrate(UUID tenant,Field field,long from,long to,int limit) {
        if(tenant==null||field==null||from<1||to<=from||limit<1||limit>100)
            throw new IllegalArgumentException("Invalid KMS migration request");
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("KMS migration requires standalone maintenance");
        String db=jdbc.execute((ConnectionCallback<String>) c->c.getMetaData().getDatabaseProductName());
        if(!"PostgreSQL".equals(db))
            throw new IllegalStateException("KMS relational migration requires PostgreSQL");
        var lease=fenced.acquire(tenant,Duration.ofMinutes(1));
        if(lease==null)return new Result(State.BUSY,0);
        try {
            return fenced.executeFenced(lease,sql->{
                if(keys.active(tenant).generation()!=to||
                    keys.forDecrypt(tenant,from).status()!=KeyStatus.DECRYPT_ONLY)
                    throw new IllegalStateException("KMS migration generation mismatch");
                // RMK1, format 1, generation. The fixed enum is the only source
                // of SQL identifiers; all tenant/data inputs are bound.
                byte[] prefix=ByteBuffer.allocate(16).putInt(0x524D4B31).putInt(1).putLong(from).array();
                // Maintenance holds KMS before data locks, whereas some business
                // paths do the reverse. NOWAIT aborts instead of waiting on them.
                var rows=sql.query("SELECT "+field.id+","+field.column+" FROM "+field.table+
                    " WHERE tenant_id=? AND substring("+field.column+" from 1 for 16)=?"+
                    " ORDER BY "+field.id+" LIMIT ? FOR UPDATE NOWAIT",
                    (rs,i)->new Row(rs.getObject(1,UUID.class),rs.getBytes(2)),tenant,prefix,limit);
                for(var row:rows) {
                    var context=new CryptoContext(tenant,field.entity,row.id(),field.field);
                    var old=EncryptedValueCodec.decode(row.bytes());
                    if(old.keyGeneration()!=from)throw new IllegalStateException("KMS source generation mismatch");
                    var next=crypto.encrypt(context,crypto.decrypt(context,old));
                    if(next.keyGeneration()!=to)throw new IllegalStateException("KMS target generation mismatch");
                    byte[] encoded=EncryptedValueCodec.encode(next);
                    int changed=sql.update("UPDATE "+field.table+" SET "+field.column+
                        "=? WHERE tenant_id=? AND "+field.id+"=? AND "+field.column+"=?",
                        encoded,tenant,row.id(),row.bytes());
                    if(changed!=1)throw new IllegalStateException("KMS ciphertext CAS conflict");
                }
                return new Result(rows.isEmpty()?State.NO_MATCHING_ROWS:State.BATCH_COMMITTED,rows.size());
            });
        } finally { fenced.release(lease); }
    }
}
