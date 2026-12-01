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
}
