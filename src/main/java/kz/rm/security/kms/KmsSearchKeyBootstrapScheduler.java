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

/**
 * Optional internal bounded backfill. The KMS row lock and search key PK
 * make bootstrap idempotent across instances. It does not promote or revoke
 * a DEK and is not the future rotation scheduler. Lazy bootstrap remains
 * available in the ordinary authorized personnel lookup transaction.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix="rm.kms.search-key-bootstrap",name="enabled",havingValue="true")
class KmsSearchKeyBootstrapScheduler {
    private static final Logger log=LoggerFactory.getLogger(KmsSearchKeyBootstrapScheduler.class);
    private final JdbcTemplate jdbc;
    private final TenantKeyService keys;
    private final int batchSize;
    private UUID cursor;

    KmsSearchKeyBootstrapScheduler(JdbcTemplate jdbc,TenantKeyService keys,
            @Value("${rm.kms.search-key-bootstrap.batch-size:25}") int batchSize){
        if(batchSize<1||batchSize>100)throw new IllegalArgumentException("KMS bootstrap batch size must be 1..100");
        this.jdbc=jdbc;this.keys=keys;this.batchSize=batchSize;
    }

    @Scheduled(fixedDelayString="${rm.kms.search-key-bootstrap.interval-ms:300000}",
               initialDelayString="${rm.kms.search-key-bootstrap.initial-delay-ms:30000}")
    public synchronized void tick(){
        String sql="""
            SELECT k.tenant_id FROM security.kms_tenant_key k
            WHERE EXISTS (SELECT 1 FROM iam_pii.tenant_employee_profile p WHERE p.tenant_id=k.tenant_id)
              AND NOT EXISTS (SELECT 1 FROM security.kms_tenant_search_key s
                    WHERE s.tenant_id=k.tenant_id AND s.purpose='PERSONNEL')
            """;
        var tenants=cursor==null
            ?jdbc.query(sql+" ORDER BY k.tenant_id LIMIT ?",(rs,i)->rs.getObject(1,UUID.class),batchSize)
            :jdbc.query(sql+" AND k.tenant_id>? ORDER BY k.tenant_id LIMIT ?",
                (rs,i)->rs.getObject(1,UUID.class),cursor,batchSize);
        for(UUID tenant:tenants){
            try{keys.personnelSearchKey(tenant);}
            catch(RuntimeException failure){
                log.warn("KMS search key bootstrap failed tenant={} type={}",tenant,failure.getClass().getSimpleName());
            }finally{cursor=tenant;}
        }
        if(tenants.size()<batchSize)cursor=null;
    }
}
