package kz.rm.security.kms;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Bounded tenant maintenance. H2 is not a supported maintenance runtime. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix="rm.kms.rotation-prepare",name="enabled",havingValue="true")
class KmsRotationPreparationScheduler {
    private static final Logger log=LoggerFactory.getLogger(KmsRotationPreparationScheduler.class);
    private final JdbcTemplate jdbc;
    private final KmsRotationPreparationService preparation;
    private final int batchSize;
    private final KmsRotationLifecycleService lifecycle;
    private final boolean fullCycle;
    private final boolean postgres;
    private UUID cursor;

    KmsRotationPreparationScheduler(JdbcTemplate jdbc,KmsRotationPreparationService preparation,KmsRotationLifecycleService lifecycle,
        @Value("${rm.kms.rotation.enabled:false}") boolean rotationEnabled,
        @Value("${rm.kms.migration.enabled:false}") boolean migrationEnabled,
        @Value("${rm.kms.rotation-prepare.batch-size:10}") int batchSize){
        if(batchSize<1||batchSize>25)throw new IllegalArgumentException("KMS preparation batch size must be 1..25");
        this.jdbc=jdbc;this.preparation=preparation;this.batchSize=batchSize;
        this.lifecycle=lifecycle;this.fullCycle=rotationEnabled&&migrationEnabled;
        this.postgres="PostgreSQL".equals(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>)
            c->c.getMetaData().getDatabaseProductName()));
    }

    @Scheduled(fixedDelayString="${rm.kms.rotation-prepare.interval-ms:300000}",
        initialDelayString="${rm.kms.rotation-prepare.initial-delay-ms:60000}")
    public synchronized void tick(){
        if(fullCycle&&!postgres)return;
        String sql=fullCycle?"""
            SELECT tenant_id FROM security.kms_tenant_key
            WHERE (rotate_after<=CURRENT_TIMESTAMP OR status_a='DECRYPT_ONLY' OR status_b='DECRYPT_ONLY' OR status_c='DECRYPT_ONLY')
            """:"""
            SELECT tenant_id FROM security.kms_tenant_key
            WHERE ready_slot IS NULL AND rotate_after<=CURRENT_TIMESTAMP
              AND (status_a='EMPTY' OR status_b='EMPTY' OR status_c='EMPTY')
            """;
        var tenants=cursor==null
            ?jdbc.query(sql+" ORDER BY tenant_id LIMIT ?",(rs,i)->rs.getObject(1,UUID.class),batchSize)
            :jdbc.query(sql+" AND tenant_id>? ORDER BY tenant_id LIMIT ?",
                (rs,i)->rs.getObject(1,UUID.class),cursor,batchSize);
        for(UUID tenant:tenants){
            try{if(fullCycle)lifecycle.advanceMaintenance(tenant);else preparation.prepareDue(tenant);}
            catch(RuntimeException e){log.warn("KMS maintenance failed tenant={} type={}",tenant,e.getClass().getSimpleName());}
            finally{cursor=tenant;}
        }
        if(tenants.size()<batchSize)cursor=null;
    }
}
