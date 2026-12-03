package kz.rm.security.kms;

import java.time.Instant;
import java.sql.Timestamp;
import java.util.UUID;
import kz.rm.iam.OrganizationEntity;
import kz.rm.iam.OrganizationRepository;
import kz.rm.iam.WorkspaceEntity;
import kz.rm.iam.WorkspaceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@TestPropertySource(properties="RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
class KmsRelationalReencryptionQualificationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired TenantKeyService keys;
    @Autowired TenantCryptoService crypto;
    @Autowired KmsRotationLifecycleService lifecycle;
    @Autowired KmsFencedJobService fenced;
    @Autowired KmsRelationalReencryptionService migration;

    private void postgres(){
        Assumptions.assumeTrue("PostgreSQL".equals(jdbc.execute(
            (ConnectionCallback<String>) c->c.getMetaData().getDatabaseProductName())));
    }
    private UUID tenant(){
        var org=organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),"Synthetic LLP","Synthetic","KZ"));
        var workspace=workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(),org.getId()));
        keys.provision(workspace.getId());
        return workspace.getId();
    }
    private UUID customer(UUID tenant,String name){
        UUID id=UUID.randomUUID();
        var bytes=EncryptedValueCodec.encode(crypto.encrypt(context(tenant,id),name));
        jdbc.update("""
            INSERT INTO crm.customer(tenant_id,id,customer_type,organization_label,region_zone_id,kato_code,status,created_at)
            VALUES (?,?,'PERSON',NULL,NULL,NULL,'ACTIVE',?)
            """,tenant,id,Timestamp.from(Instant.now()));
        jdbc.update("INSERT INTO crm_pii.customer_secret(tenant_id,customer_id,name_envelope) VALUES (?,?,?)",tenant,id,bytes);
        return id;
    }
    private CryptoContext context(UUID tenant,UUID id){return new CryptoContext(tenant,"crm_customer",id,"name");}
    private byte[] stored(UUID tenant,UUID id){
        return jdbc.queryForObject("SELECT name_envelope FROM crm_pii.customer_secret WHERE tenant_id=? AND customer_id=?",byte[].class,tenant,id);
    }
    private long version(UUID tenant,UUID id){
        return jdbc.queryForObject("SELECT row_version FROM crm_pii.customer_secret WHERE tenant_id=? AND customer_id=?",Long.class,tenant,id);
    }
    private void promote(UUID tenant){
        jdbc.update("UPDATE security.kms_tenant_key SET rotate_after=? WHERE tenant_id=?",
            Timestamp.from(Instant.now().minusSeconds(120)),tenant);
        assertThat(lifecycle.advanceDue(tenant).promotion()).isEqualTo(KmsKeyPromotionService.Outcome.PROMOTED);
    }
    private KmsRelationalReencryptionService.Result batch(UUID tenant,int size){
        return migration.migrate(tenant,KmsRelationalReencryptionService.Field.CUSTOMER_NAME,1,2,size);
    }

    @Test void boundedRestartReplayAndTenantIsolationPg(){
        postgres();
        UUID a=tenant(),b=tenant();
        UUID first=customer(a,"Synthetic first"),second=customer(a,"Synthetic second"),foreign=customer(b,"Synthetic foreign");
        byte[] beforeForeign=stored(b,foreign);long v1=version(a,first),v2=version(a,second);
        promote(a);
        assertThat(batch(a,1).migrated()).isEqualTo(1);
        var restarted=new KmsRelationalReencryptionService(jdbc,fenced,keys,crypto);
        assertThat(restarted.migrate(a,KmsRelationalReencryptionService.Field.CUSTOMER_NAME,1,2,1).migrated()).isEqualTo(1);
        byte[] firstAfter=stored(a,first),secondAfter=stored(a,second);
        assertThat(batch(a,1).state()).isEqualTo(KmsRelationalReencryptionService.State.NO_MATCHING_ROWS);
        assertThat(stored(a,first)).containsExactly(firstAfter);
        assertThat(stored(a,second)).containsExactly(secondAfter);
        assertThat(stored(b,foreign)).containsExactly(beforeForeign);
        assertThat(version(a,first)).isEqualTo(v1);
        assertThat(version(a,second)).isEqualTo(v2);
        assertThat(EncryptedValueCodec.decode(firstAfter).keyGeneration()).isEqualTo(2L);
        assertThat(EncryptedValueCodec.decode(secondAfter).keyGeneration()).isEqualTo(2L);
        assertThat(crypto.decrypt(context(a,first),EncryptedValueCodec.decode(firstAfter))).isEqualTo("Synthetic first");
        assertThat(crypto.decrypt(context(a,second),EncryptedValueCodec.decode(secondAfter))).isEqualTo("Synthetic second");
        assertThat(keys.forDecrypt(a,1).status()).isEqualTo(KeyStatus.DECRYPT_ONLY);
    }

    @Test void corruptCiphertextRollsBackEntireBatchPg(){
        postgres();
        UUID tenant=tenant(),first=customer(tenant,"Synthetic first"),second=customer(tenant,"Synthetic second");
        byte[] original=stored(tenant,first),bad=stored(tenant,second);
        bad[bad.length-1]^=1;
        jdbc.update("UPDATE crm_pii.customer_secret SET name_envelope=? WHERE tenant_id=? AND customer_id=?",bad,tenant,second);
        promote(tenant);
        assertThatThrownBy(()->batch(tenant,100)).isInstanceOf(IllegalStateException.class);
        assertThat(stored(tenant,first)).containsExactly(original);
        assertThat(stored(tenant,second)).containsExactly(bad);
        assertThat(keys.forDecrypt(tenant,1).status()).isEqualTo(KeyStatus.DECRYPT_ONLY);
    }

    @Autowired KmsReferenceInventory inventory;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;

    @Test void inventoryDistinguishesMalformedHeadersFromMigratedRowsPg(){
        postgres();
        UUID tenant=tenant(),first=customer(tenant,"Synthetic first"),second=customer(tenant,"Synthetic second");
        byte[] bad=stored(tenant,second);
        bad[0]^=1;
        jdbc.update("UPDATE crm_pii.customer_secret SET name_envelope=? WHERE tenant_id=? AND customer_id=?",bad,tenant,second);
        promote(tenant);
        var field=KmsRelationalReencryptionService.Field.CUSTOMER_NAME;
        var before=inventory.scan(tenant,field,null,100);
        assertThat(before.generations()).containsEntry(1L,1);
        assertThat(before.malformed()).isEqualTo(1);
        assertThat(batch(tenant,100).migrated()).isEqualTo(1);
        assertThat(batch(tenant,100).state()).isEqualTo(KmsRelationalReencryptionService.State.NO_MATCHING_ROWS);
        var after=inventory.scan(tenant,field,null,100);
        assertThat(after.generations()).containsEntry(2L,1).doesNotContainKey(1L);
        assertThat(after.malformed()).isEqualTo(1);
        assertThat(inventory.scan(tenant,field,null,1).exhausted()).isFalse();
        assertThat(stored(tenant,second)).containsExactly(bad);
        assertThat(crypto.decrypt(context(tenant,first),EncryptedValueCodec.decode(stored(tenant,first)))).isEqualTo("Synthetic first");
    }

    @Test void lockedBusinessRowAbortsBatchWithoutOverwritingPg() throws Exception{
        postgres();
        UUID tenant=tenant(),id=customer(tenant,"Synthetic original");
        promote(tenant);
        byte[] original=stored(tenant,id);
        var entered=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            try{
                var writer=pool.submit(()->new org.springframework.transaction.support.TransactionTemplate(transactions).execute(status->{
                    jdbc.queryForObject("SELECT customer_id FROM crm_pii.customer_secret WHERE tenant_id=? AND customer_id=? FOR UPDATE",UUID.class,tenant,id);
                    entered.countDown();
                    try{if(!release.await(15,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("Lock timeout");}
                    catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
                    return true;
                }));
                assertThat(entered.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                var worker=pool.submit(()->{
                    assertThatThrownBy(()->batch(tenant,1)).isInstanceOf(org.springframework.dao.DataAccessException.class);
                });
                worker.get(10,java.util.concurrent.TimeUnit.SECONDS);
                release.countDown();
                assertThat(writer.get(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            }finally{release.countDown();}
        }
        assertThat(stored(tenant,id)).containsExactly(original);
        assertThat(batch(tenant,1).migrated()).isEqualTo(1);
    }

    @Test void completeMaintenanceResumesFromDatabasePg(){
        postgres();
        UUID tenant=tenant(),id=customer(tenant,"Synthetic automatic cycle");
        jdbc.update("UPDATE security.kms_tenant_key SET rotate_after=? WHERE tenant_id=?",
            Timestamp.from(Instant.now().minusSeconds(120)),tenant);
        assertThat(lifecycle.advanceMaintenance(tenant).rotation().promotion()).isEqualTo(KmsKeyPromotionService.Outcome.PROMOTED);
        assertThat(lifecycle.advanceMaintenance(tenant).migrated()).isEqualTo(1);
        var restarted=new KmsRotationLifecycleService(
            preparation,promotion,jdbc,migration,archival);
        assertThat(restarted.advanceMaintenance(tenant).archival()).isEqualTo(KmsKeyArchivalService.Outcome.ARCHIVED);
        assertThat(crypto.decrypt(context(tenant,id),EncryptedValueCodec.decode(stored(tenant,id)))).isEqualTo("Synthetic automatic cycle");
        assertThat(restarted.advanceMaintenance(tenant).rotation().preparation()).isEqualTo(KmsRotationPreparationService.Outcome.NOT_DUE);
    }
    @Autowired KmsRotationPreparationService preparation;
    @Autowired KmsKeyPromotionService promotion;
    @Autowired KmsKeyArchivalService archival;
    @Test void archiveOnlyAfterMigrationAndReuseSlotPg(){
        postgres();
        UUID tenant=tenant(),id=customer(tenant,"Synthetic archive");
        var beforeRotation=EncryptedValueCodec.decode(stored(tenant,id));
        promote(tenant);
        assertThat(archival.archiveDrained(tenant)).isEqualTo(KmsKeyArchivalService.Outcome.REFERENCES_REMAIN);
        assertThat(batch(tenant,100).migrated()).isEqualTo(1);
        assertThat(archival.archiveDrained(tenant)).isEqualTo(KmsKeyArchivalService.Outcome.ARCHIVED);
        assertThat(archival.archiveDrained(tenant)).isEqualTo(KmsKeyArchivalService.Outcome.NO_PREVIOUS);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM security.kms_tenant_key_archive WHERE tenant_id=? AND key_generation=1",Long.class,tenant)).isEqualTo(1L);
        assertThatThrownBy(()->keys.forDecrypt(tenant,1)).isInstanceOf(IllegalStateException.class);
        assertThat(crypto.decrypt(context(tenant,id),beforeRotation)).isEqualTo("Synthetic archive");
        assertThatThrownBy(()->crypto.decrypt(context(tenant,UUID.randomUUID()),beforeRotation)).isInstanceOf(IllegalStateException.class);
        assertThat(crypto.decrypt(context(tenant,id),EncryptedValueCodec.decode(stored(tenant,id)))).isEqualTo("Synthetic archive");
        jdbc.update("UPDATE security.kms_tenant_key SET rotate_after=? WHERE tenant_id=?",Timestamp.from(Instant.now().minusSeconds(120)),tenant);
        assertThat(lifecycle.advanceDue(tenant).promotion()).isEqualTo(KmsKeyPromotionService.Outcome.PROMOTED);
        assertThat(keys.active(tenant).generation()).isEqualTo(3L);
    }
}
