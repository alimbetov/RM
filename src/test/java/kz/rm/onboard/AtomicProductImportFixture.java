package kz.rm.onboard;

import kz.rm.iam.NativeSessionService;
import java.util.UUID;

/** Qualification-only failure injection after all business/receipt effects. */
public final class AtomicProductImportFixture {
    private AtomicProductImportFixture(){}
    public static void rollbackAfterEffects(AtomicProductImport importer,NativeSessionService sessions,
            String token,UUID tenant,AtomicProductImport.Confirmation confirmation){
        sessions.withActorReadCommitted(token,actor->{
            importer.execute(actor,tenant,confirmation);
            throw new IllegalStateException("IMPORT_TEST_ROLLBACK_AFTER_EFFECTS");
        });
    }

    public static ProductImportReceipt executeInOwningTransaction(AtomicProductImport importer,
            kz.rm.iam.VerifiedActor actor,UUID tenant,AtomicProductImport.Confirmation confirmation){
        return importer.execute(actor,tenant,confirmation);
    }
    public static ProductPreviewPlan.Preview copyWithExpiry(org.springframework.jdbc.core.JdbcTemplate jdbc,
            ProductPreviewPlan.Preview source,java.time.Instant created,java.time.Instant expires){
        var p=source.payload();
        return new ProductPreviewRepository(jdbc).insert(new ProductPreviewPlan.Payload(
            p.tenant(),p.actor(),p.contextId(),p.locale(),p.fileDigest(),p.settings(),p.lifecycle(),p.warehouseFence(),
            created,expires,p.rows(),p.issues(),p.truncated()),null);
    }
    public static int purge(org.springframework.jdbc.core.JdbcTemplate jdbc,
            org.springframework.transaction.PlatformTransactionManager manager,int limit){
        return new ProductPreviewCleanup(jdbc,manager).purge(limit).validations();
    }

}
