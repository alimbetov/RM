package kz.rm.security.kms;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@TestPropertySource(properties = {
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
class TenantKeyServiceTest {
    @Autowired TenantKeyService keys;
    @Autowired TenantKeyRepository repository;
    @Autowired TenantCryptoService crypto;
    @Autowired JdbcTemplate jdbc;
    @Autowired KeyWrappingService wrapping;

    @Test
    void provisionsOneRowWithThreeSlots() {
        UUID tenant = UUID.randomUUID();
        assertThat(keys.provision(tenant)).isEqualTo(tenant);
        assertThat(keys.provision(tenant)).isEqualTo(tenant);
        var entity = repository.findById(tenant).orElseThrow();
        assertThat(entity.getActiveSlot()).isEqualTo("A");
        assertThat(entity.activeGeneration()).isEqualTo(1);
        assertThat(entity.getNextGeneration()).isEqualTo(2);
        assertThat(entity.forGeneration(1).status()).isEqualTo(KeyStatus.ACTIVE);
        assertThatThrownBy(() -> entity.forGeneration(2)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> keys.rotate(tenant)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void encryptDecryptAndRejectWrongContext() {
        UUID tenant = UUID.randomUUID();
        keys.provision(tenant);
        CryptoContext c = new CryptoContext(tenant, "crm_client", UUID.randomUUID(), "phone");
        var a = crypto.encrypt(c, "Сәлем, Алматы! +7 777");
        var b = crypto.encrypt(c, "Сәлем, Алматы! +7 777");
        assertThat(a.nonce()).isNotEqualTo(b.nonce());
        assertThat(crypto.decrypt(c, a)).isEqualTo("Сәлем, Алматы! +7 777");
        assertThat(crypto.decrypt(c, b)).isEqualTo("Сәлем, Алматы! +7 777");
        assertThatThrownBy(() -> crypto.decrypt(
            new CryptoContext(tenant, "crm_client", UUID.randomUUID(), "phone"), a))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> crypto.decrypt(
            new CryptoContext(tenant, "crm_client", c.entityId(), "email"), a))
            .isInstanceOf(IllegalStateException.class);
        byte[] tampered = a.ciphertextAndTag();
        tampered[0] ^= 1;
        var bad = new EncryptedValue(1, a.keyGeneration(), a.nonce(), tampered);
        assertThatThrownBy(() -> crypto.decrypt(c, bad)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void doesNotReplaceLegacyKeyWithNewGeneration() {
        UUID tenant = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO security.tenant_key (
                  tenant_id, version, wrapped_key, status, created_at, rotate_after,
                  wrapping_key_id, active_slot, row_version)
                VALUES (?, 1, ?, 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP,
                        'root-v1', 1, 0)
                """, tenant, new byte[] {1, 2, 3});
        assertThatThrownBy(() -> keys.provision(tenant))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Legacy tenant keys");
        assertThat(repository.findById(tenant)).isEmpty();
    }

    @Test
    void independentSearchKeyPreservesLegacyHmacAndSurvivesServiceReconstruction() throws Exception {
        UUID tenant=UUID.randomUUID(),other=UUID.randomUUID();
        keys.provision(tenant);keys.provision(other);
        var slot=keys.active(tenant);
        var mac=javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(wrapping.unwrap(tenant,1L,slot.wrappedKey()).getEncoded(),"HmacSHA256"));
        byte[] original=mac.doFinal(("rm:iam:personnel:index-key:v1:"+tenant)
            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        for(String field:java.util.List.of("employee_number","name")){
            String value=field.equals("name")?"иванов иван":"000125";
            mac.init(new javax.crypto.spec.SecretKeySpec(original,"HmacSHA256"));
            byte[] expected=mac.doFinal(("rm:iam:personnel:index:v1:"+field+":"+value)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertThat(crypto.personnelLookup(tenant,field,value)).containsExactly(expected);
            assertThat(new TenantCryptoService(keys,wrapping).personnelLookup(tenant,field,value)).containsExactly(expected);
            assertThat(crypto.personnelLookup(other,field,value)).isNotEqualTo(expected);
        }
        byte[] stored=jdbc.queryForObject("""
            SELECT wrapped_key FROM security.kms_tenant_search_key WHERE tenant_id=? AND purpose='PERSONNEL'
            """,byte[].class,tenant);
        assertThat(stored).hasSize(60).isNotEqualTo(original);
        assertThat(wrapping.unwrapPersonnelSearchKey(tenant,1L,stored).getEncoded()).containsExactly(original);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM security.kms_tenant_search_key WHERE tenant_id=?",Integer.class,tenant))
            .isEqualTo(1);
        byte[] damaged=stored.clone();damaged[damaged.length-1]^=1;
        jdbc.update("UPDATE security.kms_tenant_search_key SET wrapped_key=? WHERE tenant_id=?",damaged,tenant);
        assertThatThrownBy(()->crypto.personnelLookup(tenant,"employee_number","000125"))
            .isInstanceOf(IllegalStateException.class);
        // Corruption is not silently replaced with a regenerated key.
        assertThat(jdbc.queryForObject("SELECT wrapped_key FROM security.kms_tenant_search_key WHERE tenant_id=?",byte[].class,tenant))
            .containsExactly(damaged);
    }

    @Test
    void simultaneousSearchKeyBootstrapCommitsOneWrappedKey() throws Exception {
        UUID tenant=UUID.randomUUID();keys.provision(tenant);
        var go=new java.util.concurrent.CountDownLatch(1);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            var first=pool.submit(()->{go.await();return crypto.personnelLookup(tenant,"employee_number","000125");});
            var second=pool.submit(()->{go.await();return new TenantCryptoService(keys,wrapping).personnelLookup(tenant,"employee_number","000125");});
            go.countDown();
            assertThat(first.get(20,java.util.concurrent.TimeUnit.SECONDS))
                .containsExactly(second.get(20,java.util.concurrent.TimeUnit.SECONDS));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM security.kms_tenant_search_key WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(1);
        assertThatThrownBy(()->keys.rotate(tenant)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void wrongTenantFails() {
        UUID tenant = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        keys.provision(tenant);
        keys.provision(other);
        var context = new CryptoContext(tenant, "crm_client", UUID.randomUUID(), "name");
        var encrypted = crypto.encrypt(context, "A");
        assertThatThrownBy(() -> crypto.decrypt(
            new CryptoContext(other, "crm_client", context.entityId(), "name"), encrypted))
            .isInstanceOf(IllegalStateException.class);
    }
}
