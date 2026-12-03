package kz.rm.security.kms;

import java.time.Duration;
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
class KmsRotationPreparationQualificationTest {
    @Autowired TenantKeyService keys;
    @Autowired KeyWrappingService wrapping;
    @Autowired TenantCryptoService crypto;
    @Autowired KmsRotationPreparationService prepare;
    @Autowired KmsFencedJobService fenced;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    private UUID due(){
        UUID tenant=UUID.randomUUID();keys.provision(tenant);
        jdbc.update("UPDATE security.kms_tenant_key SET rotate_after=? WHERE tenant_id=?",
            java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(60)),tenant);
        return tenant;
    }

    @Test void preparationIsDurableAndNeverPromotesOrExposesReady(){
        UUID tenant=due();
        var context=new CryptoContext(tenant,"IAM_EMPLOYEE",UUID.randomUUID(),"first_name");
        var existing=crypto.encrypt(context,"Synthetic");
        byte[] index=crypto.personnelLookup(tenant,"name","synthetic");
        assertThat(prepare.prepareDue(tenant)).isEqualTo(KmsRotationPreparationService.Outcome.PREPARED);
        assertThat(prepare.prepareDue(tenant)).isEqualTo(KmsRotationPreparationService.Outcome.ALREADY_READY);
        assertThat(keys.active(tenant).generation()).isEqualTo(1L);
        assertThatThrownBy(()->keys.forDecrypt(tenant,2L)).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT ready_slot FROM security.kms_tenant_key WHERE tenant_id=?",String.class,tenant)).isEqualTo("B");
        assertThat(jdbc.queryForObject("SELECT next_generation FROM security.kms_tenant_key WHERE tenant_id=?",Long.class,tenant)).isEqualTo(3L);
        var restarted=new TenantCryptoService(keys,wrapping);
        assertThat(restarted.decrypt(context,existing)).isEqualTo("Synthetic");
        assertThat(restarted.personnelLookup(tenant,"name","synthetic")).containsExactly(index);
        assertThat(restarted.encrypt(context,"New").keyGeneration()).isEqualTo(1L);
        assertThatThrownBy(()->keys.rotate(tenant)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test void realFileCryptoUsesPersistedActiveSlotAndRejectsMissingAdmission() throws Exception {
        UUID tenant=due();
        byte[] plain="%PDF-1.7\nsynthetic KMS report\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        String digest=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(plain));
        var expected=new FileContentCryptoPort.Expected(tenant,UUID.randomUUID(),UUID.randomUUID(),
                FileContentCryptoPort.Format.PDF,plain.length,digest);
        var binary=new FileContentCryptoService(keys,wrapping);
        assertThat(prepare.prepareDue(tenant)).isEqualTo(KmsRotationPreparationService.Outcome.PREPARED);
        byte[] sealed=binary.seal(expected,plain);
        assertThat(sealed).hasSize(FileContentCryptoPort.envelopeSize(expected));
        assertThat(ReportFileEnvelopeV1.generation(expected,sealed)).isEqualTo(1L);
        assertThat(binary.open(expected,sealed)).containsExactly(plain);
        var missing=new FileContentCryptoService(org.mockito.Mockito.mock(TenantKeyService.class),wrapping);
        assertThatThrownBy(()->missing.seal(expected,plain))
            .isInstanceOf(FileContentCryptoPort.CryptoUnavailable.class);
    }

    @Test void preparationRejectsAmbientBusinessTransactionBeforeLeaseAcquisition(){
        UUID tenant=due();
        long fence=jdbc.queryForObject("SELECT job_fence_token FROM security.kms_tenant_key WHERE tenant_id=?",Long.class,tenant);
        new TransactionTemplate(transactions).executeWithoutResult(status->{
            assertThatThrownBy(()->prepare.prepareDue(tenant)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("standalone maintenance");
        });
        assertThat(jdbc.queryForObject("SELECT job_fence_token FROM security.kms_tenant_key WHERE tenant_id=?",Long.class,tenant)).isEqualTo(fence);
        assertThat(jdbc.queryForObject("SELECT next_generation FROM security.kms_tenant_key WHERE tenant_id=?",Long.class,tenant)).isEqualTo(2L);
        assertThat(prepare.prepareDue(tenant)).isEqualTo(KmsRotationPreparationService.Outcome.PREPARED);
    }

    @Test void futureDueDateDoesNotAllocateNextGeneration(){
        UUID tenant=UUID.randomUUID();keys.provision(tenant);
        assertThat(prepare.prepareDue(tenant)).isEqualTo(KmsRotationPreparationService.Outcome.NOT_DUE);
        assertThat(jdbc.queryForObject("SELECT next_generation FROM security.kms_tenant_key WHERE tenant_id=?",Long.class,tenant)).isEqualTo(2L);
    }

    @Test void concurrentPreparationHasOneWinner() throws Exception {
        UUID tenant=due();var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{start.await();return prepare.prepareDue(tenant);});
            var b=pool.submit(()->{start.await();return prepare.prepareDue(tenant);});
            start.countDown();
            var results=java.util.List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS));
            assertThat(results.stream().filter(r->r==KmsRotationPreparationService.Outcome.PREPARED).count()).isEqualTo(1L);
            assertThat(results).allMatch(r->r==KmsRotationPreparationService.Outcome.PREPARED||
                r==KmsRotationPreparationService.Outcome.ALREADY_READY||r==KmsRotationPreparationService.Outcome.BUSY);
        }
        assertThat(jdbc.queryForObject("SELECT next_generation FROM security.kms_tenant_key WHERE tenant_id=?",Long.class,tenant)).isEqualTo(3L);
    }

    @Test void businessTransactionRetainsWriterFenceUntilCompletion() throws Exception{
        UUID tenant=due();var encrypted=new CountDownLatch(1);var commit=new CountDownLatch(1);
        var maintenanceStarted=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            try{
                var writer=pool.submit(()->new TransactionTemplate(transactions).execute(status->{
                    var value=crypto.encrypt(new CryptoContext(tenant,"CRM_TEST",UUID.randomUUID(),"name"),"Synthetic");
                    encrypted.countDown();
                    try{if(!commit.await(15,TimeUnit.SECONDS))throw new AssertionError("Writer timeout");}
                    catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
                    return value.keyGeneration();
                }));
                assertThat(encrypted.await(10,TimeUnit.SECONDS)).isTrue();
                var job=pool.submit(()->{maintenanceStarted.countDown();return prepare.prepareDue(tenant);});
                assertThat(maintenanceStarted.await(5,TimeUnit.SECONDS)).isTrue();
                // A maintenance UPDATE must not complete while the admitted write is open.
                assertThatThrownBy(()->job.get(250,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                commit.countDown();
                assertThat(writer.get(15,TimeUnit.SECONDS)).isEqualTo(1L);
                assertThat(job.get(15,TimeUnit.SECONDS)).isEqualTo(KmsRotationPreparationService.Outcome.PREPARED);
            }finally{commit.countDown();}
        }
    }

    @Test void readyPreparationRollsBackIfSearchKeyCannotBeRecovered(){
        UUID tenant=due();crypto.personnelLookup(tenant,"name","synthetic");
        byte[] wrapped=jdbc.queryForObject("SELECT wrapped_key FROM security.kms_tenant_search_key WHERE tenant_id=?",byte[].class,tenant);
        wrapped[0]^=1;
        jdbc.update("UPDATE security.kms_tenant_search_key SET wrapped_key=? WHERE tenant_id=?",wrapped,tenant);
        assertThatThrownBy(()->prepare.prepareDue(tenant)).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT next_generation FROM security.kms_tenant_key WHERE tenant_id=?",Long.class,tenant)).isEqualTo(2L);
        assertThat(keys.active(tenant).generation()).isEqualTo(1L);
    }
}
