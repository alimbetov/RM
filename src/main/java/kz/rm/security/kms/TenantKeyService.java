package kz.rm.security.kms;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

/** Provisioning is idempotent across pods; rotation remains disabled. */
@Service
@RequiredArgsConstructor
public class TenantKeyService {
    private static final String ROOT_KEY_ID = "root-v1";
    private final TenantKeyRepository repository;
    private final KeyWrappingService wrapping;
    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager transactionManager;

    /**
     * Two contenders may generate different provisional keys; only the committed
     * winner's wrapped DEK persists. On PK conflict the losing transaction rolls
     * back and reads the winning row in a fresh transaction.
     *
     * This standalone operation uses REQUIRES_NEW; tenant onboarding must not
     * assume atomicity with a separate service's registration transaction.
     */
    public UUID provision(UUID tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId required");
        try {
            return inNewTransaction(() -> {
                if (repository.existsById(tenantId)) return tenantId;
                Long legacy = jdbc.queryForObject(
                        "select count(*) from security.tenant_key where tenant_id = ?",
                        Long.class, tenantId);
                if (legacy != null && legacy > 0) {
                    throw new IllegalStateException(
                            "Legacy tenant keys require an explicitly qualified migration");
                }
                var dek = wrapping.generateTenantKey();
                var wrapped = wrapping.wrap(tenantId, 1L, dek);
                repository.saveAndFlush(
                        TenantKeyEntity.first(tenantId, wrapped, ROOT_KEY_ID, Instant.now()));
                return tenantId;
            });
        } catch (DataIntegrityViolationException conflict) {
            // Never catch arbitrary failures as proof that provisioning succeeded.
            return inNewTransaction(() -> {
                if (!repository.existsById(tenantId)) throw conflict;
                return tenantId;
            });
        }
    }

    /** Join an authenticated organization setup transaction. No independent commit,
     * no success on constraint failure. The caller already holds the workspace
     * exclusive fence; standalone provisioning races fail closed and can retry.
     */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void provisionForSetup(kz.rm.iam.TenantAuthorization.Decision permit) {
        if(permit==null || !permit.validForCurrentTransaction()
                || permit.permission()!=kz.rm.iam.DomainPermission.TENANT_RBAC_MANAGE)
            throw new SecurityException("Tenant setup admission required");
        UUID tenant=permit.tenantId();
        UUID locked=jdbc.query("SELECT id FROM public.iam_workspace WHERE id=? AND kind='ORGANIZATION' AND status='ACTIVE' FOR UPDATE",
                rs->rs.next()?rs.getObject(1,UUID.class):null,tenant);
        if(locked==null)throw new SecurityException("Tenant setup unavailable");
        var existing=repository.findById(tenant);
        if(existing.isPresent()) {
            var slot=existing.get().active();
            if(!ROOT_KEY_ID.equals(slot.wrappingKeyId()))throw new IllegalStateException("Unknown root wrapping key");
            wrapping.unwrap(tenant,slot.generation(),slot.wrappedKey());
            return;
        }
        Long legacy=jdbc.queryForObject("SELECT count(*) FROM security.tenant_key WHERE tenant_id=?",Long.class,tenant);
        if(legacy!=null && legacy>0)throw new IllegalStateException("Legacy tenant key requires migration");
        var wrapped=wrapping.wrap(tenant,1L,wrapping.generateTenantKey());
        repository.saveAndFlush(TenantKeyEntity.first(tenant,wrapped,ROOT_KEY_ID,Instant.now()));
    }

    private UUID inNewTransaction(java.util.function.Supplier<UUID> callback) {
        var template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template.execute(status -> callback.get());
    }

    /** Read persisted slots directly rather than a possibly stale JPA entity.
     * Slot data is authoritative at statement time; this read is not a writer fence. */
    @Transactional(readOnly = true)
    public TenantKeyEntity.Slot active(UUID tenantId) {
        return readSlots(tenantId,"").active();
    }

    @Transactional(readOnly = true)
    public TenantKeyEntity.Slot forDecrypt(UUID tenantId, long generation) {
        var slot=readSlots(tenantId,"").forGeneration(generation);
        if(slot.status()!=KeyStatus.ACTIVE && slot.status()!=KeyStatus.DECRYPT_ONLY)
            throw new IllegalStateException("Generation is not available for normal decryption");
        return slot;
    }

