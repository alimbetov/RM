package kz.rm.security.kms;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@TestPropertySource(properties="RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
class KmsKeyPromotionQualificationTest {
    @Autowired TenantKeyService keys;
    @Autowired KeyWrappingService wrapping;
    @Autowired TenantCryptoService crypto;
    @Autowired KmsRotationPreparationService prepare;
    @Autowired KmsKeyPromotionService promotion;
    @Autowired KmsRotationLifecycleService lifecycle;
    @Autowired KmsFencedJobService fenced;
    @Autowired JdbcTemplate jdbc;
    @Autowired KmsRelationalReencryptionService migration;
    @Autowired KmsKeyArchivalService archival;
    @Autowired PlatformTransactionManager transactions;

    private UUID due(){
        UUID tenant=UUID.randomUUID();keys.provision(tenant);makeDue(tenant);return tenant;
    }
    private void makeDue(UUID tenant){
        jdbc.update("UPDATE security.kms_tenant_key SET rotate_after=? WHERE tenant_id=?",
            java.sql.Timestamp.from(Instant.now().minusSeconds(120)),tenant);
    }
    private int events(UUID tenant){
        return jdbc.queryForObject("SELECT count(*) FROM security.kms_key_promotion_event WHERE tenant_id=?",
            Integer.class,tenant);
    }

    @Test void atomicPromotionPreservesTextFileSearchAndRestartReadability()throws Exception{
        UUID tenant=due();
        var context=new CryptoContext(tenant,"IAM_EMPLOYEE",UUID.randomUUID(),"first_name");
        var old=crypto.encrypt(context,"Synthetic original");
        byte[] index=crypto.personnelLookup(tenant,"name","synthetic");
        byte[] plain="Synthetic report".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var expected=new FileContentCryptoPort.Expected(tenant,UUID.randomUUID(),UUID.randomUUID(),
            FileContentCryptoPort.Format.PDF,plain.length,java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(plain)));
        var binary=new FileContentCryptoService(keys,wrapping);
        byte[] oldFile=binary.seal(expected,plain);
        assertThat(prepare.prepareDue(tenant)).isEqualTo(KmsRotationPreparationService.Outcome.PREPARED);
        // A reconstructed lifecycle service recovers the persisted READY slot.
        var restarted=new KmsRotationLifecycleService(prepare,promotion,jdbc,migration,archival);
        var result=restarted.advanceDue(tenant);
        assertThat(result.preparation()).isEqualTo(KmsRotationPreparationService.Outcome.ALREADY_READY);
        assertThat(result.promotion()).isEqualTo(KmsKeyPromotionService.Outcome.PROMOTED);
        assertThat(keys.active(tenant).generation()).isEqualTo(2L);
        assertThat(keys.forDecrypt(tenant,1).status()).isEqualTo(KeyStatus.DECRYPT_ONLY);
        var fresh=new TenantCryptoService(keys,wrapping);
        assertThat(fresh.decrypt(context,old)).isEqualTo("Synthetic original");
        assertThat(fresh.personnelLookup(tenant,"name","synthetic")).containsExactly(index);
        var newer=fresh.encrypt(context,"Synthetic new");
        assertThat(newer.keyGeneration()).isEqualTo(2L);
        assertThat(fresh.decrypt(context,newer)).isEqualTo("Synthetic new");
        assertThat(binary.open(expected,oldFile)).containsExactly(plain);
        byte[] newFile=binary.seal(expected,plain);
        assertThat(ReportFileEnvelopeV1.generation(expected,newFile)).isEqualTo(2L);
        assertThat(binary.open(expected,newFile)).containsExactly(plain);
        assertThat(events(tenant)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT from_generation FROM security.kms_key_promotion_event WHERE tenant_id=? AND to_generation=2
            """,Long.class,tenant)).isEqualTo(1L);
        assertThat(promotion.promoteDue(tenant)).isEqualTo(KmsKeyPromotionService.Outcome.NO_READY);
        assertThat(lifecycle.advanceDue(tenant).preparation()).isEqualTo(KmsRotationPreparationService.Outcome.NOT_DUE);
        assertThat(events(tenant)).isEqualTo(1);
    }

    @Test void nextPromotionCannotDiscardUnmigratedPreviousGeneration(){
        UUID tenant=due();
        assertThat(lifecycle.advanceDue(tenant).promotion()).isEqualTo(KmsKeyPromotionService.Outcome.PROMOTED);
        makeDue(tenant);
        assertThat(prepare.prepareDue(tenant)).isEqualTo(KmsRotationPreparationService.Outcome.PREPARED);
        assertThat(promotion.promoteDue(tenant)).isEqualTo(KmsKeyPromotionService.Outcome.PREVIOUS_GENERATION_RETAINED);
        assertThat(keys.active(tenant).generation()).isEqualTo(2L);
        assertThat(keys.forDecrypt(tenant,1).status()).isEqualTo(KeyStatus.DECRYPT_ONLY);
        assertThatThrownBy(()->keys.forDecrypt(tenant,3)).isInstanceOf(IllegalStateException.class);
        assertThat(events(tenant)).isEqualTo(1);
    }

    @Test void corruptReadyEnvelopeRollsBackWithoutChangingActive(){
        UUID tenant=due();prepare.prepareDue(tenant);
        byte[] bad=jdbc.queryForObject("SELECT key_b FROM security.kms_tenant_key WHERE tenant_id=?",byte[].class,tenant);
        bad[0]^=1;
        jdbc.update("UPDATE security.kms_tenant_key SET key_b=? WHERE tenant_id=?",bad,tenant);
        assertThatThrownBy(()->promotion.promoteDue(tenant)).isInstanceOf(IllegalStateException.class);
        assertThat(keys.active(tenant).generation()).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT status_b FROM security.kms_tenant_key WHERE tenant_id=?",String.class,tenant)).isEqualTo("READY");
        assertThat(events(tenant)).isZero();
    }

    @Test void futureDateAndBusinessTransactionAreNotAdmitted(){
        UUID tenant=due();prepare.prepareDue(tenant);
        jdbc.update("UPDATE security.kms_tenant_key SET rotate_after=? WHERE tenant_id=?",
            java.sql.Timestamp.from(Instant.now().plusSeconds(3600)),tenant);
        assertThat(promotion.promoteDue(tenant)).isEqualTo(KmsKeyPromotionService.Outcome.NOT_DUE);
        assertThatThrownBy(()->new TransactionTemplate(transactions).execute(status->promotion.promoteDue(tenant)))
            .isInstanceOf(IllegalStateException.class);
        assertThat(keys.active(tenant).generation()).isEqualTo(1L);
        assertThat(events(tenant)).isZero();
    }

    @Test void twoContendersCommitExactlyOnePromotion()throws Exception{
        UUID tenant=due();prepare.prepareDue(tenant);
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var first=pool.submit(()->{start.await();return promotion.promoteDue(tenant);});
            var second=pool.submit(()->{start.await();return promotion.promoteDue(tenant);});
            start.countDown();
            var results=java.util.List.of(first.get(30,TimeUnit.SECONDS),second.get(30,TimeUnit.SECONDS));
            assertThat(results.stream().filter(r->r==KmsKeyPromotionService.Outcome.PROMOTED).count()).isEqualTo(1L);
            assertThat(results).allMatch(r->r==KmsKeyPromotionService.Outcome.PROMOTED||
                r==KmsKeyPromotionService.Outcome.BUSY||r==KmsKeyPromotionService.Outcome.NO_READY);
        }
        assertThat(events(tenant)).isEqualTo(1);
        assertThat(keys.active(tenant).generation()).isEqualTo(2L);
    }

    @Test void promotionWaitsForAdmittedWriterCommit()throws Exception{
        UUID tenant=due();prepare.prepareDue(tenant);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var attempted=new CountDownLatch(1);
        var context=new CryptoContext(tenant,"CRM_TEST",UUID.randomUUID(),"name");
        try(var pool=Executors.newFixedThreadPool(2)){
            try{
                var writer=pool.submit(()->new TransactionTemplate(transactions).execute(status->{
                    var encrypted=crypto.encrypt(context,"Before promotion");
                    entered.countDown();
                    try{if(!release.await(15,TimeUnit.SECONDS))throw new AssertionError("Writer timeout");}
                    catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
                    return encrypted;
                }));
                assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
                var job=pool.submit(()->{attempted.countDown();return promotion.promoteDue(tenant);});
                assertThat(attempted.await(5,TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(()->job.get(250,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                release.countDown();
                var old=writer.get(15,TimeUnit.SECONDS);
                assertThat(job.get(15,TimeUnit.SECONDS)).isEqualTo(KmsKeyPromotionService.Outcome.PROMOTED);
                assertThat(old.keyGeneration()).isEqualTo(1L);
                assertThat(crypto.decrypt(context,old)).isEqualTo("Before promotion");
                assertThat(crypto.encrypt(context,"After promotion").keyGeneration()).isEqualTo(2L);
            }finally{release.countDown();}
        }
    }

    @Test void promotionAndAuditAreOneAtomicCommit(){
        UUID tenant=due();prepare.prepareDue(tenant);
        // Deliberate synthetic receipt conflict, to prove failure after the
        // registry UPDATE rolls that UPDATE back in the same transaction.
        jdbc.update("""
            INSERT INTO security.kms_key_promotion_event
                (tenant_id,from_generation,to_generation,fence_token,promoted_at)
            VALUES (?,1,2,1,CURRENT_TIMESTAMP)
            """,tenant);
        assertThatThrownBy(()->promotion.promoteDue(tenant)).isInstanceOf(RuntimeException.class);
        assertThat(keys.active(tenant).generation()).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT status_b FROM security.kms_tenant_key WHERE tenant_id=?",String.class,tenant)).isEqualTo("READY");
        assertThat(events(tenant)).isEqualTo(1);
    }

    @Test void productionGuardRemainsClosedAndPostgresAuditIsImmutable(){
        UUID tenant=due();lifecycle.advanceDue(tenant);
        String db=jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>)
            c->c.getMetaData().getDatabaseProductName());
        if(db!=null&&db.toLowerCase(java.util.Locale.ROOT).contains("postgresql")){
            assertThatThrownBy(()->jdbc.update("DELETE FROM security.kms_key_promotion_event WHERE tenant_id=?",tenant))
                .isInstanceOf(RuntimeException.class);
            assertThatThrownBy(()->jdbc.update("UPDATE security.kms_key_promotion_event SET fence_token=999 WHERE tenant_id=?",tenant))
                .isInstanceOf(RuntimeException.class);
        }
        assertThat(events(tenant)).isEqualTo(1);
        assertThatThrownBy(()->keys.rotate(tenant)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(()->new KmsDeploymentGuard("multi-pod",true,false)).isInstanceOf(IllegalStateException.class);
    }
}
