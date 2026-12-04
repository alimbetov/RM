package kz.rm.autoorder;

import kz.rm.iam.*;
import kz.rm.storefront.PublishedOfferQrService;
import kz.rm.storefront.StorefrontOfferService;
import kz.rm.sales.SalesOrderQrReferenceService;
import kz.rm.sales.CommercialConflictException;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

/**
 * QR-MVP: public QR -> verified AUTOORDER checkout with exact
 * server-side acknowledgement of an offer revision under row locks.
 * No HTTP controller, no synthetic "buyer-is-seller" membership.
 */
@SpringBootTest
@TestPropertySource(properties={
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
class PublishedQrCheckoutQualificationTest {
    @Autowired PublishedQrCheckoutService qrCheckout;
    @Autowired SalesOrderQrReferenceService orderQr;
    @Autowired AutoOrderService auto;
    @Autowired PublishedOfferQrService qr;
    @Autowired StorefrontOfferService sellerOffers;
    @Autowired UserAccountRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired EmailIdentityCrypto crypto;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PlatformTransactionManager transactions;
    @Autowired GlobalAccountStatusService accountStatus;
    @Autowired GlobalAccountDeletionService accountDeletion;

    private record Fixture(UUID tenant,UUID offer,UUID item,String slug,
                           String offerRef,VerifiedActor seller) {}

    private VerifiedActor verified(UUID user) {
        String subject=jdbc.queryForObject("""
                SELECT external_subject FROM public.iam_user_account WHERE id=?
                """,String.class,user);
        JwtDecoder decoder=token->Jwt.withTokenValue(token)
                .header("alg","RS256").subject(subject).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(600)).build();
        return new OidcActorResolver(decoder,users).resolve("synthetic-qcheckout");
    }

    private Fixture setup(){return setup("PRODUCT");}
    private Fixture setup(String kind) {
        var org=organizations.saveAndFlush(new OrganizationEntity(
                UUID.randomUUID(),"QR Commerce LLP","QR Commerce","KZ"));
        UUID tenant=workspaces.saveAndFlush(
                WorkspaceEntity.organization(UUID.randomUUID(),org.getId())).getId();
        UUID owner=users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),"qco-owner-"+UUID.randomUUID(),"Owner")).getId();
        UUID sellerId=users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),"qco-seller-"+UUID.randomUUID(),"Seller")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
                UUID.randomUUID(),org.getId(),owner,OrganizationMembershipEntity.Role.OWNER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(
                UUID.randomUUID(),org.getId(),sellerId,OrganizationMembershipEntity.Role.MEMBER));
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?",tenant);
        var admin=verified(owner);
        var role=roles.createRole(admin,tenant,
                "QCO_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),
                "QR checkout seller");
        roles.grant(admin,tenant,role.id(),DomainPermission.STOREFRONT_OFFER_MANAGE);
        roles.grant(admin,tenant,role.id(),DomainPermission.SALES_ORDER_READ);
        roles.assign(admin,tenant,sellerId,role.id());
        roles.enable(admin,tenant);
        UUID store=UUID.randomUUID(),item=UUID.randomUUID(),offer=UUID.randomUUID();
        String slug="qco-"+UUID.randomUUID();
        jdbc.update("""
                INSERT INTO crm.cat_item(tenant_id,id,sku,kind,source_locale,state,created_at)
                VALUES (?,?,?,?,'ru','PUBLISHED',CURRENT_TIMESTAMP)
                """,tenant,item,"QCO-"+UUID.randomUUID(),kind);
        jdbc.update("""
                INSERT INTO crm.store_front(tenant_id,id,slug,state,created_at)
                VALUES (?,?,?,'PUBLISHED',CURRENT_TIMESTAMP)
                """,tenant,store,slug);
        jdbc.update("""
                INSERT INTO crm.store_offer
                 (tenant_id,id,title,unit_price,currency,state,catalog_item_id,row_version)
                VALUES (?,?,'QR Commercial Item',250,'KZT','PUBLISHED',?,0)
                """,tenant,offer,item);
        VerifiedActor seller=verified(sellerId);
        String ref=qr.issueOrGet(seller,tenant,offer,0,
                "QCO_"+UUID.randomUUID().toString().replace("-","")).publicRef();
        return new Fixture(tenant,offer,item,slug,ref,seller);
    }

    private static String key() {
        return "QRBUY_"+UUID.randomUUID().toString().replace("-","");
    }
    private static String email() {
        return "qrbuyer-"+UUID.randomUUID()+"@example.kz";
    }
    private AutoOrderService.CheckoutResult buy(Fixture f,MvpBuyer buyer,int quantity,
                                                 long version,BigDecimal price,String key) {
        return qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),quantity,version,price,"KZT",key);
    }

    // Historical email claim and order-locator regressions use the supported
    // STANDARD channel; they must not re-enable retired QR checkout.
    private AutoOrderService.CheckoutResult standard(Fixture f,String address,int quantity,String requestKey) {
        return auto.checkout(f.slug(),address,requestKey,
                List.of(new AutoOrderService.Line(f.offer(),quantity)));
    }
    private int orders(Fixture f) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order WHERE tenant_id=?
                """,Integer.class,f.tenant());
    }

    private record MvpBuyer(VerifiedActor actor,UUID userId,UUID emailId) {}
    private MvpBuyer mvpBuyer(boolean hasVerifiedEmail) {
        UUID userId=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "qrmvp-"+UUID.randomUUID(),"QR Buyer")).getId();
        UUID emailId=null;
        if(hasVerifiedEmail) {
            String address="qrmvp-"+UUID.randomUUID()+"@example.kz";
            emailId=UUID.randomUUID();
            Timestamp now=Timestamp.from(Instant.now());
            jdbc.update("""
                INSERT INTO public.iam_email_identity
                  (id,user_id,lookup_hmac,email_envelope,verified_at,created_at,
                   lifecycle_state,active_lookup_hmac,current_owner_id)
                VALUES (?,?,?,?,?,?,'CURRENT',?,?)
                """,emailId,userId,crypto.lookup(address),crypto.encrypt(address),
                now,now,crypto.lookup(address),userId);
        }
        return new MvpBuyer(verified(userId),userId,emailId);
    }

    @Test void serviceDisplayQrCannotCreateProductOrder(){
        var f=setup("SERVICE");var buyer=mvpBuyer(true);
        String requestKey=key();
        assertThatThrownBy(()->buy(f,buyer,1,0,new BigDecimal("250"),requestKey))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("published PRODUCT");
        assertThat(orders(f)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_checkout_receipt WHERE tenant_id=?",Integer.class,f.tenant())).isZero();
    }

    @Test void qrMvpVerifiedListCheckoutCreatesOneBuyerOwnedOrder() {
        var f=setup(); var buyer=mvpBuyer(true); String requestKey=key();
        int challenges=jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_email_verification_challenge
                """,Integer.class);
        int messages=jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_email_delivery_outbox
                """,Integer.class);
        var placed=qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),2,0,
                new BigDecimal("250"),"KZT",requestKey);
        UUID order=placed.order().orderId();
        assertThat(placed.order().status()).isEqualTo("PLACED");
        assertThat(orders(f)).isEqualTo(1);
        var reference=orderQr.ownReference(buyer.actor(),f.tenant(),order);
        assertThat(orderQr.readOwn(buyer.actor(),reference.publicRef()).orderId()).isEqualTo(order);
        assertThatThrownBy(()->orderQr.readOwn(mvpBuyer(true).actor(),reference.publicRef()))
                .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order
                WHERE tenant_id=? AND id=? AND buyer_user_id=?
                  AND pending_email_identity_id=?
                  AND status='PLACED' AND fulfillment_mode='PICKUP_PROOF_REQUIRED'
                  AND total_amount=500 AND currency='KZT'
                """,Integer.class,f.tenant(),order,buyer.userId(),buyer.emailId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order_line
                WHERE tenant_id=? AND order_id=? AND offer_id=?
                  AND catalog_item_id_snapshot=? AND quantity=2
                  AND unit_price_snapshot=250 AND currency='KZT'
                """,Integer.class,f.tenant(),order,f.offer(),f.item())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order_status_event
                WHERE tenant_id=? AND order_id=? AND event_type='PLACED'
                """,Integer.class,f.tenant(),order)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_checkout_receipt
                WHERE tenant_id=? AND order_id=?
                """,Integer.class,f.tenant(),order)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id=?
                """,Integer.class,f.tenant())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_email_verification_challenge
                """,Integer.class)).isEqualTo(challenges);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_email_delivery_outbox
                """,Integer.class)).isEqualTo(messages);
        assertThat(qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),2,0,
                new BigDecimal("250"),"KZT",requestKey).order().orderId()).isEqualTo(order);
        assertThat(orders(f)).isEqualTo(1);
    }

    @Test void qrMvpAnonymousAndUnverifiedEmailCannotCreateNewOrder() {
        var f=setup(); var buyer=mvpBuyer(false);
        assertThatThrownBy(()->qrCheckout.checkoutVerified(null,f.offerRef(),1,0,
                new BigDecimal("250"),"KZT",key()))
                .isInstanceOf(SecurityException.class).hasMessage("QR_VERIFIED_BUYER_REQUIRED");
        assertThatThrownBy(()->qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),1,0,
                new BigDecimal("250"),"KZT",key()))
                .isInstanceOf(SecurityException.class).hasMessage("VERIFIED_EMAIL_REQUIRED");
        assertThat(orders(f)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_checkout_receipt WHERE tenant_id=?
                """,Integer.class,f.tenant())).isZero();
    }

    @Test void qrMvpStaleVersionRevokeCrossBuyerAndSuspendedReplayHaveZeroEffects() {
        var f=setup(); var buyer=mvpBuyer(true); var stranger=mvpBuyer(true);
        String requestKey=key();
        assertThatThrownBy(()->qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),1,0,
                new BigDecimal("251"),"KZT",requestKey))
                .hasMessage("PRICE_RECONFIRM_REQUIRED");
        assertThatThrownBy(()->qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),1,0,
                new BigDecimal("250"),"USD",requestKey))
                .hasMessage("PUBLIC_MARKET_CURRENCY_NOT_ALLOWED");
        assertThat(orders(f)).isZero();
        UUID order=qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),1,0,
                new BigDecimal("250"),"KZT",requestKey).order().orderId();
        assertThatThrownBy(()->qrCheckout.checkoutVerified(stranger.actor(),f.offerRef(),1,0,
                new BigDecimal("250"),"KZT",requestKey))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Idempotency key reused");
        qr.revoke(f.seller(),f.tenant(),f.offer(),0,
                "QCO_"+UUID.randomUUID().toString().replace("-",""));
        assertThat(qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),1,0,
                new BigDecimal("250"),"KZT",requestKey).order().orderId()).isEqualTo(order);
        assertThatThrownBy(()->qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),1,0,
                new BigDecimal("250"),"KZT",key()))
                .hasMessage("QR_UNAVAILABLE");
        jdbc.update("""
                UPDATE public.iam_user_account SET status='SUSPENDED',
                  row_version=row_version+1 WHERE id=?
                """,buyer.userId());
        assertThatThrownBy(()->qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),1,0,
                new BigDecimal("250"),"KZT",requestKey))
                .isInstanceOf(SecurityException.class).hasMessage("VERIFIED_BUYER_REQUIRED");
        assertThat(orders(f)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_checkout_receipt WHERE tenant_id=?
                """,Integer.class,f.tenant())).isEqualTo(1);
    }

    @Test void qrMvpVerifiedConcurrentSameKeyHasOneOrderInPostgres() throws Exception {
        try(var c=dataSource.getConnection()) {
            Assumptions.assumeTrue(c.getMetaData().getDatabaseProductName()
                    .toLowerCase().contains("postgresql"));
        }
        var f=setup(); var buyer=mvpBuyer(true); String requestKey=key();
        var start=new CountDownLatch(1);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var one=pool.submit(()->{
                start.await(10,TimeUnit.SECONDS);
                return qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),2,0,
                        new BigDecimal("250"),"KZT",requestKey);
            });
            var two=pool.submit(()->{
                start.await(10,TimeUnit.SECONDS);
                return qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),2,0,
                        new BigDecimal("250"),"KZT",requestKey);
            });
            start.countDown();
            assertThat(one.get(30,TimeUnit.SECONDS).order().orderId())
                    .isEqualTo(two.get(30,TimeUnit.SECONDS).order().orderId());
        }
        assertThat(orders(f)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_checkout_receipt WHERE tenant_id=?
                """,Integer.class,f.tenant())).isEqualTo(1);
    }

    @Test void final2CheckoutAccountFencePrecedesSharedKeyAcrossLegacyAndVerifiedPaths() throws Exception {
        try(var c=dataSource.getConnection()){
            Assumptions.assumeTrue(c.getMetaData().getDatabaseProductName().toLowerCase().contains("postgresql"));
        }
        for(boolean sameKey:List.of(true,false)){
            var f=setup();var buyer=mvpBuyer(true);
            String address=crypto.decrypt(jdbc.queryForObject(
                    "SELECT email_envelope FROM public.iam_email_identity WHERE id=?",byte[].class,buyer.emailId()));
            String verifiedKey=key(),legacyKey=sameKey?verifiedKey:key();
            var tx=new TransactionTemplate(transactions);
            var held=new CountDownLatch(1);var proceed=new CountDownLatch(1);
            var waiterPid=new CompletableFuture<Integer>();var holderPid=new CompletableFuture<Integer>();
            try(var pool=Executors.newFixedThreadPool(2)){
                try{
                    var verified=pool.submit(()->tx.execute(status->{
                        // Match the account fence held by NativeSessionService before entering AUTOORDER.
                        jdbc.queryForObject("SELECT id FROM public.iam_user_account WHERE id=? FOR UPDATE",UUID.class,buyer.userId());
                        holderPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                        held.countDown();awaitLatch(proceed);
                        return buy(f,buyer,2,0,new BigDecimal("250"),verifiedKey);
                    }));
                    assertThat(held.await(10,TimeUnit.SECONDS)).isTrue();
                    var legacy=pool.submit(()->tx.execute(status->{
                        waiterPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                        return standard(f,address,2,legacyKey);
                    }));
                    int waiter=waiterPid.get(5,TimeUnit.SECONDS),holder=holderPid.get(5,TimeUnit.SECONDS);
                    awaitPostgresBlock(waiter);
                    assertThat(jdbc.queryForObject("SELECT CAST(? AS INTEGER)=ANY(pg_blocking_pids(?))",Boolean.class,holder,waiter)).isTrue();
                    proceed.countDown();
                    var winner=verified.get(20,TimeUnit.SECONDS);
                    assertThat(winner.order().orderId()).isNotNull();
                    if(sameKey)assertThatThrownBy(()->legacy.get(20,TimeUnit.SECONDS))
                        .isInstanceOf(ExecutionException.class).hasRootCauseMessage("Idempotency key reused with different request");
                    else assertThat(legacy.get(20,TimeUnit.SECONDS).order().orderId()).isNotEqualTo(winner.order().orderId());
                }finally{proceed.countDown();}
            }
            assertThat(orders(f)).isEqualTo(sameKey?1:2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_checkout_receipt WHERE tenant_id=?",Integer.class,f.tenant())).isEqualTo(sameKey?1:2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_identity WHERE lookup_hmac=?",Integer.class,crypto.lookup(address))).isEqualTo(1);
        }
    }

    private VerifiedActor platformAdmin() {
        UUID id=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "qrmvp-admin-"+UUID.randomUUID(),"QR Admin")).getId();
        jdbc.update("""
                INSERT INTO public.iam_global_role_assignment(id,user_id,role,granted_at)
                VALUES (?,?,'PLATFORM_ADMIN',?)
                """,UUID.randomUUID(),id,Timestamp.from(Instant.now()));
        return verified(id);
    }

    private List<Integer> salesEffects(Fixture f) {
        return List.of(
                orders(f),
                jdbc.queryForObject("SELECT count(*) FROM crm.sales_order_line WHERE tenant_id=?",Integer.class,f.tenant()),
                jdbc.queryForObject("SELECT count(*) FROM crm.sales_order_status_event WHERE tenant_id=?",Integer.class,f.tenant()),
                jdbc.queryForObject("SELECT count(*) FROM crm.sales_checkout_receipt WHERE tenant_id=?",Integer.class,f.tenant()),
                jdbc.queryForObject("SELECT count(*) FROM crm.sales_order_qr_reference WHERE tenant_id=?",Integer.class,f.tenant()),
                jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id=?",Integer.class,f.tenant()));
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            if(!latch.await(20,TimeUnit.SECONDS))
                throw new IllegalStateException("Timed out awaiting transaction barrier");
        } catch(InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private void awaitPostgresBlock(int backendPid) throws InterruptedException {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        do {
            Integer blockedBy=jdbc.queryForObject(
                    "SELECT cardinality(pg_blocking_pids(?))",Integer.class,backendPid);
            if(blockedBy!=null && blockedBy>0)return;
            Thread.sleep(25);
        } while(System.nanoTime()<deadline);
        fail("Second transaction never reached a PostgreSQL row-lock wait");
    }

    @Test void qrMvpSuspendOrDeleteVersusCheckoutBothCommitOrders() throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                    .toLowerCase().contains("postgresql"));
        }
        // Actual IAM owner commands, four deterministic commit orderings.
        for(boolean delete:List.of(false,true)) {
            for(boolean revokeFirst:List.of(false,true)) {
                var f=setup();
                var buyer=mvpBuyer(true);
                var admin=platformAdmin();
                String requestKey=key(),deleteKey=key();
                List<Integer> before=salesEffects(f);
                var tx=new TransactionTemplate(transactions);
                var firstApplied=new CountDownLatch(1);
                var firstCommit=new CountDownLatch(1);
                var secondPid=new CompletableFuture<Integer>();
                Runnable revoke=()->{
                    if(delete)accountDeletion.deleteAccount(admin,buyer.userId(),deleteKey);
                    else accountStatus.suspendAccount(admin,buyer.userId());
                };
                Runnable checkout=()->buy(f,buyer,2,0,new BigDecimal("250"),requestKey);
                Runnable firstOperation=revokeFirst?revoke:checkout;
                Runnable secondOperation=revokeFirst?checkout:revoke;
                try(var pool=Executors.newFixedThreadPool(2)) {
                    var first=pool.submit(()->tx.execute(status->{
                        firstOperation.run();
                        firstApplied.countDown();
                        awaitLatch(firstCommit);
                        return true;
                    }));
                    try {
                        assertThat(firstApplied.await(10,TimeUnit.SECONDS)).isTrue();
                        var second=pool.submit(()->tx.execute(status->{
                            secondPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                            secondOperation.run();
                            return true;
                        }));
                        awaitPostgresBlock(secondPid.get(10,TimeUnit.SECONDS));
                        firstCommit.countDown();
                        assertThat(first.get(30,TimeUnit.SECONDS)).isTrue();
                        if(revokeFirst) {
                            assertThatThrownBy(()->second.get(30,TimeUnit.SECONDS))
                                    .isInstanceOf(ExecutionException.class)
                                    .hasCauseInstanceOf(SecurityException.class);
                            assertThat(salesEffects(f)).isEqualTo(before);
                        } else {
                            assertThat(second.get(30,TimeUnit.SECONDS)).isTrue();
                            assertThat(salesEffects(f)).containsExactly(1,1,1,1,1,0);
                            assertThat(jdbc.queryForObject("""
                                    SELECT count(*) FROM crm.sales_order
                                    WHERE tenant_id=? AND buyer_user_id=? AND status='PLACED'
                                      AND total_amount=500 AND currency='KZT'
                                    """,Integer.class,f.tenant(),buyer.userId())).isEqualTo(1);
                        }
                    } finally {
                        firstCommit.countDown();
                    }
                }
                assertThat(jdbc.queryForObject("SELECT status FROM public.iam_user_account WHERE id=?",
                        String.class,buyer.userId())).isEqualTo(delete?"DELETED":"SUSPENDED");
                List<Integer> after=salesEffects(f);
                assertThatThrownBy(()->buy(f,buyer,2,0,new BigDecimal("250"),requestKey))
                        .isInstanceOf(SecurityException.class);
                assertThatThrownBy(()->buy(f,buyer,2,0,new BigDecimal("250"),key()))
                        .isInstanceOf(SecurityException.class);
                assertThat(salesEffects(f)).isEqualTo(after);
            }
        }
    }

    @Test void decFul01QrCheckoutPersistsPickupProofRequiredBeforePreparation() {
        var f=setup();
        UUID id=buy(f,mvpBuyer(true),2,0,new BigDecimal("250.0000"),key()).order().orderId();
        assertThat(jdbc.queryForObject("""
            SELECT fulfillment_mode FROM crm.sales_order WHERE tenant_id=? AND id=?
            """,String.class,f.tenant(),id)).isEqualTo("PICKUP_PROOF_REQUIRED");
        assertThat(jdbc.queryForObject("""
            SELECT status FROM crm.sales_order WHERE tenant_id=? AND id=?
            """,String.class,f.tenant(),id)).isEqualTo("PLACED");
    }

    @Test void decFul01RegularCheckoutRetainsHistoricalStandardChannel() {
        var f=setup();
        UUID id=auto.checkout(f.slug(),email(),key(),
                List.of(new AutoOrderService.Line(f.offer(),2))).order().orderId();
        assertThat(jdbc.queryForObject("""
            SELECT fulfillment_mode FROM crm.sales_order WHERE tenant_id=? AND id=?
            """,String.class,f.tenant(),id)).isEqualTo("STANDARD");
    }

    @Test void decFul01PostgresRejectsDowngradingQrOrderFulfillmentMode() throws Exception {
        try(var c=dataSource.getConnection()){
            Assumptions.assumeTrue(c.getMetaData().getDatabaseProductName().toLowerCase()
                .contains("postgresql"));
        }
        var f=setup();
        UUID id=buy(f,mvpBuyer(true),1,0,new BigDecimal("250.0000"),key()).order().orderId();
        assertThatThrownBy(()->jdbc.update("""
            UPDATE crm.sales_order SET fulfillment_mode='STANDARD'
            WHERE tenant_id=? AND id=?
            """,f.tenant(),id)).hasMessageContaining("SALES_FULFILLMENT_MODE_IMMUTABLE");
        assertThat(jdbc.queryForObject("""
            SELECT fulfillment_mode FROM crm.sales_order WHERE tenant_id=? AND id=?
            """,String.class,f.tenant(),id)).isEqualTo("PICKUP_PROOF_REQUIRED");
    }

    @Test void qr03AcceptedCurrentPriceCreatesOnePlacedOrderWithEmailIdentity() {
        var f=setup();
        var placed=buy(f,mvpBuyer(true),3,0,new BigDecimal("250.0000"),key());
        UUID id=placed.order().orderId();
        assertThat(placed.order().status()).isEqualTo("PLACED");
        assertThat(orders(f)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT total_amount FROM crm.sales_order
                WHERE tenant_id=? AND id=?
                """,BigDecimal.class,f.tenant(),id)).isEqualByComparingTo("750");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order
                WHERE tenant_id=? AND id=? AND buyer_user_id IS NOT NULL
                  AND pending_email_identity_id IS NOT NULL
                """,Integer.class,f.tenant(),id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order_line
                WHERE tenant_id=? AND order_id=? AND offer_id=?
                  AND quantity=3 AND unit_price_snapshot=250
                  AND catalog_item_id_snapshot=?
                """,Integer.class,f.tenant(),id,f.offer(),f.item())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order_status_event
                WHERE tenant_id=? AND order_id=? AND event_type='PLACED'
                """,Integer.class,f.tenant(),id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id=?
                """,Integer.class,f.tenant())).isZero();
    }

    @Test void qr03SellerPriceChangeRejectsStaleAcceptanceBeforeBuyerProvisioning() {
        var f=setup();var buyer=mvpBuyer(true);String requestKey=key();
        var updated=sellerOffers.updatePrice(f.seller(),f.tenant(),f.offer(),
                "QR Commercial Item",new BigDecimal("310"),"KZT",0L);
        assertThat(updated.rowVersion()).isEqualTo(1);
        assertThatThrownBy(()->buy(f,buyer,2,0,new BigDecimal("250"),requestKey))
                .hasMessage("PRICE_RECONFIRM_REQUIRED");
        assertThat(orders(f)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_checkout_receipt WHERE tenant_id=?
                """,Integer.class,f.tenant())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_email_identity WHERE id=? AND user_id=?
                """,Integer.class,buyer.emailId(),buyer.userId())).isEqualTo(1);
        var accepted=buy(f,buyer,2,1,new BigDecimal("310"),requestKey);
        assertThat(accepted.order().status()).isEqualTo("PLACED");
        assertThat(orders(f)).isEqualTo(1);
    }

    @Test void xdPublishedQrPriceVsCheckoutBothCommitOrdersPg() throws Exception {
        xdSellerCheckoutRace("PRICE",false);
        xdSellerCheckoutRace("PRICE",true);
    }

    @Test void xdPublishedQrHideVsCheckoutBothCommitOrdersPg() throws Exception {
        xdSellerCheckoutRace("HIDE",false);
        xdSellerCheckoutRace("HIDE",true);
    }

    @Test void xdPublishedQrRevokeVsCheckoutBothCommitOrdersPg() throws Exception {
        xdSellerCheckoutRace("REVOKE",false);
        xdSellerCheckoutRace("REVOKE",true);
    }

    // Fixed owner-table inventory. Compare contents, not merely row counts.
    // These fixtures exercise service commands, not HTTP or signed JWT validation.
    private java.util.Map<String,List<String>> xdCheckoutFingerprints(Fixture f) {
        var result=new java.util.TreeMap<String,List<String>>();
        for(String table:List.of("crm.sales_order","crm.sales_order_line","crm.sales_order_status_event",
                "crm.sales_checkout_receipt","crm.sales_order_qr_reference","crm.sales_accepted_quote",
                "crm.inv_stock_balance","crm.inv_stock_reservation","crm.inv_stock_movement",
                "crm.int_canonical_fact")){
            result.put(table,jdbc.queryForList("SELECT md5(to_jsonb(t)::text) AS fingerprint FROM "+table+
                " t WHERE tenant_id=? ORDER BY fingerprint",String.class,f.tenant()));
        }
        return result;
    }

    private java.util.Map<String,List<String>> xdSellerFingerprints(Fixture f) {
        var result=new java.util.TreeMap<String,List<String>>();
        for(String table:List.of("crm.cat_item","crm.store_front","crm.store_offer",
                "crm.store_offer_price_revision","crm.store_offer_qr_ref","crm.store_offer_qr_receipt",
                "crm.store_offer_commercial_context")){
            result.put(table,jdbc.queryForList("SELECT md5(to_jsonb(t)::text) AS fingerprint FROM "+table+
                " t WHERE tenant_id=? ORDER BY fingerprint",String.class,f.tenant()));
        }
        return result;
    }

    private void xdSellerCheckoutRace(String action,boolean sellerFirst) throws Exception {
        try(var c=dataSource.getConnection()){
            Assumptions.assumeTrue("PostgreSQL".equals(c.getMetaData().getDatabaseProductName()));
        }
        var f=setup();
        var buyer=mvpBuyer(true);
        String requestKey=key(),qrKey=key();
        var before=xdCheckoutFingerprints(f);
        var sellerBefore=xdSellerFingerprints(f);
        var accepted=new java.util.concurrent.atomic.AtomicReference<AutoOrderService.CheckoutResult>();
        var firstCheckoutSnapshot=new java.util.concurrent.atomic.AtomicReference<java.util.Map<String,List<String>>>();
        var firstSellerSnapshot=new java.util.concurrent.atomic.AtomicReference<java.util.Map<String,List<String>>>();
        Runnable checkout=()->{
            accepted.set(buy(f,buyer,2,0,new BigDecimal("250"),requestKey));
            firstCheckoutSnapshot.set(xdCheckoutFingerprints(f));
        };
        Runnable change=()->{
            switch(action){
                case "PRICE" -> assertThat(sellerOffers.updatePrice(f.seller(),f.tenant(),f.offer(),
                    "Revised QR item",new BigDecimal("310"),"KZT",0).rowVersion()).isEqualTo(1);
                case "HIDE" -> assertThat(sellerOffers.hide(f.seller(),f.tenant(),f.offer(),0).state().name()).isEqualTo("HIDDEN");
                case "REVOKE" -> assertThat(qr.revoke(f.seller(),f.tenant(),f.offer(),1,0,qrKey).state().name()).isEqualTo("REVOKED");
                default -> throw new AssertionError("Unexpected fixture operation");
            }
            firstSellerSnapshot.set(xdSellerFingerprints(f));
        };
        String rejected=switch(action){
            case "PRICE" -> "PRICE_RECONFIRM_REQUIRED";
            case "HIDE" -> "Offer unavailable or SKU not a published PRODUCT";
            case "REVOKE" -> "QR_UNAVAILABLE";
            default -> throw new AssertionError("Unexpected fixture operation");
        };
        var tx=new TransactionTemplate(transactions);
        var held=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var holderPid=new CompletableFuture<Integer>();
        var waiterPid=new CompletableFuture<Integer>();
        try(var pool=Executors.newFixedThreadPool(2)){
            try{
                var first=pool.submit(()->tx.execute(status->{
                    holderPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    (sellerFirst?change:checkout).run();
                    held.countDown();
                    awaitLatch(release);
                    return true;
                }));
                assertThat(held.await(10,TimeUnit.SECONDS)).isTrue();
                var second=pool.submit(()->tx.execute(status->{
                    waiterPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    (sellerFirst?checkout:change).run();
                    return true;
                }));
                int holder=holderPid.get(10,TimeUnit.SECONDS),waiter=waiterPid.get(10,TimeUnit.SECONDS);
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
                boolean blocked=false;
                while(System.nanoTime()<deadline){
                    blocked=Boolean.TRUE.equals(jdbc.queryForObject("SELECT CAST(? AS INTEGER)=ANY(pg_blocking_pids(?))",
                        Boolean.class,holder,waiter));
                    if(blocked)break;
                    Thread.sleep(20);
                }
                assertThat(blocked).as(action+" / actual checkout-seller lock ordering").isTrue();
                release.countDown();
                assertThat(first.get(30,TimeUnit.SECONDS)).isTrue();
                if(sellerFirst){
                    assertThatThrownBy(()->second.get(30,TimeUnit.SECONDS))
                        .isInstanceOf(ExecutionException.class).hasRootCauseMessage(rejected);
                    assertThat(accepted.get()).isNull();
                    assertThat(xdCheckoutFingerprints(f)).isEqualTo(before);
                    assertThat(salesEffects(f)).containsExactly(0,0,0,0,0,0);
                }else{
                    assertThat(second.get(30,TimeUnit.SECONDS)).isTrue();
                    assertThat(xdCheckoutFingerprints(f)).isEqualTo(firstCheckoutSnapshot.get());
                    assertThat(salesEffects(f)).containsExactly(1,1,1,1,1,0);
                }
            }finally{release.countDown();}
        }
        assertThat(xdSellerFingerprints(f)).isEqualTo(firstSellerSnapshot.get());
        assertThat(xdSellerFingerprints(f)).isNotEqualTo(sellerBefore);
        var committed=xdCheckoutFingerprints(f);
        var sellerCommitted=xdSellerFingerprints(f);
        // A changed offer or revoked alias must never create a second order on stale terms.
        assertThatThrownBy(()->buy(f,buyer,2,0,new BigDecimal("250"),key()))
            .hasMessage(rejected);
        if(!sellerFirst){
            var original=accepted.get();
            UUID order=original.order().orderId();
            assertThat(jdbc.queryForObject("SELECT total_amount FROM crm.sales_order WHERE tenant_id=? AND id=?",
                BigDecimal.class,f.tenant(),order)).isEqualByComparingTo("500");
            assertThat(jdbc.queryForObject("SELECT currency FROM crm.sales_order WHERE tenant_id=? AND id=?",
                String.class,f.tenant(),order)).isEqualTo("KZT");
            assertThat(jdbc.queryForObject("SELECT unit_price_snapshot FROM crm.sales_order_line WHERE tenant_id=? AND order_id=?",
                BigDecimal.class,f.tenant(),order)).isEqualByComparingTo("250");
            assertThat(jdbc.queryForObject("SELECT title_snapshot FROM crm.sales_order_line WHERE tenant_id=? AND order_id=?",
                String.class,f.tenant(),order)).isEqualTo("QR Commercial Item");
            assertThat(jdbc.queryForObject("SELECT quantity FROM crm.sales_order_line WHERE tenant_id=? AND order_id=?",
                Integer.class,f.tenant(),order)).isEqualTo(2);
            assertThat(buy(f,buyer,2,0,new BigDecimal("250"),requestKey).order().orderId()).isEqualTo(order);
            var own=orderQr.readOwn(buyer.actor(),storedOrderRef(f,order));
            assertThat(own.totalAmount()).isEqualByComparingTo("500");
            assertThat(own.lines().getFirst().unitPrice()).isEqualByComparingTo("250");
        }
        assertThat(xdCheckoutFingerprints(f)).isEqualTo(committed);
        assertThat(xdSellerFingerprints(f)).isEqualTo(sellerCommitted);
        if(sellerFirst && "PRICE".equals(action)){
            var fresh=buy(f,buyer,2,1,new BigDecimal("310"),requestKey);
            assertThat(jdbc.queryForObject("SELECT total_amount FROM crm.sales_order WHERE tenant_id=? AND id=?",
                BigDecimal.class,f.tenant(),fresh.order().orderId())).isEqualByComparingTo("620");
            assertThat(jdbc.queryForObject("SELECT unit_price_snapshot FROM crm.sales_order_line WHERE tenant_id=? AND order_id=?",
                BigDecimal.class,f.tenant(),fresh.order().orderId())).isEqualByComparingTo("310");
            assertThat(salesEffects(f)).containsExactly(1,1,1,1,1,0);
        }
    }

    @Test void qr03RevokeBlocksNewCheckoutYetExactCommittedReplayWorks() {
        var f=setup();var buyer=mvpBuyer(true);String requestKey=key();
        var first=buy(f,buyer,1,0,new BigDecimal("250"),requestKey);
        qr.revoke(f.seller(),f.tenant(),f.offer(),0,
                "QCO_"+UUID.randomUUID().toString().replace("-",""));
        assertThat(buy(f,buyer,1,0,new BigDecimal("250"),requestKey).order().orderId())
                .isEqualTo(first.order().orderId());
        assertThatThrownBy(()->buy(f,buyer,1,0,new BigDecimal("250"),key()))
                .hasMessage("QR_UNAVAILABLE");
        assertThat(orders(f)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_checkout_receipt WHERE tenant_id=?
                """,Integer.class,f.tenant())).isEqualTo(1);
    }

    @Test void qr03CheckoutSharesSellerReceiptNamespaceWithNonQrMode() {
        var f=setup();String buyer=email(),requestKey=key();var verifiedBuyer=mvpBuyer(true);
        var first=auto.checkout(f.slug(),buyer,requestKey,
                List.of(new AutoOrderService.Line(f.offer(),1)));
        assertThatThrownBy(()->buy(f,verifiedBuyer,1,0,new BigDecimal("250"),requestKey))
                .hasMessageContaining("Idempotency key reused");
        assertThat(orders(f)).isEqualTo(1);
        var another=setup();String secondBuyer=email(),secondKey=key();
        var second=buy(another,mvpBuyer(true),1,0,new BigDecimal("250"),secondKey);
        assertThatThrownBy(()->auto.checkout(another.slug(),secondBuyer,secondKey,
                List.of(new AutoOrderService.Line(another.offer(),1))))
                .hasMessageContaining("Idempotency key reused");
        assertThat(orders(another)).isEqualTo(1);
        assertThat(first.order().orderId()).isNotEqualTo(second.order().orderId());
    }

    @Test void qr03WrongQuantityOrCurrencyOrUnpublishedOfferCannotCreateOrder() {
        var f=setup();var buyer=mvpBuyer(true);
        assertThatThrownBy(()->buy(f,buyer,0,0,new BigDecimal("250"),key()))
                .hasMessage("QTY_INVALID");
        assertThatThrownBy(()->qrCheckout.checkoutVerified(buyer.actor(),f.offerRef(),1,0,
                new BigDecimal("250"),"USD",key()))
                .hasMessage("PUBLIC_MARKET_CURRENCY_NOT_ALLOWED");
        jdbc.update("""
                UPDATE crm.store_offer SET state='HIDDEN',row_version=row_version+1
                WHERE tenant_id=? AND id=?
                """,f.tenant(),f.offer());
        assertThatThrownBy(()->buy(f,buyer,1,0,new BigDecimal("250"),key()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(orders(f)).isZero();
    }

    @Test void qr03ConcurrentSameKeyHasOneOrderInRealPostgres() throws Exception {
        try(var c=dataSource.getConnection()) {
            Assumptions.assumeTrue(c.getMetaData().getDatabaseProductName()
                    .toLowerCase().contains("postgresql"));
        }
        var f=setup();var buyer=mvpBuyer(true);String requestKey=key();
        var start=new CountDownLatch(1);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var one=pool.submit(()->{
                start.await(10,TimeUnit.SECONDS);
                return buy(f,buyer,2,0,new BigDecimal("250"),requestKey);
            });
            var two=pool.submit(()->{
                start.await(10,TimeUnit.SECONDS);
                return buy(f,buyer,2,0,new BigDecimal("250"),requestKey);
            });
            start.countDown();
            assertThat(one.get(30,TimeUnit.SECONDS).order().orderId())
                    .isEqualTo(two.get(30,TimeUnit.SECONDS).order().orderId());
        }
        assertThat(orders(f)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_checkout_receipt WHERE tenant_id=?
                """,Integer.class,f.tenant())).isEqualTo(1);
    }

    // QR-03B: durable order reference, but no buyer read without a verified
    // IAM email identity AND the SALES buyer_user_id association.
    private record EmailProof(UUID challengeId,String token) {}
    private EmailProof proof(String rawEmail) {
        String normalized=crypto.normalize(rawEmail);
        return jdbc.query("""
                SELECT c.id,c.token_envelope FROM public.iam_email_verification_challenge c
                JOIN public.iam_email_identity e ON e.id=c.email_identity_id
                WHERE e.lookup_hmac=? ORDER BY c.created_at DESC,c.id DESC
                """,rs->{
                    if(!rs.next())throw new IllegalStateException("No IAM email challenge");
                    return new EmailProof(rs.getObject(1,UUID.class),
                            crypto.decrypt(rs.getBytes(2)));
                },crypto.lookup(normalized));
    }
    private VerifiedActor verifyBuyer(String email) {
        EmailProof token=proof(email);
        UUID user=auto.verifyEmail(token.challengeId(),token.token());
        // Synthetic test-only bridge. Email verification does not mint OIDC.
        // The separate production OIDC link remains a release gate.
        jdbc.update("""
                UPDATE public.iam_user_account
                SET external_subject=?,status='ACTIVE',row_version=row_version+1
                WHERE id=?
                ""","qr03b-synthetic-oidc-"+UUID.randomUUID(),user);
        return verified(user);
    }
    private String storedOrderRef(Fixture f,UUID order) {
        return jdbc.queryForObject("""
                SELECT public_ref FROM crm.sales_order_qr_reference
                WHERE tenant_id=? AND order_id=? AND state='ACTIVE'
                """,String.class,f.tenant(),order);
    }

    @Test void qr03bPlacedOrderCreatesLocatorButEmailOnlyBuyerCannotRead() {
        var f=setup();
        String buyerEmail=email();
        var created=standard(f,buyerEmail,3,key());
        UUID orderId=created.order().orderId();
        String ref=storedOrderRef(f,orderId);
        assertThat(ref).hasSize(32);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order_qr_reference
                WHERE tenant_id=? AND order_id=? AND state='ACTIVE'
                """,Integer.class,f.tenant(),orderId)).isEqualTo(1);
        // Verified OIDC seller without an email proof is NOT this buyer.
        assertThatThrownBy(()->orderQr.readOwn(f.seller(),ref))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->orderQr.ownReference(f.seller(),f.tenant(),orderId))
                .isInstanceOf(SecurityException.class);
        VerifiedActor buyer=verifyBuyer(buyerEmail);
        var own=orderQr.ownReference(buyer,f.tenant(),orderId);
        assertThat(own.publicRef()).isEqualTo(ref);
        assertThat(orderQr.ownReference(buyer,f.tenant(),orderId)).isEqualTo(own);
        var detail=orderQr.readOwn(buyer,ref);
        assertThat(detail.orderId()).isEqualTo(orderId);
        assertThat(detail.status()).isEqualTo("PLACED");
        assertThat(detail.totalAmount()).isEqualByComparingTo("750.0000");
        assertThat(detail.currency()).isEqualTo("KZT");
        assertThat(detail.lines()).hasSize(1);
        assertThat(detail.lines().getFirst().quantity()).isEqualTo(3);
        assertThat(detail.lines().getFirst().unitPrice()).isEqualByComparingTo("250");
        assertThat(detail.events()).extracting(
                SalesOrderQrReferenceService.StatusEvent::eventType)
                .containsExactly("PLACED");
        assertThat(detail.toString()).doesNotContain(buyerEmail, "pending_email_identity_id");
    }

    @Test void qr03bCrossBuyerAndCrossTenantStaffCannotReadOrReprint() {
        var a=setup();
        var b=setup();
        String oneEmail=email(),twoEmail=email();
        var aOrder=standard(a,oneEmail,1,key());
        standard(b,twoEmail,1,key());
        String ref=storedOrderRef(a,aOrder.order().orderId());
        VerifiedActor owner=verifyBuyer(oneEmail);
        VerifiedActor stranger=verifyBuyer(twoEmail);
        assertThat(orderQr.readOwn(owner,ref).orderId())
                .isEqualTo(aOrder.order().orderId());
        assertThatThrownBy(()->orderQr.readOwn(stranger,ref))
                .isInstanceOf(SecurityException.class).hasMessage("ORDER_NOT_ACCESSIBLE");
        assertThatThrownBy(()->orderQr.ownReference(stranger,a.tenant(),
                aOrder.order().orderId()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->orderQr.readSeller(b.seller(),a.tenant(),ref))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->orderQr.readSeller(b.seller(),b.tenant(),ref))
                .isInstanceOf(SecurityException.class).hasMessage("ORDER_NOT_ACCESSIBLE");
        assertThat(orderQr.readSeller(a.seller(),a.tenant(),ref).orderId())
                .isEqualTo(aOrder.order().orderId());
        assertThat(orderQr.sellerReprint(a.seller(),a.tenant(),
                aOrder.order().orderId()).publicRef()).isEqualTo(ref);
    }

    @Test void qr03bRotationInvalidatesOldRefButDoesNotTouchOrderOrStock() {
        var f=setup();
        String buyerEmail=email();
        var placed=standard(f,buyerEmail,2,key());
        VerifiedActor buyer=verifyBuyer(buyerEmail);
        UUID id=placed.order().orderId();
        var initial=orderQr.ownReference(buyer,f.tenant(),id);
        var rotated=orderQr.rotateOwned(buyer,f.tenant(),id,initial.publicRef(),initial.rowVersion());
        assertThat(rotated.publicRef()).isNotEqualTo(initial.publicRef());
        assertThat(rotated.generation()).isEqualTo(2);
        assertThatThrownBy(()->orderQr.readOwn(buyer,initial.publicRef()))
                .isInstanceOf(SecurityException.class);
        assertThat(orderQr.readOwn(buyer,rotated.publicRef()).status())
                .isEqualTo("PLACED");
        assertThatThrownBy(()->orderQr.rotateOwned(buyer,f.tenant(),id,
                initial.publicRef(),initial.rowVersion()))
                .isInstanceOf(CommercialConflictException.class)
                .hasMessage("ORDER_QR_VERSION_CONFLICT");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order_qr_reference
                WHERE tenant_id=? AND order_id=? AND state='ACTIVE'
                """,Integer.class,f.tenant(),id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.audit_event
                WHERE tenant_id=? AND entity_id=? AND action_code='ORDER_QR_ROTATED'
                """,Integer.class,f.tenant(),id)).isEqualTo(1);
        assertThat(orders(f)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id=?
                """,Integer.class,f.tenant())).isZero();
    }

    @Test void qr03bLegacyOrderGetsOneReferenceOnlyAfterBuyerProof() {
        var f=setup();
        String buyerEmail=email();
        var placed=standard(f,buyerEmail,1,key());
        UUID id=placed.order().orderId();
        // Simulate the pre-migration legacy row: no order QR existed then.
        jdbc.update("""
                DELETE FROM crm.sales_order_qr_reference
                WHERE tenant_id=? AND order_id=?
                """,f.tenant(),id);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order_qr_reference
                WHERE tenant_id=? AND order_id=?
                """,Integer.class,f.tenant(),id)).isZero();
        assertThatThrownBy(()->orderQr.ownReference(f.seller(),f.tenant(),id))
                .isInstanceOf(SecurityException.class);
        VerifiedActor buyer=verifyBuyer(buyerEmail);
        var generated=orderQr.ownReference(buyer,f.tenant(),id);
        assertThat(generated.generation()).isEqualTo(1);
        assertThat(orderQr.ownReference(buyer,f.tenant(),id)).isEqualTo(generated);
        assertThat(storedOrderRef(f,id)).isEqualTo(generated.publicRef());
    }

    @Test void qr03bOrderTimelineReadsHistoricalSnapshotNotCurrentOfferPrice() {
        var f=setup();
        String buyerEmail=email();
        var placed=standard(f,buyerEmail,4,key());
        VerifiedActor buyer=verifyBuyer(buyerEmail);
        String ref=storedOrderRef(f,placed.order().orderId());
        sellerOffers.updatePrice(f.seller(),f.tenant(),f.offer(),
                "New Price",new BigDecimal("430"),"KZT",0L);
        // Synthetic progression validates the readonly timeline projection;
        // it is NOT a claim that seller confirmation/stock were tested here.
        jdbc.update("""
                UPDATE crm.sales_order SET status='CONFIRMED',row_version=row_version+1
                WHERE tenant_id=? AND id=?
                """,f.tenant(),placed.order().orderId());
        jdbc.update("""
                INSERT INTO crm.sales_order_status_event
                 (tenant_id,id,order_id,event_type,occurred_at)
                VALUES (?,?,?,'CONFIRMED',CURRENT_TIMESTAMP)
                """,f.tenant(),UUID.randomUUID(),placed.order().orderId());
        var read=orderQr.readOwn(buyer,ref);
        assertThat(read.status()).isEqualTo("CONFIRMED");
        assertThat(read.events()).extracting(
                SalesOrderQrReferenceService.StatusEvent::eventType)
                .containsExactly("PLACED","CONFIRMED");
        assertThat(read.totalAmount()).isEqualByComparingTo("1000");
        assertThat(read.lines().getFirst().unitPrice()).isEqualByComparingTo("250");
    }

    @Test void qr03bSuspendedBuyerDeniedEvenWithValidRefAndOldOidcActor() {
        var f=setup();
        String buyerEmail=email();
        var placed=standard(f,buyerEmail,1,key());
        VerifiedActor buyer=verifyBuyer(buyerEmail);
        String ref=storedOrderRef(f,placed.order().orderId());
        jdbc.update("""
                UPDATE public.iam_user_account SET status='SUSPENDED'
                WHERE id=?
                """,buyer.userId());
        assertThatThrownBy(()->orderQr.readOwn(buyer,ref))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->orderQr.ownReference(buyer,f.tenant(),
                placed.order().orderId()))
                .isInstanceOf(SecurityException.class);
    }

    @Test void qr03bConcurrentLegacyIssuanceHasOneRefInPostgres() throws Exception {
        try(var c=dataSource.getConnection()){
            Assumptions.assumeTrue(c.getMetaData().getDatabaseProductName()
                    .toLowerCase().contains("postgresql"));
        }
        var f=setup();
        String buyerEmail=email();
        var placed=standard(f,buyerEmail,1,key());
        UUID id=placed.order().orderId();
        VerifiedActor buyer=verifyBuyer(buyerEmail);
        jdbc.update("""
                DELETE FROM crm.sales_order_qr_reference
                WHERE tenant_id=? AND order_id=?
                """,f.tenant(),id);
        var start=new CountDownLatch(1);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            var first=pool.submit(()->{
                start.await(10,TimeUnit.SECONDS);
                return orderQr.ownReference(buyer,f.tenant(),id);
            });
            var second=pool.submit(()->{
                start.await(10,TimeUnit.SECONDS);
                return orderQr.ownReference(buyer,f.tenant(),id);
            });
            start.countDown();
            assertThat(first.get(30,TimeUnit.SECONDS).publicRef())
                    .isEqualTo(second.get(30,TimeUnit.SECONDS).publicRef());
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order_qr_reference
                WHERE tenant_id=? AND order_id=?
                """,Integer.class,f.tenant(),id)).isEqualTo(1);
    }

    @Test void qr03bRegularNonQrCheckoutAlsoCreatesStableOrderReference() {
        var f=setup();
        String buyerEmail=email();
        var placed=auto.checkout(f.slug(),buyerEmail,key(),
                List.of(new AutoOrderService.Line(f.offer(),1)));
        UUID id=placed.order().orderId();
        String ref=storedOrderRef(f,id);
        VerifiedActor buyer=verifyBuyer(buyerEmail);
        assertThat(orderQr.readOwn(buyer,ref).orderId()).isEqualTo(id);
        assertThat(orderQr.ownReference(buyer,f.tenant(),id).publicRef())
                .isEqualTo(ref);
    }


    @Test void qr03bConcurrentRotateAndReadRespectsOrderLockWithoutDeadlock() throws Exception {
        try(var connection=dataSource.getConnection()){
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                    .toLowerCase().contains("postgresql"));
        }
        var f=setup();
        String buyerEmail=email();
        var placed=standard(f,buyerEmail,1,key());
        VerifiedActor buyer=verifyBuyer(buyerEmail);
        UUID orderId=placed.order().orderId();
        var original=orderQr.ownReference(buyer,f.tenant(),orderId);
        var start=new CountDownLatch(1);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            var reader=pool.submit(()->{
                start.await(10,TimeUnit.SECONDS);
                try {
                    return orderQr.readOwn(buyer,original.publicRef()).orderId();
                } catch(SecurityException revoked){
                    return null; // Rotation committed first: valid denial.
                }
            });
            var rotator=pool.submit(()->{
                start.await(10,TimeUnit.SECONDS);
                return orderQr.rotateOwned(buyer,f.tenant(),
                        orderId,original.publicRef(),original.rowVersion());
            });
            start.countDown();
            UUID observed=reader.get(30,TimeUnit.SECONDS);
            assertThat(observed==null||observed.equals(orderId)).isTrue();
            var replacement=rotator.get(30,TimeUnit.SECONDS);
            assertThat(replacement.generation()).isEqualTo(2);
            assertThat(orderQr.readOwn(buyer,replacement.publicRef()).orderId())
                    .isEqualTo(orderId);
        }
        assertThatThrownBy(()->orderQr.readOwn(buyer,original.publicRef()))
                .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order_qr_reference
                WHERE tenant_id=? AND order_id=? AND state='ACTIVE'
                """,Integer.class,f.tenant(),orderId)).isEqualTo(1);
    }

}
