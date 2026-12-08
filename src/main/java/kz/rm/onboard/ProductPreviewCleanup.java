package kz.rm.onboard;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Dormant, bounded technical cleanup; no owner fences or receipt deletion.
 * Remove expired leaf validation roots first, then unreferenced contexts.
 * SKIP LOCKED leaves an admitted apply/cancel/revise transaction alone.
 */
final class ProductPreviewCleanup {
    record Result(int validations,int contexts){}
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    ProductPreviewCleanup(JdbcTemplate jdbc,PlatformTransactionManager manager){
        this.jdbc=java.util.Objects.requireNonNull(jdbc);
        tx=new TransactionTemplate(java.util.Objects.requireNonNull(manager));
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(15);
    }
    Result purge(int limit){
        if(limit<1||limit>100||TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalArgumentException("PREVIEW_CLEANUP_BOUNDARY");
        return java.util.Objects.requireNonNull(tx.execute(status->{
            jdbc.execute("SET LOCAL lock_timeout = '2s'");
            jdbc.execute("SET LOCAL statement_timeout = '10s'");
            int validations=jdbc.update("""
                WITH expired AS (
                  SELECT v.id FROM crm.onboard_validation_r1b v
                  WHERE v.expires_at<=clock_timestamp()
                  AND NOT EXISTS(SELECT 1 FROM crm.onboard_validation_r1b c
                      WHERE c.tenant_id=v.tenant_id AND c.actor_id=v.actor_id AND c.parent_id=v.id)
                  ORDER BY v.expires_at,v.id LIMIT ? FOR UPDATE OF v SKIP LOCKED
                )
                DELETE FROM crm.onboard_validation_r1b v USING expired e WHERE v.id=e.id
                """,limit);
            int contexts=jdbc.update("""
                WITH expired AS (
                  SELECT c.id FROM crm.onboard_template_context_r1b c
                  WHERE c.expires_at<=clock_timestamp()
                  AND NOT EXISTS(SELECT 1 FROM crm.onboard_validation_r1b v
                      WHERE v.tenant_id=c.tenant_id AND v.actor_id=c.actor_id AND v.context_id=c.id)
                  ORDER BY c.expires_at,c.id LIMIT ? FOR UPDATE OF c SKIP LOCKED
                )
                DELETE FROM crm.onboard_template_context_r1b c USING expired e WHERE c.id=e.id
                """,limit);
            return new Result(validations,contexts);
        }));
    }
}
