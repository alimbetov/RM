package kz.rm.security.kms;

import java.util.UUID;
import org.springframework.stereotype.Service;

/** One bounded internal tick. Durable READY state is the recovery checkpoint.
 * Not yet wired to a production scheduler: promotion must remain blocked
 * until whole-system migration and writer coverage are qualified. */
@Service
class KmsRotationLifecycleService {
    private final KmsRotationPreparationService preparation;
    private final KmsKeyPromotionService promotion;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final KmsRelationalReencryptionService migration;
    private final KmsKeyArchivalService archival;
    KmsRotationLifecycleService(KmsRotationPreparationService preparation,KmsKeyPromotionService promotion,
        org.springframework.jdbc.core.JdbcTemplate jdbc,KmsRelationalReencryptionService migration,KmsKeyArchivalService archival){
        this.preparation=preparation;this.promotion=promotion;this.jdbc=jdbc;this.migration=migration;this.archival=archival;
    }
    private record Generations(long active,Long previous){}
    record Maintenance(Tick rotation,int migrated,KmsKeyArchivalService.Outcome archival){}
    /** Resume from persisted generations, at most one bounded batch per field.
     * Hints are revalidated by each existing fenced service before any writes. */
    Maintenance advanceMaintenance(UUID tenant){
        if(tenant==null||org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalArgumentException("Standalone tenant maintenance required");
        if(!"PostgreSQL".equals(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>)
            c->c.getMetaData().getDatabaseProductName())))throw new IllegalStateException("PostgreSQL maintenance required");
        Generations state=jdbc.query("""
            SELECT CASE active_slot WHEN 'A' THEN generation_a WHEN 'B' THEN generation_b ELSE generation_c END,
                   CASE WHEN status_a='DECRYPT_ONLY' THEN generation_a
                        WHEN status_b='DECRYPT_ONLY' THEN generation_b
                        WHEN status_c='DECRYPT_ONLY' THEN generation_c END
              FROM security.kms_tenant_key WHERE tenant_id=?
            """,rs->rs.next()?new Generations(rs.getLong(1),rs.getObject(2,Long.class)):null,tenant);
        if(state==null)throw new IllegalStateException("KMS tenant unavailable");
        if(state.previous()==null)return new Maintenance(advanceDue(tenant),0,null);
        int migrated=0;
        for(var field:KmsRelationalReencryptionService.Field.values()){
            var result=migration.migrate(tenant,field,state.previous(),state.active(),100);
            migrated+=result.migrated();
            if(result.state()==KmsRelationalReencryptionService.State.BUSY)
                return new Maintenance(null,migrated,KmsKeyArchivalService.Outcome.BUSY);
        }
        // Do not interpret an empty batch as proof. Archival independently
        // verifies all admitted relational references under its exclusive fence.
        return new Maintenance(null,migrated,migrated==0?archival.archiveDrained(tenant):null);
    }
    record Tick(KmsRotationPreparationService.Outcome preparation,KmsKeyPromotionService.Outcome promotion){}
    Tick advanceDue(UUID tenant){
        if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("KMS lifecycle requires standalone maintenance");
        var result=preparation.prepareDue(tenant);
        var promoted=switch(result){
            case PREPARED, ALREADY_READY -> promotion.promoteDue(tenant);
            default -> null;
        };
        return new Tick(result,promoted);
    }
}
