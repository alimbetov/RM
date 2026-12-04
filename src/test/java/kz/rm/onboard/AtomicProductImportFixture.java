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
}
