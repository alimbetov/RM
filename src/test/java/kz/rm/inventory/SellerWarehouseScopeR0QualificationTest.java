package kz.rm.inventory;

import kz.rm.iam.*;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.*;

/**
 * SELLER-EDIT-R0: strict warehouse admission for employee receipt/correction.
 * Business writes MUST go through AuthenticatedInventoryCommands; direct SQL
 * here is test fixture construction and independent ledger/oracle reading.
 */
@SpringBootTest(properties = {
        "rm.mvp.service-mode.enabled=true",
        "rm.currency.commerce-admission.enabled=true",
        "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
class SellerWarehouseScopeR0QualificationTest {
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired UserAccountRepository users;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired WarehouseStaffScopeService scopes;
    @Autowired AuthenticatedInventoryCommands inventory;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PlatformTransactionManager manager;
    @Autowired kz.rm.catalog.CatalogItemService catalog;
    @Autowired kz.rm.catalog.CatalogGroupService groups;

    private record Fixture(UUID tenant, UUID staffId, UUID roleId, UUID warehouseA,
                           UUID warehouseB, UUID itemId, VerifiedActor owner, VerifiedActor staff) {}

    private VerifiedActor actor(UUID user) {
        String subject=jdbc.queryForObject("""
                SELECT external_subject FROM public.iam_user_account WHERE id=?
                """,String.class,user);
        JwtDecoder decoder=token->Jwt.withTokenValue(token)
                .header("alg","RS256").subject(subject).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(600)).build();
        return new OidcActorResolver(decoder,users).resolve("seller-edit-r0-synthetic");
    }

    private Fixture setup() {
        var org=organizations.saveAndFlush(new OrganizationEntity(
                UUID.randomUUID(),"Seller warehouse R0 LLP","Service qualification","KZ"));
        UUID tenant=workspaces.saveAndFlush(
                WorkspaceEntity.organization(UUID.randomUUID(),org.getId())).getId();
        UUID ownerId=users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),"r0-owner-"+UUID.randomUUID(),"Owner")).getId();
        UUID staffId=users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),"r0-staff-"+UUID.randomUUID(),"Warehouse employee")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
                UUID.randomUUID(),org.getId(),ownerId,OrganizationMembershipEntity.Role.OWNER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(
                UUID.randomUUID(),org.getId(),staffId,OrganizationMembershipEntity.Role.MEMBER));
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?",tenant);

        String kato=jdbc.queryForObject("""
                SELECT code FROM public.ref_kato_territory
                WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
                """,String.class);
        UUID warehouseA=UUID.randomUUID(),warehouseB=UUID.randomUUID(),itemId=UUID.randomUUID();
        for(UUID warehouse:new UUID[]{warehouseA,warehouseB}) {
            jdbc.update("""
                    INSERT INTO public.org_location
                     (id,workspace_id,location_type,name,kato_code,status,created_at,updated_at,row_version)
                    VALUES (?,?,'WAREHOUSE','R0 warehouse',?,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)
                    """,warehouse,tenant,kato);
        }
        jdbc.update("""
                INSERT INTO crm.cat_item(tenant_id,id,sku,kind,source_locale,state,created_at)
                VALUES (?,?,?,'PRODUCT','ru','PUBLISHED',CURRENT_TIMESTAMP)
                """,tenant,itemId,"R0-"+UUID.randomUUID());

        VerifiedActor owner=actor(ownerId),staff=actor(staffId);
        var role=roles.createRole(owner,tenant,
                "R0_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),
                "Scoped inventory employee");
        roles.grant(owner,tenant,role.id(),DomainPermission.INVENTORY_RECEIVE);
        roles.grant(owner,tenant,role.id(),DomainPermission.INVENTORY_ADJUST);
        roles.assign(owner,tenant,staffId,role.id());
        roles.enable(owner,tenant);
        return new Fixture(tenant,staffId,role.id(),warehouseA,warehouseB,itemId,owner,staff);
    }

    private static String key(){return "r0-"+UUID.randomUUID();}

    private BigDecimal onHand(Fixture f,UUID warehouse) {
        return jdbc.queryForObject("""
                SELECT coalesce(sum(on_hand),0) FROM crm.inv_stock_balance
                WHERE tenant_id=? AND location_id=? AND item_id=?
                """,BigDecimal.class,f.tenant(),warehouse,f.itemId());
    }

    private int movementCount(Fixture f) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_movement
                WHERE tenant_id=? AND item_id=?
                """,Integer.class,f.tenant(),f.itemId());
    }

    private void pgOnly() throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                    .contains("PostgreSQL"),"Requires real PostgreSQL row locks");
        }
    }

    private static void await(CountDownLatch signal) {
        try {
            if(!signal.await(15,TimeUnit.SECONDS))throw new AssertionError("Barrier timed out");
        } catch(InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    @Test void sellerR0ReceiptAndCorrectionRequireAssignedWarehouseDespiteTenantGrants() {
        Fixture f=setup();
        assertThatThrownBy(()->inventory.receive(f.staff(),f.tenant(),f.warehouseA(),
                f.itemId(),key(),new BigDecimal("5")))
                .isInstanceOf(SecurityException.class)
                .hasMessage("WAREHOUSE_SCOPE_REQUIRED");
        assertThatThrownBy(()->inventory.correct(f.staff(),f.tenant(),f.warehouseA(),
                f.itemId(),key(),new BigDecimal("1")))
                .isInstanceOf(SecurityException.class)
                .hasMessage("WAREHOUSE_SCOPE_REQUIRED");
        assertThat(movementCount(f)).isZero();
        assertThat(onHand(f,f.warehouseA())).isEqualByComparingTo("0");

        scopes.assign(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        assertThat(inventory.receive(f.staff(),f.tenant(),f.warehouseA(),f.itemId(),
                key(),new BigDecimal("5")).after()).isEqualByComparingTo("5");
        assertThat(inventory.correct(f.staff(),f.tenant(),f.warehouseA(),f.itemId(),
                key(),new BigDecimal("-1")).after()).isEqualByComparingTo("4");
        assertThat(movementCount(f)).isEqualTo(2);
        assertThat(onHand(f,f.warehouseA())).isEqualByComparingTo("4");

        assertThatThrownBy(()->inventory.receive(f.staff(),f.tenant(),f.warehouseB(),
                f.itemId(),key(),new BigDecimal("7")))
                .isInstanceOf(SecurityException.class)
                .hasMessage("WAREHOUSE_SCOPE_REQUIRED");
        assertThatThrownBy(()->inventory.correct(f.staff(),f.tenant(),f.warehouseB(),
                f.itemId(),key(),new BigDecimal("1")))
                .isInstanceOf(SecurityException.class)
                .hasMessage("WAREHOUSE_SCOPE_REQUIRED");
        assertThat(onHand(f,f.warehouseB())).isEqualByComparingTo("0");
        assertThat(movementCount(f)).isEqualTo(2);
    }

    @Test void sellerR0WarehouseScopeAndRoleRevocationBothBlockNewInventoryWrites() {
        Fixture f=setup();
        scopes.assign(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        inventory.receive(f.staff(),f.tenant(),f.warehouseA(),f.itemId(),key(),
                new BigDecimal("3"));
        scopes.revoke(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        assertThatThrownBy(()->inventory.receive(f.staff(),f.tenant(),f.warehouseA(),
                f.itemId(),key(),new BigDecimal("2")))
                .isInstanceOf(SecurityException.class)
                .hasMessage("WAREHOUSE_SCOPE_REQUIRED");
        assertThatThrownBy(()->inventory.correct(f.staff(),f.tenant(),f.warehouseA(),
                f.itemId(),key(),new BigDecimal("-1")))
                .isInstanceOf(SecurityException.class)
                .hasMessage("WAREHOUSE_SCOPE_REQUIRED");
        scopes.assign(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        roles.revoke(f.owner(),f.tenant(),f.roleId(),DomainPermission.INVENTORY_RECEIVE);
        assertThatThrownBy(()->inventory.receive(f.staff(),f.tenant(),f.warehouseA(),
                f.itemId(),key(),BigDecimal.ONE)).isInstanceOf(SecurityException.class);
        assertThat(movementCount(f)).isEqualTo(1);
        assertThat(onHand(f,f.warehouseA())).isEqualByComparingTo("3");
    }

    @Test void sellerR0AllInventoryMutationsRespectWarehouseAssignment() {
        Fixture f=setup();
        scopes.assign(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        assertThat(inventory.receive(f.staff(),f.tenant(),f.warehouseA(),f.itemId(),
                key(),new BigDecimal("10")).after()).isEqualByComparingTo("10");

        assertThatThrownBy(()->inventory.writeOff(f.staff(),f.tenant(),
                f.warehouseB(),f.itemId(),key(),BigDecimal.ONE,
                InventoryMovementService.WriteOffCause.DAMAGE))
                .isInstanceOf(SecurityException.class).hasMessage("WAREHOUSE_SCOPE_REQUIRED");
        assertThatThrownBy(()->inventory.transfer(f.staff(),f.tenant(),
                f.warehouseA(),f.warehouseB(),f.itemId(),BigDecimal.ONE,key()))
                .isInstanceOf(SecurityException.class).hasMessage("WAREHOUSE_SCOPE_REQUIRED");
        assertThatThrownBy(()->inventory.startStocktake(f.staff(),f.tenant(),
                f.warehouseB(),java.util.List.of(f.itemId()),key()))
                .isInstanceOf(SecurityException.class).hasMessage("WAREHOUSE_SCOPE_REQUIRED");
        assertThat(onHand(f,f.warehouseA())).isEqualByComparingTo("10");
        assertThat(onHand(f,f.warehouseB())).isEqualByComparingTo("0");
        assertThat(movementCount(f)).isEqualTo(1);

        var stocktake=inventory.startStocktake(f.staff(),f.tenant(),f.warehouseA(),
                java.util.List.of(f.itemId()),key());
        long expectedLineVersion=stocktake.lines().getFirst().rowVersion();
        scopes.revoke(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        assertThatThrownBy(()->inventory.recordCount(f.staff(),f.tenant(),
                stocktake.id(),f.itemId(),new BigDecimal("10"),expectedLineVersion))
                .isInstanceOf(SecurityException.class).hasMessage("WAREHOUSE_SCOPE_REQUIRED");
        assertThatThrownBy(()->inventory.postStocktake(f.staff(),f.tenant(),
                stocktake.id(),key()))
                .isInstanceOf(SecurityException.class).hasMessage("WAREHOUSE_SCOPE_REQUIRED");
        assertThatThrownBy(()->inventory.cancelStocktake(f.staff(),f.tenant(),
                stocktake.id()))
                .isInstanceOf(SecurityException.class).hasMessage("WAREHOUSE_SCOPE_REQUIRED");

        scopes.assign(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        inventory.recordCount(f.staff(),f.tenant(),stocktake.id(),f.itemId(),
                new BigDecimal("10"),expectedLineVersion);
        assertThat(inventory.postStocktake(f.staff(),f.tenant(),stocktake.id(),key())
                .status()).isEqualTo("POSTED");

        scopes.assign(f.owner(),f.tenant(),f.warehouseB(),f.staffId());
        inventory.transfer(f.staff(),f.tenant(),f.warehouseA(),f.warehouseB(),
                f.itemId(),new BigDecimal("2"),key());
        inventory.writeOff(f.staff(),f.tenant(),f.warehouseB(),f.itemId(),key(),
                BigDecimal.ONE,InventoryMovementService.WriteOffCause.DAMAGE);
        assertThat(onHand(f,f.warehouseA())).isEqualByComparingTo("8");
        assertThat(onHand(f,f.warehouseB())).isEqualByComparingTo("1");
        assertThat(movementCount(f)).isEqualTo(4);
    }

    @Test void sellerR0ForeignTenantWarehouseAndSkuCannotBeUsedWithOwnGrants() {
        Fixture a=setup(),b=setup();
        scopes.assign(a.owner(),a.tenant(),a.warehouseA(),a.staffId());
        assertThatThrownBy(()->inventory.receive(a.staff(),b.tenant(),b.warehouseA(),
                b.itemId(),key(),BigDecimal.ONE))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->inventory.receive(a.staff(),a.tenant(),b.warehouseA(),
                a.itemId(),key(),BigDecimal.ONE))
                .isInstanceOf(SecurityException.class).hasMessage("WAREHOUSE_SCOPE_REQUIRED");
        assertThatThrownBy(()->inventory.correct(a.staff(),a.tenant(),a.warehouseA(),
                b.itemId(),key(),BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(movementCount(a)).isZero();
        assertThat(movementCount(b)).isZero();
        assertThat(onHand(a,a.warehouseA())).isEqualByComparingTo("0");
        assertThat(onHand(b,b.warehouseA())).isEqualByComparingTo("0");
    }

    @Test void sellerR0PostgresAdmittedReceiptCommitsBeforeWarehouseScopeRevocation() throws Exception {
        pgOnly();
        Fixture f=setup();
        scopes.assign(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        var admitted=new CountDownLatch(1);
        var finish=new CountDownLatch(1);
        var attempted=new CountDownLatch(1);
        var tx=new TransactionTemplate(manager);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var receipt=pool.submit(()->tx.execute(status->{
                inventory.receive(f.staff(),f.tenant(),f.warehouseA(),f.itemId(),
                        key(),new BigDecimal("2"));
                admitted.countDown();
                await(finish);
                return true;
            }));
            assertThat(admitted.await(10,TimeUnit.SECONDS)).isTrue();
            var revoke=pool.submit(()->{
                attempted.countDown();
                scopes.revoke(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
                return true;
            });
            assertThat(attempted.await(5,TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(()->revoke.get(250,TimeUnit.MILLISECONDS))
                        .isInstanceOf(TimeoutException.class);
            } finally {
                finish.countDown();
            }
            assertThat(receipt.get(20,TimeUnit.SECONDS)).isTrue();
            assertThat(revoke.get(20,TimeUnit.SECONDS)).isTrue();
        } finally { finish.countDown(); }
        assertThat(onHand(f,f.warehouseA())).isEqualByComparingTo("2");
        assertThat(movementCount(f)).isEqualTo(1);
        assertThatThrownBy(()->inventory.receive(f.staff(),f.tenant(),f.warehouseA(),
                f.itemId(),key(),BigDecimal.ONE)).isInstanceOf(SecurityException.class);
    }

    @Test void sellerR0PostgresScopeRevocationCommitsBeforeReceiptWithZeroLedger() throws Exception {
        pgOnly();
        Fixture f=setup();
        scopes.assign(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        var locked=new CountDownLatch(1);
        var finish=new CountDownLatch(1);
        var started=new CountDownLatch(1);
        var tx=new TransactionTemplate(manager);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var revoke=pool.submit(()->tx.execute(status->{
                scopes.revoke(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
                locked.countDown();
                await(finish);
                return true;
            }));
            assertThat(locked.await(10,TimeUnit.SECONDS)).isTrue();
            var receipt=pool.submit(()->{
                started.countDown();
                try {
                    inventory.receive(f.staff(),f.tenant(),f.warehouseA(),f.itemId(),
                            key(),BigDecimal.ONE);
                    return true;
                } catch(SecurityException denied) {return false;}
            });
            assertThat(started.await(5,TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(()->receipt.get(250,TimeUnit.MILLISECONDS))
                        .isInstanceOf(TimeoutException.class);
            } finally { finish.countDown(); }
            assertThat(revoke.get(20,TimeUnit.SECONDS)).isTrue();
            assertThat(receipt.get(20,TimeUnit.SECONDS)).isFalse();
        } finally {finish.countDown();}
        assertThat(onHand(f,f.warehouseA())).isEqualByComparingTo("0");
        assertThat(movementCount(f)).isZero();
    }

    @Test void sellerR0PostgresRoleRevocationCommitsBeforeReceiptWithZeroLedger() throws Exception {
        pgOnly();
        Fixture f=setup();
        scopes.assign(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        var locked=new CountDownLatch(1);
        var finish=new CountDownLatch(1);
        var started=new CountDownLatch(1);
        var tx=new TransactionTemplate(manager);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var revoke=pool.submit(()->tx.execute(status->{
                roles.revoke(f.owner(),f.tenant(),f.roleId(),DomainPermission.INVENTORY_RECEIVE);
                locked.countDown();
                await(finish);
                return true;
            }));
            assertThat(locked.await(10,TimeUnit.SECONDS)).isTrue();
            var receipt=pool.submit(()->{
                started.countDown();
                try {
                    inventory.receive(f.staff(),f.tenant(),f.warehouseA(),f.itemId(),
                            key(),BigDecimal.ONE);
                    return true;
                } catch(SecurityException denied) {return false;}
            });
            assertThat(started.await(5,TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(()->receipt.get(250,TimeUnit.MILLISECONDS))
                        .isInstanceOf(TimeoutException.class);
            } finally { finish.countDown(); }
            assertThat(revoke.get(20,TimeUnit.SECONDS)).isTrue();
            assertThat(receipt.get(20,TimeUnit.SECONDS)).isFalse();
        } finally {finish.countDown();}
        assertThat(onHand(f,f.warehouseA())).isEqualByComparingTo("0");
        assertThat(movementCount(f)).isZero();
    }

    private record Composition(UUID itemId,UUID movementId) {}

    private Composition composeOwnerCommands(Fixture f,UUID groupId,String sku,String movementKey) {
        var item=catalog.createDraft(f.staff(),f.tenant(),sku,kz.rm.catalog.CatalogItem.Kind.PRODUCT,
                "ru","R0 composed draft",null);
        groups.assign(f.staff(),f.tenant(),item.id(),groupId,0);
        var priced=catalog.addPriceRevision(f.staff(),f.tenant(),item.id(),
                new BigDecimal("123.4500"),"KZT",Instant.parse("2026-11-01T00:00:00Z"),item.rowVersion());
        assertThat(priced.state()).isEqualTo(kz.rm.catalog.CatalogItem.State.DRAFT);
        assertThat(priced.rowVersion()).isEqualTo(1);
        var movement=inventory.receive(f.staff(),f.tenant(),f.warehouseA(),item.id(),movementKey,
                new BigDecimal("2.5000"));
        assertThat(movement.after()).isEqualByComparingTo("2.5000");
        return new Composition(item.id(),movement.id());
    }

    private UUID prepareComposition(Fixture f) {
        roles.grant(f.owner(),f.tenant(),f.roleId(),DomainPermission.CATALOG_WRITE);
        roles.grant(f.owner(),f.tenant(),f.roleId(),DomainPermission.CATALOG_PRICE_MANAGE);
        scopes.assign(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        return groups.appendNode(f.staff(),f.tenant(),kz.rm.catalog.CatalogItem.Kind.PRODUCT,
                "R0-COMPOSITION","Existing group",null,0).id();
    }

    private void assertComposition(Fixture f,Composition outcome,int expected) {
        UUID tenant=f.tenant(), item=outcome.itemId();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_item WHERE tenant_id=? AND id=?",
                Integer.class,tenant,item)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_item_i18n WHERE tenant_id=? AND item_id=?",
                Integer.class,tenant,item)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_group_assignment WHERE tenant_id=? AND item_id=?",
                Integer.class,tenant,item)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_price WHERE tenant_id=? AND item_id=?",
                Integer.class,tenant,item)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_item_event WHERE tenant_id=? AND item_id=?",
                Integer.class,tenant,item)).isEqualTo(expected*2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                Integer.class,tenant,f.warehouseA(),item)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND item_id=?",
                Integer.class,tenant,item)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_canonical_fact WHERE tenant_id=? AND source_id=? AND source_kind='STOCK_MOVEMENT'",
                Integer.class,tenant,outcome.movementId())).isEqualTo(expected);
    }

    @Test void sellerR0PgExistingOwnerCommandsCommitDraftGroupPriceAndReceiptTogether() throws Exception {
        pgOnly();
        Fixture f=setup(); UUID group=prepareComposition(f);
        var result=new TransactionTemplate(manager).execute(status->
                composeOwnerCommands(f,group,"R0-COMMIT-"+UUID.randomUUID(),key()));
        assertThat(result).isNotNull();
        assertComposition(f,result,1);
        assertThat(jdbc.queryForObject("SELECT state FROM crm.cat_item WHERE tenant_id=? AND id=?",
                String.class,f.tenant(),result.itemId())).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT unit_price FROM crm.cat_price WHERE tenant_id=? AND item_id=?",
                BigDecimal.class,f.tenant(),result.itemId())).isEqualByComparingTo("123.4500");
        assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                BigDecimal.class,f.tenant(),f.warehouseA(),result.itemId())).isEqualByComparingTo("2.5000");
        assertThat(jdbc.queryForObject("SELECT group_id FROM crm.cat_group_assignment WHERE tenant_id=? AND item_id=? AND revision=1",
                UUID.class,f.tenant(),result.itemId())).isEqualTo(group);
    }

    @Test void sellerR0PgExistingOwnerCommandsRollbackDraftGroupPriceReceiptAndFact() throws Exception {
        pgOnly();
        Fixture f=setup(); UUID group=prepareComposition(f);
        String sku="R0-ROLLBACK-"+UUID.randomUUID(), movementKey=key();
        var attempted=new java.util.concurrent.atomic.AtomicReference<Composition>();
        assertThatThrownBy(()->new TransactionTemplate(manager).execute(status->{
            attempted.set(composeOwnerCommands(f,group,sku,movementKey));
            throw new IllegalStateException("R0_FORCED_ROLLBACK_AFTER_OWNER_COMMANDS");
        })).isInstanceOf(IllegalStateException.class).hasMessage("R0_FORCED_ROLLBACK_AFTER_OWNER_COMMANDS");
        assertThat(attempted.get()).isNotNull();
        assertComposition(f,attempted.get(),0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_item WHERE tenant_id=? AND sku=?",
                Integer.class,f.tenant(),sku)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND request_key=?",
                Integer.class,f.tenant(),movementKey)).isZero();
        // Same legitimate owner commands and movement key are usable after rollback.
        var committed=new TransactionTemplate(manager).execute(status->composeOwnerCommands(f,group,sku,movementKey));
        assertThat(committed).isNotNull();
        assertComposition(f,committed,1);
    }


    // Actual PostgreSQL wait-for evidence, not a sleep or a mere unfinished Future.
    private int backendPid() {
        return java.util.Objects.requireNonNull(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
    }

    private void awaitBlockedBy(int waiter,int blocker) throws InterruptedException {
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
        do {
            if(Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT ? = ANY(pg_blocking_pids(?))",Boolean.class,blocker,waiter)))return;
            Thread.sleep(25);
        } while(System.nanoTime()<until);
        throw new AssertionError("Expected PostgreSQL blocker "+blocker+" for backend "+waiter);
    }

    private java.util.List<Integer> compositionFootprint(UUID tenant) {
        // Closed test-only identifier list. Each count is read after the tested TX.
        return java.util.List.of("cat_item","cat_item_i18n","cat_group_assignment","cat_price",
                "cat_item_event","inv_stock_balance","inv_stock_movement","int_canonical_fact")
                .stream().map(table->jdbc.queryForObject("SELECT count(*) FROM crm."+table+" WHERE tenant_id=?",
                        Integer.class,tenant)).toList();
    }

    @Test void sellerR0PgComposedOwnerCommitFencesConcurrentReceiptGrantRevoke() throws Exception {
        pgOnly();
        Fixture f=setup(); UUID group=prepareComposition(f);
        var applied=new CountDownLatch(1); var release=new CountDownLatch(1);
        var writerPid=new java.util.concurrent.CompletableFuture<Integer>();
        var revokePid=new java.util.concurrent.CompletableFuture<Integer>();
        var tx=new TransactionTemplate(manager); tx.setTimeout(30);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var write=pool.submit(()->tx.execute(status->{
                writerPid.complete(backendPid());
                var result=composeOwnerCommands(f,group,"R0-COMPOSE-WIN-"+UUID.randomUUID(),key());
                applied.countDown(); await(release);
                return result;
            }));
            assertThat(applied.await(10,TimeUnit.SECONDS)).isTrue();
            var revoke=pool.submit(()->tx.execute(status->{
                revokePid.complete(backendPid());
                roles.revoke(f.owner(),f.tenant(),f.roleId(),DomainPermission.INVENTORY_RECEIVE);
                return true;
            }));
            awaitBlockedBy(revokePid.get(8,TimeUnit.SECONDS),writerPid.get(8,TimeUnit.SECONDS));
            release.countDown();
            var outcome=write.get(20,TimeUnit.SECONDS);
            assertThat(outcome).isNotNull();
            assertThat(revoke.get(20,TimeUnit.SECONDS)).isTrue();
            assertComposition(f,outcome,1);
            assertThatThrownBy(()->inventory.receive(f.staff(),f.tenant(),f.warehouseA(),
                    outcome.itemId(),key(),BigDecimal.ONE)).isInstanceOf(SecurityException.class);
            assertComposition(f,outcome,1);
        } finally {
            release.countDown(); pool.shutdownNow();
        }
    }

    @Test void sellerR0PgReceiptGrantRevokeWinsAndComposedOwnerWritesRollback() throws Exception {
        pgOnly();
        Fixture f=setup(); UUID group=prepareComposition(f);
        var before=compositionFootprint(f.tenant());
        String sku="R0-REVOKE-WIN-"+UUID.randomUUID(), movementKey=key();
        var revoked=new CountDownLatch(1); var release=new CountDownLatch(1);
        var revokePid=new java.util.concurrent.CompletableFuture<Integer>();
        var writerPid=new java.util.concurrent.CompletableFuture<Integer>();
        var tx=new TransactionTemplate(manager); tx.setTimeout(30);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var revoke=pool.submit(()->tx.execute(status->{
                revokePid.complete(backendPid());
                roles.revoke(f.owner(),f.tenant(),f.roleId(),DomainPermission.INVENTORY_RECEIVE);
                revoked.countDown(); await(release);
                return true;
            }));
            assertThat(revoked.await(10,TimeUnit.SECONDS)).isTrue();
            var write=pool.submit(()->{
                try {
                    tx.execute(status->{
                        writerPid.complete(backendPid());
                        return composeOwnerCommands(f,group,sku,movementKey);
                    });
                    return false;
                } catch(SecurityException denied) { return true; }
            });
            awaitBlockedBy(writerPid.get(8,TimeUnit.SECONDS),revokePid.get(8,TimeUnit.SECONDS));
            release.countDown();
            assertThat(revoke.get(20,TimeUnit.SECONDS)).isTrue();
            assertThat(write.get(20,TimeUnit.SECONDS)).isTrue();
            assertThat(compositionFootprint(f.tenant())).isEqualTo(before);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_item WHERE tenant_id=? AND sku=?",
                    Integer.class,f.tenant(),sku)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND request_key=?",
                    Integer.class,f.tenant(),movementKey)).isZero();
            // Restoring an ordinary grant is a distinct owner action, not a retry bypass.
            roles.grant(f.owner(),f.tenant(),f.roleId(),DomainPermission.INVENTORY_RECEIVE);
            var outcome=tx.execute(status->composeOwnerCommands(f,group,sku,movementKey));
            assertThat(outcome).isNotNull();
            assertComposition(f,outcome,1);
        } finally {
            release.countDown(); pool.shutdownNow();
        }
    }

    private static int movementBucket(UUID tenant,String key) throws Exception {
        // White-box selection of a collision in the existing 64-bucket implementation.
        // The actual owner command still computes and acquires its own lock.
        return Math.floorMod(java.util.Arrays.hashCode(java.security.MessageDigest.getInstance("SHA-256")
                .digest((tenant+":"+key).getBytes(java.nio.charset.StandardCharsets.UTF_8))),64);
    }

    @Test void sellerR0PgGlobalMovementBucketSerializesDifferentTenantsWithoutDataLeak() throws Exception {
        pgOnly();
        Fixture a=setup(), b=setup();
        scopes.assign(a.owner(),a.tenant(),a.warehouseA(),a.staffId());
        scopes.assign(b.owner(),b.tenant(),b.warehouseA(),b.staffId());
        String firstKey=key();
        int bucket=movementBucket(a.tenant(),firstKey);
        String candidate=null;
        for(int n=0;n<4096;n++){
            String k="r0-bucket-"+n;
            if(movementBucket(b.tenant(),k)==bucket){candidate=k;break;}
        }
        assertThat(candidate).isNotNull();
        final String secondKey=candidate;
        var admitted=new CountDownLatch(1); var release=new CountDownLatch(1);
        var aPid=new java.util.concurrent.CompletableFuture<Integer>();
        var bPid=new java.util.concurrent.CompletableFuture<Integer>();
        var tx=new TransactionTemplate(manager); tx.setTimeout(30);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var first=pool.submit(()->tx.execute(status->{
                aPid.complete(backendPid());
                var m=inventory.receive(a.staff(),a.tenant(),a.warehouseA(),a.itemId(),firstKey,new BigDecimal("2"));
                admitted.countDown(); await(release); return m;
            }));
            assertThat(admitted.await(10,TimeUnit.SECONDS)).isTrue();
            var second=pool.submit(()->tx.execute(status->{
                bPid.complete(backendPid());
                return inventory.receive(b.staff(),b.tenant(),b.warehouseA(),b.itemId(),secondKey,new BigDecimal("3"));
            }));
            awaitBlockedBy(bPid.get(8,TimeUnit.SECONDS),aPid.get(8,TimeUnit.SECONDS));
            release.countDown();
            assertThat(first.get(20,TimeUnit.SECONDS).tenantId()).isEqualTo(a.tenant());
            assertThat(second.get(20,TimeUnit.SECONDS).tenantId()).isEqualTo(b.tenant());
            assertThat(onHand(a,a.warehouseA())).isEqualByComparingTo("2");
            assertThat(onHand(b,b.warehouseA())).isEqualByComparingTo("3");
            assertThat(movementCount(a)).isEqualTo(1);
            assertThat(movementCount(b)).isEqualTo(1);
        } finally {
            release.countDown(); pool.shutdownNow();
        }
    }


    @Test void sellerR0PgNumericReceiptTransferAndStocktakeRespectDatabaseBounds() throws Exception {
        pgOnly();
        Fixture f=setup();
        scopes.assign(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        scopes.assign(f.owner(),f.tenant(),f.warehouseB(),f.staffId());
        BigDecimal max=new BigDecimal("999999999999999.9999");
        assertThat(inventory.receive(f.staff(),f.tenant(),f.warehouseA(),f.itemId(),key(),max).after())
                .isEqualByComparingTo(max);
        for(BigDecimal bad:java.util.List.of(new BigDecimal("1000000000000000"),new BigDecimal("1E+15"),
                new BigDecimal("0.00001"),new BigDecimal(java.math.BigInteger.ONE,Integer.MIN_VALUE))) {
            assertThatThrownBy(()->inventory.receive(f.staff(),f.tenant(),f.warehouseA(),f.itemId(),key(),bad))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid stock movement");
            assertThatThrownBy(()->inventory.transfer(f.staff(),f.tenant(),f.warehouseA(),f.warehouseB(),
                    f.itemId(),bad,key())).isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Invalid stock transfer");
        }
        assertThatThrownBy(()->inventory.receive(f.staff(),f.tenant(),f.warehouseA(),f.itemId(),key(),
                new BigDecimal("0.0001"))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Adjustment violates stock or reservations");
        var count=inventory.startStocktake(f.staff(),f.tenant(),f.warehouseA(),java.util.List.of(f.itemId()),key());
        assertThatThrownBy(()->inventory.recordCount(f.staff(),f.tenant(),count.id(),f.itemId(),
                new BigDecimal("1E+15"),count.lines().getFirst().rowVersion()))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid counted physical quantity");
        assertThat(onHand(f,f.warehouseA())).isEqualByComparingTo(max);
        assertThat(onHand(f,f.warehouseB())).isEqualByComparingTo("0");
        assertThat(movementCount(f)).isEqualTo(1);
    }

    private static String keyForBucket(UUID tenant,int bucket,String prefix) throws Exception {
        for(int i=0;i<8192;i++){
            String candidate=prefix+"-"+i;
            if(movementBucket(tenant,candidate)==bucket)return candidate;
        }
        throw new AssertionError("No fixture key for bucket "+bucket);
    }

    private static boolean pgDeadlock(Throwable failure) {
        for(Throwable e=failure;e!=null;e=e.getCause())
            if(e instanceof java.sql.SQLException sql && "40P01".equals(sql.getSQLState()))return true;
        return false;
    }

    @Test void sellerR0PgOppositeBucketCompositionDeadlockRollsBackWholeVictim() throws Exception {
        pgOnly();
        Fixture a=setup(),b=setup(); UUID ga=prepareComposition(a),gb=prepareComposition(b);
        var beforeA=compositionFootprint(a.tenant()); var beforeB=compositionFootprint(b.tenant());
        String ax=keyForBucket(a.tenant(),3,"r0-opposite-a-x"),ay=keyForBucket(a.tenant(),49,"r0-opposite-a-y");
        String bx=keyForBucket(b.tenant(),3,"r0-opposite-b-x"),by=keyForBucket(b.tenant(),49,"r0-opposite-b-y");
        var firstDone=new CountDownLatch(2);
        var tx=new TransactionTemplate(manager); tx.setTimeout(45);
        java.util.concurrent.Callable<java.util.List<Composition>> left=()->{
            try {
                return tx.execute(status->{
                    var one=composeOwnerCommands(a,ga,"R0-OPPOSITE-A1",ax);
                    firstDone.countDown(); await(firstDone);
                    var two=composeOwnerCommands(a,ga,"R0-OPPOSITE-A2",ay);
                    return java.util.List.of(one,two);
                });
            } catch(RuntimeException e){ if(pgDeadlock(e))return null; throw e; }
        };
        java.util.concurrent.Callable<java.util.List<Composition>> right=()->{
            try {
                return tx.execute(status->{
                    var one=composeOwnerCommands(b,gb,"R0-OPPOSITE-B1",by);
                    firstDone.countDown(); await(firstDone);
                    var two=composeOwnerCommands(b,gb,"R0-OPPOSITE-B2",bx);
                    return java.util.List.of(one,two);
                });
            } catch(RuntimeException e){ if(pgDeadlock(e))return null; throw e; }
        };
        var pool=Executors.newFixedThreadPool(2);
        try {
            var fa=pool.submit(left); var fb=pool.submit(right);
            var ra=fa.get(55,TimeUnit.SECONDS); var rb=fb.get(55,TimeUnit.SECONDS);
            assertThat((ra==null?0:1)+(rb==null?0:1)).isEqualTo(1);
            if(ra==null){
                assertThat(compositionFootprint(a.tenant())).isEqualTo(beforeA);
                assertThat(rb).hasSize(2); for(var result:rb)assertComposition(b,result,1);
                ra=tx.execute(status->java.util.List.of(composeOwnerCommands(a,ga,"R0-OPPOSITE-A1",ax),
                        composeOwnerCommands(a,ga,"R0-OPPOSITE-A2",ay)));
                assertThat(ra).hasSize(2); for(var result:ra)assertComposition(a,result,1);
            }else{
                assertThat(compositionFootprint(b.tenant())).isEqualTo(beforeB);
                assertThat(ra).hasSize(2); for(var result:ra)assertComposition(a,result,1);
                rb=tx.execute(status->java.util.List.of(composeOwnerCommands(b,gb,"R0-OPPOSITE-B2",bx),
                        composeOwnerCommands(b,gb,"R0-OPPOSITE-B1",by)));
                assertThat(rb).hasSize(2); for(var result:rb)assertComposition(b,result,1);
            }
        } finally {pool.shutdownNow();}
    }

    @Test void sellerR0PgSameBucketOrderComposesIndependentMultiSkuTransactions() throws Exception {
        pgOnly();
        Fixture a=setup(),b=setup(); UUID ga=prepareComposition(a),gb=prepareComposition(b);
        String ax=keyForBucket(a.tenant(),3,"r0-ordered-a-x"),ay=keyForBucket(a.tenant(),49,"r0-ordered-a-y");
        String bx=keyForBucket(b.tenant(),3,"r0-ordered-b-x"),by=keyForBucket(b.tenant(),49,"r0-ordered-b-y");
        var start=new CountDownLatch(1);
        var tx=new TransactionTemplate(manager); tx.setTimeout(30);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var fa=pool.submit(()->{await(start);return tx.execute(status->java.util.List.of(
                    composeOwnerCommands(a,ga,"R0-ORDERED-A1",ax),composeOwnerCommands(a,ga,"R0-ORDERED-A2",ay)));});
            var fb=pool.submit(()->{await(start);return tx.execute(status->java.util.List.of(
                    composeOwnerCommands(b,gb,"R0-ORDERED-B1",bx),composeOwnerCommands(b,gb,"R0-ORDERED-B2",by)));});
            start.countDown();
            var ra=fa.get(40,TimeUnit.SECONDS);var rb=fb.get(40,TimeUnit.SECONDS);
            assertThat(ra).hasSize(2);assertThat(rb).hasSize(2);
            for(var result:ra)assertComposition(a,result,1);
            for(var result:rb)assertComposition(b,result,1);
        }finally{start.countDown();pool.shutdownNow();}
        // This schedule is limited to disjoint tenant fixtures and two known
        // buckets. It must not be treated as a general batch lock-order proof.
    }


    @Test void sellerR0PgPreparedBucketsPermitOppositeRowOrderWithCurrentGroupFence() throws Exception {
        pgOnly();Fixture a=setup(),b=setup();UUID ga=prepareComposition(a),gb=prepareComposition(b);
        String ax=keyForBucket(a.tenant(),3,"r0-fence-a-x"),ay=keyForBucket(a.tenant(),49,"r0-fence-a-y");
        String bx=keyForBucket(b.tenant(),3,"r0-fence-b-x"),by=keyForBucket(b.tenant(),49,"r0-fence-b-y");
        var tx=new TransactionTemplate(manager);tx.setTimeout(40);
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        var held=new CountDownLatch(1);var release=new CountDownLatch(1);
        var ap=new java.util.concurrent.CompletableFuture<Integer>();var bp=new java.util.concurrent.CompletableFuture<Integer>();
        var pool=Executors.newFixedThreadPool(2);
        try{
            var first=pool.submit(()->tx.execute(status->{
                ap.complete(backendPid());
                inventory.fenceReceiptRequests(a.staff(),a.tenant(),a.warehouseA(),java.util.List.of(ax,ay));
                groups.fenceCurrentGroups(a.staff(),a.tenant(),java.util.List.of(ga));
                held.countDown();await(release);
                return java.util.List.of(composeOwnerCommands(a,ga,"R0-FENCE-A1",ax),
                        composeOwnerCommands(a,ga,"R0-FENCE-A2",ay));
            }));
            await(held);
            var second=pool.submit(()->tx.execute(status->{
                bp.complete(backendPid());
                // Caller gives opposite key order. Owner helper sorts physical buckets.
                inventory.fenceReceiptRequests(b.staff(),b.tenant(),b.warehouseA(),java.util.List.of(by,bx));
                groups.fenceCurrentGroups(b.staff(),b.tenant(),java.util.List.of(gb));
                return java.util.List.of(composeOwnerCommands(b,gb,"R0-FENCE-B1",by),
                        composeOwnerCommands(b,gb,"R0-FENCE-B2",bx));
            }));
            awaitBlockedBy(bp.get(8,TimeUnit.SECONDS),ap.get(8,TimeUnit.SECONDS));
            release.countDown();
            var ra=first.get(30,TimeUnit.SECONDS);var rb=second.get(30,TimeUnit.SECONDS);
            assertThat(ra).hasSize(2);assertThat(rb).hasSize(2);
            for(var r:ra)assertComposition(a,r,1);
            for(var r:rb)assertComposition(b,r,1);
        }finally{release.countDown();pool.shutdownNow();}
    }
    @Test void sellerR0PgReceiptFenceRequiresOwningTransactionGrantScopeAndValidKeys() throws Exception {
        pgOnly();Fixture f=setup();String key=key();var before=compositionFootprint(f.tenant());
        var tx=new TransactionTemplate(manager);
        assertThatThrownBy(()->inventory.fenceReceiptRequests(f.staff(),f.tenant(),f.warehouseA(),java.util.List.of(key)))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        assertThatThrownBy(()->tx.executeWithoutResult(status->inventory.fenceReceiptRequests(
                f.staff(),f.tenant(),f.warehouseA(),java.util.List.of(key))))
                .isInstanceOf(SecurityException.class);
        scopes.assign(f.owner(),f.tenant(),f.warehouseA(),f.staffId());
        assertThatThrownBy(()->tx.executeWithoutResult(status->inventory.fenceReceiptRequests(
                f.staff(),f.tenant(),f.warehouseA(),java.util.List.of("transfer-reserved"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->tx.executeWithoutResult(status->inventory.fenceReceiptRequests(
                f.staff(),f.tenant(),f.warehouseA(),java.util.List.of(key,key))))
                .isInstanceOf(IllegalArgumentException.class);
        tx.executeWithoutResult(status->inventory.fenceReceiptRequests(
                f.staff(),f.tenant(),f.warehouseA(),java.util.List.of(key)));
        assertThat(compositionFootprint(f.tenant())).isEqualTo(before);
        roles.revoke(f.owner(),f.tenant(),f.roleId(),DomainPermission.INVENTORY_RECEIVE);
        assertThatThrownBy(()->tx.executeWithoutResult(status->inventory.fenceReceiptRequests(
                f.staff(),f.tenant(),f.warehouseA(),java.util.List.of(key))))
                .isInstanceOf(SecurityException.class);
        assertThat(compositionFootprint(f.tenant())).isEqualTo(before);
    }

}
