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

    @Transactional(readOnly = true)
    public TenantKeyEntity.Slot active(UUID tenantId) {
        return repository.findById(tenantId).orElseThrow(() ->
                new IllegalStateException("Tenant key not provisioned")).active();
    }

    @Transactional(readOnly = true)
    public TenantKeyEntity.Slot forDecrypt(UUID tenantId, long generation) {
        var slot = repository.findById(tenantId).orElseThrow(() ->
                new IllegalStateException("Tenant key not provisioned")).forGeneration(generation);
        if (slot.status() != KeyStatus.ACTIVE && slot.status() != KeyStatus.DECRYPT_ONLY) {
            throw new IllegalStateException("Generation is not available for normal decryption");
        }
        return slot;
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