    /** Bounded same-tenant registry snapshot; maintenance cannot change live
     * slots while a batch is decrypting. Only missing generations use archive. */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    java.util.Map<Long,TenantKeyEntity.Slot> fencedDecryptSlots(UUID tenant,java.util.Set<Long> generations){
        if(tenant==null||generations==null||generations.isEmpty()||generations.size()>400
                ||generations.stream().anyMatch(g->g==null||g<1))
            throw new IllegalArgumentException("Invalid decrypt generations");
        String db=jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>)
                c->c.getMetaData().getDatabaseProductName());
        if(db==null)throw new IllegalStateException("KMS database unavailable");
        var snapshot=readSlots(tenant,db.toLowerCase(java.util.Locale.ROOT).contains("postgresql")
                ?" FOR SHARE":" FOR UPDATE");
        var result=new java.util.HashMap<Long,TenantKeyEntity.Slot>();
        for(long generation:generations){
            TenantKeyEntity.Slot slot;
            try{slot=snapshot.forGeneration(generation);}
            catch(GenerationUnavailable absent){slot=archivedForDecrypt(tenant,generation);}
            if(slot.status()!=KeyStatus.ACTIVE&&slot.status()!=KeyStatus.DECRYPT_ONLY)
                throw new IllegalStateException("Generation is not available for normal decryption");
            result.put(generation,slot);
        }
        return java.util.Map.copyOf(result);
    }

    /**
     * Internal transaction-scoped writer admission. Join the caller's writable
     * transaction; standalone crypto calls own a short transaction. PostgreSQL
     * shared row locks allow concurrent encryption but exclude maintenance UPDATE.
     * Never suspend an outer transaction to obtain this fence.
     *
     * For external ciphertext publication, this only covers the crypto callback,
     * not a subsequent object-store write. Such publication needs its own gate.
     */
    <T> T withEncryptionKey(UUID tenantId,java.util.function.Function<TenantKeyEntity.Slot,T> operation) {
        if(operation==null)throw new IllegalArgumentException("Crypto operation required");
        var tx=new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        return tx.execute(status->{
            if(org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly())
                throw new IllegalStateException("Encryption requires a writable transaction");
            String db=jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>)
                    connection->connection.getMetaData().getDatabaseProductName());
            if(db==null)throw new IllegalStateException("KMS database unavailable");
            String lock=db.toLowerCase(java.util.Locale.ROOT).contains("postgresql")
                    ?" FOR SHARE":" FOR UPDATE";
            return operation.apply(readSlots(tenantId,lock).active());
        });
    }

    /** Distinguish a retired slot from invalid/revoked live state. */
    static final class GenerationUnavailable extends IllegalStateException {
        GenerationUnavailable(){super("Key generation not available");}
    }

    /** Internal relational read recovery only. Archive rows never admit encryption. */
    @Transactional(readOnly=true)
    TenantKeyEntity.Slot archivedForDecrypt(UUID tenant,long generation){
        var archived=jdbc.query("""
            SELECT wrapped_key,wrapping_key_id FROM security.kms_tenant_key_archive
            WHERE tenant_id=? AND key_generation=?
            """,rs->rs.next()?new TenantKeyEntity.Slot(generation,KeyStatus.DECRYPT_ONLY,rs.getBytes(1),rs.getString(2)):null,
            tenant,generation);
        if(archived==null)throw new GenerationUnavailable();
        return archived;
    }

    private record PersistedSlots(String activeSlot,TenantKeyEntity.Slot a,TenantKeyEntity.Slot b,TenantKeyEntity.Slot c){
        TenantKeyEntity.Slot active(){
            var slot=switch(activeSlot){case "A"->a;case "B"->b;case "C"->c;
                default->throw new IllegalStateException("Invalid active slot");};
            if(slot.status()!=KeyStatus.ACTIVE||slot.generation()==null)
                throw new IllegalStateException("No valid ACTIVE key");
            return slot;
        }
        TenantKeyEntity.Slot forGeneration(long generation){
            if(generation<1)throw new IllegalArgumentException("Invalid key generation");
            for(var slot:java.util.List.of(a,b,c))
                if(Long.valueOf(generation).equals(slot.generation()))return slot;
            throw new GenerationUnavailable();
        }
    }

    private PersistedSlots readSlots(UUID tenantId,String lock){
        if(tenantId==null)throw new IllegalArgumentException("Tenant required");
        var result=jdbc.query("""
            SELECT active_slot,generation_a,status_a,key_a,wrapping_key_id_a,
                generation_b,status_b,key_b,wrapping_key_id_b,
                generation_c,status_c,key_c,wrapping_key_id_c
            FROM security.kms_tenant_key WHERE tenant_id=?
            """+lock,rs->rs.next()?new PersistedSlots(rs.getString(1),
                readSlot(rs,2),readSlot(rs,6),readSlot(rs,10)):null,tenantId);
        if(result==null)throw new IllegalStateException("Tenant key not provisioned");
        return result;
    }

    private static TenantKeyEntity.Slot readSlot(java.sql.ResultSet rs,int offset) throws java.sql.SQLException{
        return new TenantKeyEntity.Slot(rs.getObject(offset,Long.class),KeyStatus.valueOf(rs.getString(offset+1)),
                rs.getBytes(offset+2),rs.getString(offset+3));
    }

    private record SearchKeyRow(long generation,String wrappingKeyId,byte[] wrapped){}
    private record InitialDek(String slot,Long generation,String status,String wrappingKeyId,byte[] wrapped){}

    /**
     * Internal, idempotent bootstrap of the independent personnel search key.
     * Lock the existing KMS tenant row before checking or creating the search
     * key. No new transaction is opened behind a business transaction.
     * Preserve the exact legacy HMAC bytes; do not reindex personnel here.
     * Never synthesize a replacement if generation one is unavailable.
     */
    @Transactional
    javax.crypto.SecretKey personnelSearchKey(UUID tenantId) {
        if(tenantId==null)throw new IllegalArgumentException("Tenant required");
        InitialDek initial=jdbc.query("""
            SELECT active_slot,generation_a,status_a,wrapping_key_id_a,key_a
            FROM security.kms_tenant_key WHERE tenant_id=? FOR UPDATE
            """,rs->rs.next()?new InitialDek(rs.getString(1),rs.getObject(2,Long.class),
                rs.getString(3),rs.getString(4),rs.getBytes(5)):null,tenantId);
        if(initial==null)throw new IllegalStateException("Tenant key not provisioned");
        SearchKeyRow existing=jdbc.query("""
            SELECT key_generation,wrapping_key_id,wrapped_key FROM security.kms_tenant_search_key
            WHERE tenant_id=? AND purpose='PERSONNEL'
            """,rs->rs.next()?new SearchKeyRow(rs.getLong(1),rs.getString(2),rs.getBytes(3)):null,tenantId);
        if(existing!=null){
            if(existing.generation()!=1L||!ROOT_KEY_ID.equals(existing.wrappingKeyId()))
                throw new IllegalStateException("Personnel search key generation not admitted");
            return wrapping.unwrapPersonnelSearchKey(tenantId,existing.generation(),existing.wrapped());
        }
        if(!"A".equals(initial.slot())||!Long.valueOf(1L).equals(initial.generation())
                ||!"ACTIVE".equals(initial.status())||!ROOT_KEY_ID.equals(initial.wrappingKeyId()))
            throw new IllegalStateException("Personnel search key bootstrap requires original active generation");
        var dek=wrapping.unwrap(tenantId,1L,initial.wrapped());
        byte[] derived=null;
        try{
            var mac=javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(dek.getEncoded(),"HmacSHA256"));
            derived=mac.doFinal(("rm:iam:personnel:index-key:v1:"+tenantId)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var key=new javax.crypto.spec.SecretKeySpec(derived,"HmacSHA256");
            byte[] wrapped=wrapping.wrapPersonnelSearchKey(tenantId,1L,key);
            jdbc.update("""
                INSERT INTO security.kms_tenant_search_key
                  (tenant_id,purpose,key_generation,wrapping_key_id,wrapped_key,created_at)
                VALUES (?,'PERSONNEL',1,?,?,?)
                """,tenantId,ROOT_KEY_ID,wrapped,java.sql.Timestamp.from(Instant.now()));
            return key;
        }catch(java.security.GeneralSecurityException failure){
            throw new IllegalStateException("Personnel search key bootstrap failed",failure);
        }finally{
            if(derived!=null)java.util.Arrays.fill(derived,(byte)0);
        }
    }

    /** Fail closed until the distributed generation/epoch admission gate is tested. */
    public void rotate(UUID tenantId) {
        throw new UnsupportedOperationException(
                "Rotation requires distributed fencing and recovery qualification");
    }
}
