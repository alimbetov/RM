package kz.rm.storefront;

import kz.rm.iam.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import java.time.Instant;
import java.util.UUID;
import javax.sql.DataSource;
import static org.assertj.core.api.Assertions.*;

/** Explicitly invoked only on the historical populated database. */
@SpringBootTest
class StorefrontHistoricalReceiptUpgradeIT {
    @Autowired PublishedOfferQrService qr;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired UserAccountRepository users;
    private VerifiedActor verified(UUID userId) {
        String subject=jdbc.queryForObject("SELECT external_subject FROM public.iam_user_account WHERE id=?",String.class,userId);
        JwtDecoder decoder=token->Jwt.withTokenValue(token).header("alg","RS256").subject(subject)
            .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(600)).build();
        return new OidcActorResolver(decoder,users).resolve("synthetic-qr-upgrade");
    }

    @Test void fasPreviousBinaryReceiptsPopulatedUpgradePg() throws Exception {
        try(var c=dataSource.getConnection()){
            assertThat(c.getMetaData().getDatabaseProductName()).contains("PostgreSQL");
        }
        var rows=java.nio.file.Files.readAllLines(java.nio.file.Path.of(
                System.getProperty("rm.storefront.upgrade.fixture")));
        assertThat(rows).hasSize(1);
        String[] f=rows.getFirst().split("\\|",-1);
        assertThat(f).hasSize(8);
        UUID tenant=UUID.fromString(f[0]),offer=UUID.fromString(f[1]),user=UUID.fromString(f[2]);
        long version=Long.parseLong(f[3]);
        String issueKey=f[4],revokeKey=f[5],reissueKey=f[6],firstRef=f[7];
        var actor=verified(user);
        var refs=jdbc.queryForList("SELECT * FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=? ORDER BY generation",tenant,offer);
        var receipts=jdbc.queryForList("SELECT * FROM crm.store_offer_qr_receipt WHERE tenant_id=? AND offer_id=? ORDER BY request_key",tenant,offer);
        var audit=jdbc.queryForList("SELECT * FROM crm.audit_event WHERE tenant_id=? AND entity_id=? AND action_code IN ('PRODUCT_QR_ISSUED','PRODUCT_QR_REVOKED') ORDER BY id",tenant,offer);
        assertThat(refs).hasSize(2);
        assertThat(receipts).hasSize(3);
        assertThat(audit).hasSize(3);
        var active=qr.reprint(actor,tenant,offer);
        assertThat(active.generation()).isEqualTo(2);
        assertThat(active.publicRef()).isNotEqualTo(firstRef);
        assertThat(qr.issueOrGet(actor,tenant,offer,version,issueKey).publicRef()).isEqualTo(firstRef);
        var revoked=qr.revoke(actor,tenant,offer,1,0,revokeKey);
        assertThat(revoked.publicRef()).isEqualTo(firstRef);
        assertThat(revoked.generation()).isEqualTo(1);
        assertThat(revoked.state()).isEqualTo(PublishedOfferQrService.State.REVOKED);
        assertThat(qr.reissue(actor,tenant,offer,1,version,reissueKey)).isEqualTo(active);
        assertThatThrownBy(()->qr.revoke(actor,tenant,offer,2,0,revokeKey)).hasMessage("QR_IDEMPOTENCY_CONFLICT");
        assertThatThrownBy(()->qr.reissue(actor,tenant,offer,2,version,reissueKey)).hasMessage("QR_IDEMPOTENCY_CONFLICT");
        assertThatThrownBy(()->qr.revoke(actor,tenant,offer,1,0,"UPGRADE_STALE_"+UUID.randomUUID())).hasMessage("STALE_QR_GENERATION");
        assertThat(qr.reprint(actor,tenant,offer)).isEqualTo(active);
        assertThat(jdbc.queryForList("SELECT * FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=? ORDER BY generation",tenant,offer)).isEqualTo(refs);
        assertThat(jdbc.queryForList("SELECT * FROM crm.store_offer_qr_receipt WHERE tenant_id=? AND offer_id=? ORDER BY request_key",tenant,offer)).isEqualTo(receipts);
        assertThat(jdbc.queryForList("SELECT * FROM crm.audit_event WHERE tenant_id=? AND entity_id=? AND action_code IN ('PRODUCT_QR_ISSUED','PRODUCT_QR_REVOKED') ORDER BY id",tenant,offer)).isEqualTo(audit);
        qr.revoke(actor,tenant,offer,2,0,"UPGRADE_REVOKE_"+UUID.randomUUID());
        var after=jdbc.queryForList("SELECT * FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=? ORDER BY generation",tenant,offer);
        assertThat(qr.reissue(actor,tenant,offer,1,version,reissueKey)).isEqualTo(active);
        assertThatThrownBy(()->qr.reissue(actor,tenant,offer,1,version,"UPGRADE_DELAYED_"+UUID.randomUUID())).hasMessage("STALE_QR_GENERATION");
        assertThat(jdbc.queryForList("SELECT * FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=? ORDER BY generation",tenant,offer)).isEqualTo(after);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=? AND state='ACTIVE'",Integer.class,tenant,offer)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_receipt WHERE tenant_id=? AND offer_id=?",Integer.class,tenant,offer)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.audit_event WHERE tenant_id=? AND entity_id=? AND action_code IN ('PRODUCT_QR_ISSUED','PRODUCT_QR_REVOKED')",Integer.class,tenant,offer)).isEqualTo(4);
    }

}
