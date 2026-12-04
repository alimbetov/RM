package kz.rm.iam;

import kz.rm.catalog.CatalogGroupService;
import kz.rm.catalog.CatalogItem;
import kz.rm.catalog.CatalogItemService;
import kz.rm.inventory.AuthenticatedInventoryCommands;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={
        "rm.mvp.service-mode.enabled=true",
        "rm.currency.commerce-admission.enabled=true",
        "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
        "RM_IAM_NATIVE_SESSION_KEY_BASE64=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI="
})
class SellerNativeOwnerCompositionR0QualificationTest {
    @Autowired EmailIdentityService emails;
    @Autowired EmailIdentityCrypto crypto;
    @Autowired NativeSessionService sessions;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired WarehouseStaffScopeService scopes;
    @Autowired TenantEmployeeSeparationService separation;
    @Autowired TenantMemberEnrollmentService enrollment;
    @Autowired CatalogItemService catalog;
    @Autowired CatalogGroupService groups;
    @Autowired TenantAuthorization authorization;
    @Autowired kz.rm.catalog.CatalogQueryService previewCatalog;
    @Autowired org.springframework.core.env.Environment importEnvironment;
    @Autowired AuthenticatedInventoryCommands inventory;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PlatformTransactionManager manager;
    @Autowired kz.rm.organization.TenantCurrencyPolicyService currencies;
    @Autowired kz.rm.security.kms.TenantKeyService tenantKeys;
    @Autowired kz.rm.storefront.StorefrontManagementService stores;
    @Autowired kz.rm.storefront.StorefrontOfferService offers;
    @Autowired kz.rm.autoorder.AutoOrderService checkout;
    @Autowired kz.rm.sales.AuthenticatedSalesCommands sales;

    private record Account(UUID id,String token) {
        @Override public String toString(){return "Account[REDACTED]";}
    }
    private record Proof(UUID id,String token) {
        @Override public String toString(){return "Proof[REDACTED]";}
    }
    private record Fixture(UUID tenant,UUID warehouse,UUID role,UUID group,Account owner,Account staff) {}
    private record MemberFence(UUID id,String state,long version) {}
    private record Outcome(UUID item,UUID movement) {}
    private void pgOnly() throws Exception {
        try(var c=dataSource.getConnection()){
            Assumptions.assumeTrue(c.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
    }
    private Account register(){
        String email="r0-native-"+UUID.randomUUID()+"@example.kz",password="R0 native fixture password 123";
        emails.registerNativeEmail(email);
        Proof proof=jdbc.query("""
            SELECT c.id,c.token_envelope FROM public.iam_email_verification_challenge c
            JOIN public.iam_email_identity e ON e.id=c.email_identity_id
            WHERE e.active_lookup_hmac=? AND c.purpose='NATIVE_REGISTRATION'
            """,rs->{if(!rs.next())throw new AssertionError("Missing fixture proof");
                return new Proof(rs.getObject(1,UUID.class),crypto.decrypt(rs.getBytes(2)));},crypto.lookup(email));
        emails.confirmNativeRegistration(proof.id(),proof.token(),password);
        String token=sessions.login(email,password).token();
        UUID id=sessions.withActor(token,VerifiedActor::userId);
        return new Account(id,token);
    }
    private Fixture setup(){
        Account owner=register(),staff=register();
        var org=organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),"R0 native LLP","R0 native","KZ"));
        UUID tenant=workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(),org.getId())).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org.getId(),owner.id(),OrganizationMembershipEntity.Role.OWNER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org.getId(),staff.id(),OrganizationMembershipEntity.Role.MEMBER));
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?",tenant);
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        UUID warehouse=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO public.org_location
              (id,workspace_id,location_type,name,kato_code,status,created_at,updated_at,row_version)
            VALUES (?,?,'WAREHOUSE','R0 native warehouse',?,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)
            """,warehouse,tenant,kato);
        UUID role=sessions.withActorAndAccounts(owner.token(),Set.of(staff.id()),actor->{
            var r=roles.createRole(actor,tenant,"R0_NATIVE","R0 native seller");
            for(var permission:List.of(DomainPermission.CATALOG_WRITE,DomainPermission.CATALOG_PRICE_MANAGE,
                    DomainPermission.INVENTORY_RECEIVE))roles.grant(actor,tenant,r.id(),permission);
            roles.assign(actor,tenant,staff.id(),r.id()); roles.enable(actor,tenant);
            scopes.assign(actor,tenant,warehouse,staff.id());
            return r.id();
        });
        UUID group=sessions.withActor(staff.token(),actor->groups.appendNode(actor,tenant,CatalogItem.Kind.PRODUCT,
                "R0-NATIVE","Native group",null,0).id());
        return new Fixture(tenant,warehouse,role,group,owner,staff);
    }
    private Outcome compose(Fixture f,VerifiedActor actor,String sku,String key){
        assertThat(actor.isNativeSession()).isTrue();
        var item=catalog.createDraft(actor,f.tenant(),sku,CatalogItem.Kind.PRODUCT,"ru","Native draft",null);
        groups.assign(actor,f.tenant(),item.id(),f.group(),0);
        catalog.addPriceRevision(actor,f.tenant(),item.id(),new BigDecimal("123.4500"),"KZT",
                Instant.parse("2026-11-01T00:00:00Z"),0);
        var movement=inventory.receive(actor,f.tenant(),f.warehouse(),item.id(),key,new BigDecimal("2.5000"));
        return new Outcome(item.id(),movement.id());
    }
    private List<Integer> footprint(UUID tenant){
        return List.of("cat_item","cat_item_i18n","cat_group_assignment","cat_price","cat_item_event",
                "inv_stock_balance","inv_stock_movement","int_canonical_fact").stream()
                .map(table->jdbc.queryForObject("SELECT count(*) FROM crm."+table+" WHERE tenant_id=?",Integer.class,tenant)).toList();
    }
    private MemberFence membership(Fixture f){
        return jdbc.query("""
            SELECT m.id,m.status,m.row_version FROM public.iam_org_membership m
            JOIN public.iam_workspace w ON w.organization_id=m.organization_id
            WHERE w.id=? AND m.user_id=?
            """,rs->{if(!rs.next())throw new AssertionError("Missing membership");
                return new MemberFence(rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3));},f.tenant(),f.staff().id());
    }
    @Test void sellerR0PgNativeSessionOwnsCompositionRollbackAndRetry() throws Exception {
        pgOnly(); Fixture f=setup(); var before=footprint(f.tenant());
        String sku="R0-NATIVE-ATOMIC",key="r0-"+UUID.randomUUID();
        var escaped=new AtomicReference<VerifiedActor>();
        assertThatThrownBy(()->sessions.withActor(f.staff().token(),actor->{
            escaped.set(actor); compose(f,actor,sku,key);
            throw new IllegalStateException("R0_NATIVE_FORCED_ROLLBACK");
        })).isInstanceOf(IllegalStateException.class).hasMessage("R0_NATIVE_FORCED_ROLLBACK");
        assertThat(footprint(f.tenant())).isEqualTo(before);
        assertThatThrownBy(()->escaped.get().userId()).isInstanceOf(SecurityException.class);
        Outcome actual=sessions.withActor(f.staff().token(),actor->compose(f,actor,sku,key));
        assertThat(actual).isNotNull();
        assertThat(footprint(f.tenant())).isEqualTo(List.of(1,1,1,1,2,1,1,1));
        assertThat(jdbc.queryForObject("SELECT state FROM crm.cat_item WHERE tenant_id=? AND id=?",String.class,
                f.tenant(),actual.item())).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                BigDecimal.class,f.tenant(),f.warehouse(),actual.item())).isEqualByComparingTo("2.5000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_canonical_fact WHERE tenant_id=? AND source_id=? AND source_kind='STOCK_MOVEMENT'",
                Integer.class,f.tenant(),actual.movement())).isEqualTo(1);
    }
    @Test void sellerR0PgNativeOffboardRehireChangesMembershipFenceAndRequiresFreshGrants() throws Exception {
        pgOnly(); Fixture f=setup(); var initial=membership(f);
        assertThat(initial.state()).isEqualTo("ACTIVE");
        sessions.withActorAndAccounts(f.owner().token(),Set.of(f.staff().id()),actor->
                separation.offboard(actor,f.tenant(),f.staff().id(),initial.version()));
        var left=membership(f); assertThat(left.state()).isEqualTo("LEFT");
        assertThat(left.id()).isEqualTo(initial.id()); assertThat(left.version()).isGreaterThan(initial.version());
        var before=footprint(f.tenant());
        assertThatThrownBy(()->sessions.withActor(f.staff().token(),actor->compose(f,actor,"R0-NATIVE-DENIED","r0-"+UUID.randomUUID())))
                .isInstanceOf(SecurityException.class);
        assertThat(footprint(f.tenant())).isEqualTo(before);
        var invite=sessions.withActorAndAccounts(f.owner().token(),Set.of(f.staff().id()),actor->
                enrollment.rehire(actor,f.tenant(),f.staff().id(),left.version(),UUID.randomUUID()));
        var invited=membership(f); assertThat(invited.state()).isEqualTo("INVITED");
        assertThat(invited.version()).isGreaterThan(left.version());
        sessions.withActor(f.staff().token(),actor->enrollment.acceptVersioned(actor,f.tenant(),
                invite.invitationId(),invite.generation(),invite.rowVersion()));
        var rehired=membership(f); assertThat(rehired.state()).isEqualTo("ACTIVE");
        assertThat(rehired.id()).isEqualTo(initial.id());
        assertThat(rehired.version()).isGreaterThan(invited.version());
        // Activation does not restore previous permissions or warehouse scope.
        assertThatThrownBy(()->sessions.withActor(f.staff().token(),actor->compose(f,actor,"R0-NATIVE-DENIED","r0-"+UUID.randomUUID())))
                .isInstanceOf(SecurityException.class);
        assertThat(footprint(f.tenant())).isEqualTo(before);
        sessions.withActorAndAccounts(f.owner().token(),Set.of(f.staff().id()),actor->{
            roles.assign(actor,f.tenant(),f.staff().id(),f.role());
            scopes.assign(actor,f.tenant(),f.warehouse(),f.staff().id());
            return null;
        });
        Outcome actual=sessions.withActor(f.staff().token(),actor->compose(f,actor,"R0-NATIVE-REHIRED","r0-"+UUID.randomUUID()));
        assertThat(actual).isNotNull();
        assertThat(footprint(f.tenant())).isEqualTo(List.of(1,1,1,1,2,1,1,1));
        // Characterization of the existing IAM incarnation signal only.
        // The future persisted preview fence still needs actual implementation and tests.
    }

    private record Prepared(String firstSku,String firstKey,String secondSku,String secondKey) {}
    private TransactionTemplate admittedTx(){
        var tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(45);
        return tx;
    }
    private int backendPid(){
        return java.util.Objects.requireNonNull(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
    }
    private static void await(CountDownLatch signal){
        try{
            if(!signal.await(20,TimeUnit.SECONDS))throw new AssertionError("Native owner barrier timed out");
        }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException(ex);}
    }
    private void awaitBlockedBy(int waiting,int holding) throws InterruptedException {
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        do{
            if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT ? = ANY(pg_blocking_pids(?))",
                    Boolean.class,holding,waiting)))return;
            Thread.sleep(25);
        }while(System.nanoTime()<until);
        throw new AssertionError("Missing actual PostgreSQL wait-for edge");
    }
    private static String keyAt(UUID tenant,int bucket,String prefix) throws Exception {
        var digest=java.security.MessageDigest.getInstance("SHA-256");
        for(int i=0;i<8192;i++){
            String key=prefix+"-"+i;
            int actual=Math.floorMod(java.util.Arrays.hashCode(digest.digest(
                    (tenant+":"+key).getBytes(java.nio.charset.StandardCharsets.UTF_8))),64);
            if(actual==bucket)return key;
        }
        throw new AssertionError("Missing deterministic collision key");
    }
    private Prepared prepare(Fixture f,String suffix) throws Exception {
        // Intentionally reverse row/bucket order; owner preflight must sort locks.
        return new Prepared("R0-PREP-"+suffix+"-1",keyAt(f.tenant(),49,"r0-prep-"+suffix+"-a"),
                "R0-PREP-"+suffix+"-2",keyAt(f.tenant(),3,"r0-prep-"+suffix+"-b"));
    }
    private List<Outcome> applyPrepared(Fixture f,VerifiedActor actor,Prepared plan){
        assertThat(actor.isNativeSession()).isTrue();
        inventory.fenceReceiptRequests(actor,f.tenant(),f.warehouse(),List.of(plan.firstKey(),plan.secondKey()));
        groups.fenceCurrentGroups(actor,f.tenant(),List.of(f.group()));
        return List.of(composeCurrent(f,actor,plan.firstSku(),plan.firstKey()),
                composeCurrent(f,actor,plan.secondSku(),plan.secondKey()));
    }
    private Outcome composeCurrent(Fixture f,VerifiedActor actor,String sku,String key){
        var item=catalog.createDraft(actor,f.tenant(),sku,CatalogItem.Kind.PRODUCT,"ru","Prepared native draft",null);
        groups.assignCurrent(actor,f.tenant(),item.id(),f.group(),0);
        var priced=catalog.addPriceRevision(actor,f.tenant(),item.id(),new BigDecimal("123.4500"),"KZT",
                Instant.parse("2026-11-01T00:00:00Z"),item.rowVersion());
        assertThat(priced.state()).isEqualTo(CatalogItem.State.DRAFT);
        assertThat(priced.rowVersion()).isEqualTo(1);
        var movement=inventory.receive(actor,f.tenant(),f.warehouse(),item.id(),key,new BigDecimal("2.5000"));
        return new Outcome(item.id(),movement.id());
    }
    private List<Integer> completeFootprint(UUID tenant){
        var result=new java.util.ArrayList<>(footprint(tenant));
        result.add(jdbc.queryForObject("SELECT count(*) FROM crm.int_movement_dimension WHERE tenant_id=?",
                Integer.class,tenant));
        return List.copyOf(result);
    }
    private BigDecimal onHand(Fixture f,UUID warehouse,UUID item){
        return jdbc.queryForObject("SELECT coalesce(sum(on_hand),0) FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                BigDecimal.class,f.tenant(),warehouse,item);
    }
    private void assertPrepared(Fixture f,List<Outcome> outcomes,Prepared plan){
        assertThat(outcomes).hasSize(2);
        for(int i=0;i<outcomes.size();i++){
            Outcome actual=outcomes.get(i);
            String sku=i==0?plan.firstSku():plan.secondSku(), key=i==0?plan.firstKey():plan.secondKey();
            assertThat(jdbc.queryForObject("SELECT sku FROM crm.cat_item WHERE tenant_id=? AND id=? AND state='DRAFT' AND row_version=1",
                    String.class,f.tenant(),actual.item())).isEqualTo(sku);
            assertThat(jdbc.queryForObject("SELECT unit_price FROM crm.cat_price WHERE tenant_id=? AND item_id=?",
                    BigDecimal.class,f.tenant(),actual.item())).isEqualByComparingTo("123.4500");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_item_event WHERE tenant_id=? AND item_id=?",
                    Integer.class,f.tenant(),actual.item())).isEqualTo(2);
            assertThat(onHand(f,f.warehouse(),actual.item())).isEqualByComparingTo("2.5000");
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_movement
                WHERE tenant_id=? AND item_id=? AND id=? AND request_key=? AND reason_code='RECEIPT'
                """,Integer.class,f.tenant(),actual.item(),actual.movement(),key)).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_canonical_fact c
                JOIN crm.int_movement_dimension d ON d.tenant_id=c.tenant_id AND d.movement_id=c.source_id
                WHERE c.tenant_id=? AND c.source_id=? AND c.source_kind='STOCK_MOVEMENT'
                  AND d.item_id=? AND d.group_id=? AND d.assignment_revision=1
                """,Integer.class,f.tenant(),actual.movement(),actual.item(),f.group())).isEqualTo(1);
        }
    }
    private void assertNoPrepared(Fixture f,Prepared plan,List<Integer> before){
        assertThat(completeFootprint(f.tenant())).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_item WHERE tenant_id=? AND sku IN (?,?)",
                Integer.class,f.tenant(),plan.firstSku(),plan.secondSku())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND request_key IN (?,?)",
                Integer.class,f.tenant(),plan.firstKey(),plan.secondKey())).isZero();
    }
    private Account manualEmployee(Fixture f,UUID secondWarehouse){
        Account manual=register();
        UUID org=jdbc.queryForObject("SELECT organization_id FROM public.iam_workspace WHERE id=?",UUID.class,f.tenant());
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org,manual.id(),
                OrganizationMembershipEntity.Role.MEMBER));
        sessions.withActorAndAccounts(f.owner().token(),Set.of(manual.id()),actor->{
            // Explicitly separate manual role: no catalogue write permission.
            var role=roles.createRole(actor,f.tenant(),"R0_NATIVE_MANUAL","Native manual inventory");
            roles.grant(actor,f.tenant(),role.id(),DomainPermission.INVENTORY_RECEIVE);
            roles.grant(actor,f.tenant(),role.id(),DomainPermission.INVENTORY_ADJUST);
            roles.assign(actor,f.tenant(),manual.id(),role.id());
            scopes.assign(actor,f.tenant(),f.warehouse(),manual.id());
            scopes.assign(actor,f.tenant(),secondWarehouse,manual.id());
            return null;
        });
        return manual;
    }
    private UUID secondWarehouse(Fixture f){
        UUID id=UUID.randomUUID();
        String kato=jdbc.queryForObject("SELECT kato_code FROM public.org_location WHERE workspace_id=? AND id=?",
                String.class,f.tenant(),f.warehouse());
        jdbc.update("""
            INSERT INTO public.org_location
              (id,workspace_id,location_type,name,kato_code,status,created_at,updated_at,row_version)
            VALUES (?,?,'WAREHOUSE','R0 native second warehouse',?,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)
            """,id,f.tenant(),kato);
        return id;
    }
    private <T> T mixedRound(Fixture f,Account manual,Prepared plan,Function<VerifiedActor,T> operation) throws Exception {
        var tx=admittedTx();
        var held=new CountDownLatch(1);var release=new CountDownLatch(1);
        var batchPid=new CompletableFuture<Integer>();var manualPid=new CompletableFuture<Integer>();
        var pool=Executors.newFixedThreadPool(2);
        try{
            // The template captures the backend PID before Native admission.
            // withActor is REQUIRED and joins this exact writable READ COMMITTED TX.
            var batch=pool.submit(()->tx.execute(status->{
                batchPid.complete(backendPid());
                return sessions.withActor(f.staff().token(),actor->{
                    var outcomes=applyPrepared(f,actor,plan);
                    held.countDown();await(release);return outcomes;
                });
            }));
            await(held);
            var ordinary=pool.submit(()->tx.execute(status->{
                manualPid.complete(backendPid());
                return sessions.withActor(manual.token(),operation);
            }));
            awaitBlockedBy(manualPid.get(10,TimeUnit.SECONDS),batchPid.get(10,TimeUnit.SECONDS));
            release.countDown();
            var outcomes=batch.get(30,TimeUnit.SECONDS);
            T result=ordinary.get(30,TimeUnit.SECONDS);
            assertThat(result).isNotNull();
            assertPrepared(f,outcomes,plan);
            return result;
        }finally{release.countDown();pool.shutdownNow();}
    }

    @Test void sellerR0PgNativePreparedCompositionSerializesSameTenantManualReceiptTransferAndStocktakeStart() throws Exception {
        pgOnly();Fixture f=setup();
        UUID target=secondWarehouse(f);Account manual=manualEmployee(f,target);
        Outcome seed=sessions.withActor(f.staff().token(),actor->compose(f,actor,"R0-MIXED-SEED","r0-"+UUID.randomUUID()));
        String receiveKey=keyAt(f.tenant(),49,"r0-manual-receive");
        var receipt=mixedRound(f,manual,prepare(f,"MIX-RECEIVE"),actor->inventory.receive(actor,f.tenant(),
                f.warehouse(),seed.item(),receiveKey,new BigDecimal("1.5000")));
        assertThat(receipt.after()).isEqualByComparingTo("4.0000");
        String transferKey=keyAt(f.tenant(),3,"r0-manual-transfer");
        var transfer=mixedRound(f,manual,prepare(f,"MIX-TRANSFER"),actor->inventory.transfer(actor,f.tenant(),
                f.warehouse(),target,seed.item(),BigDecimal.ONE,transferKey));
        assertThat(transfer.quantity()).isEqualByComparingTo("1.0000");
        String stocktakeKey=keyAt(f.tenant(),49,"r0-manual-stocktake");
        var stocktake=mixedRound(f,manual,prepare(f,"MIX-STOCKTAKE"),actor->inventory.startStocktake(actor,
                f.tenant(),f.warehouse(),List.of(seed.item()),stocktakeKey));
        assertThat(stocktake.status()).isEqualTo("OPEN");
        assertThat(stocktake.lines()).hasSize(1);
        assertThat(stocktake.lines().getFirst().bookOnHand()).isEqualByComparingTo("3.0000");
        assertThat(onHand(f,f.warehouse(),seed.item())).isEqualByComparingTo("3.0000");
        assertThat(onHand(f,target,seed.item())).isEqualByComparingTo("1.0000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_transfer WHERE tenant_id=? AND id=? AND request_key=?",
                Integer.class,f.tenant(),transfer.id(),transferKey)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND item_id=?",
                Integer.class,f.tenant(),seed.item())).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stocktake WHERE tenant_id=? AND id=? AND start_request_key=?",
                Integer.class,f.tenant(),stocktake.id(),stocktakeKey)).isEqualTo(1);
        assertThat(completeFootprint(f.tenant())).isEqualTo(List.of(7,7,7,7,14,8,10,10,10));
        // Post uses existing header/stock fences, not the START request bucket.
        // This assertion is ordinary post after mixed admission, not a post-vs-batch race.
        var posted=sessions.withActor(manual.token(),actor->{
            inventory.recordCount(actor,f.tenant(),stocktake.id(),seed.item(),
                    new BigDecimal("3.0000"),stocktake.lines().getFirst().rowVersion());
            return inventory.postStocktake(actor,f.tenant(),stocktake.id(),"r0-"+UUID.randomUUID());
        });
        assertThat(posted.status()).isEqualTo("POSTED");
        assertThat(completeFootprint(f.tenant())).isEqualTo(List.of(7,7,7,7,14,8,10,10,10));
    }

    @Test void sellerR0PgNativePreparedCompositionWinsBeforeConcurrentOffboard() throws Exception {
        pgOnly();Fixture f=setup();var initial=membership(f);Prepared plan=prepare(f,"OFFBOARD-A");
        var tx=admittedTx();var held=new CountDownLatch(1);var release=new CountDownLatch(1);
        var batchPid=new CompletableFuture<Integer>();var offboardPid=new CompletableFuture<Integer>();
        var pool=Executors.newFixedThreadPool(2);
        try{
            var batch=pool.submit(()->tx.execute(status->{
                batchPid.complete(backendPid());
                return sessions.withActor(f.staff().token(),actor->{
                    var outcomes=applyPrepared(f,actor,plan);
                    held.countDown();await(release);return outcomes;
                });
            }));
            await(held);
            var offboard=pool.submit(()->tx.execute(status->{
                offboardPid.complete(backendPid());
                return sessions.withActorAndAccounts(f.owner().token(),Set.of(f.staff().id()),actor->
                        separation.offboard(actor,f.tenant(),f.staff().id(),initial.version()));
            }));
            awaitBlockedBy(offboardPid.get(10,TimeUnit.SECONDS),batchPid.get(10,TimeUnit.SECONDS));
            release.countDown();
            var outcomes=batch.get(30,TimeUnit.SECONDS);
            assertThat(offboard.get(30,TimeUnit.SECONDS)).isNotNull();
            assertPrepared(f,outcomes,plan);
            var left=membership(f);assertThat(left.state()).isEqualTo("LEFT");
            assertThat(left.id()).isEqualTo(initial.id());assertThat(left.version()).isGreaterThan(initial.version());
            assertThat(completeFootprint(f.tenant())).isEqualTo(List.of(2,2,2,2,4,2,2,2,2));
            Prepared denied=prepare(f,"OFFBOARD-A-DENIED");
            var before=completeFootprint(f.tenant());
            assertThatThrownBy(()->sessions.withActor(f.staff().token(),actor->applyPrepared(f,actor,denied)))
                    .isInstanceOf(SecurityException.class);
            assertNoPrepared(f,denied,before);
        }finally{release.countDown();pool.shutdownNow();}
    }

    @Test void sellerR0PgNativeConcurrentOffboardWinsBeforePreparedCompositionAndLeavesNoWrites() throws Exception {
        pgOnly();Fixture f=setup();var initial=membership(f);Prepared plan=prepare(f,"OFFBOARD-B");
        var before=completeFootprint(f.tenant());
        var tx=admittedTx();var held=new CountDownLatch(1);var release=new CountDownLatch(1);
        var batchPid=new CompletableFuture<Integer>();var offboardPid=new CompletableFuture<Integer>();
        var pool=Executors.newFixedThreadPool(2);
        try{
            var offboard=pool.submit(()->tx.execute(status->{
                offboardPid.complete(backendPid());
                return sessions.withActorAndAccounts(f.owner().token(),Set.of(f.staff().id()),actor->{
                    var result=separation.offboard(actor,f.tenant(),f.staff().id(),initial.version());
                    held.countDown();await(release);return result;
                });
            }));
            await(held);
            var batch=pool.submit(()->{
                try{
                    tx.execute(status->{
                        batchPid.complete(backendPid());
                        return sessions.withActor(f.staff().token(),actor->applyPrepared(f,actor,plan));
                    });
                    return false;
                }catch(SecurityException denied){return true;}
            });
            awaitBlockedBy(batchPid.get(10,TimeUnit.SECONDS),offboardPid.get(10,TimeUnit.SECONDS));
            release.countDown();
            assertThat(offboard.get(30,TimeUnit.SECONDS)).isNotNull();
            assertThat(batch.get(30,TimeUnit.SECONDS)).isTrue();
            var left=membership(f);assertThat(left.state()).isEqualTo("LEFT");
            assertThat(left.version()).isGreaterThan(initial.version());
            assertNoPrepared(f,plan,before);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_user_role WHERE tenant_id=? AND user_id=?",
                    Integer.class,f.tenant(),f.staff().id())).isZero();
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_warehouse_staff_scope
                WHERE tenant_id=? AND actor_user_id=? AND state='ACTIVE'
                """,Integer.class,f.tenant(),f.staff().id())).isZero();
        }finally{release.countDown();pool.shutdownNow();}
    }


    private record RaceResult<A,B>(A first,B second,Throwable secondFailure) {}

    /** Keep the first real Native transaction open, prove the second backend
     * waits on it, then accept exactly its committed result or typed failure. */
    private <A,B> RaceResult<A,B> orderedNativeRace(Account firstActor,Function<VerifiedActor,A> first,
            Account secondActor,Function<VerifiedActor,B> second) throws Exception {
        var tx=admittedTx();
        var held=new CountDownLatch(1);var release=new CountDownLatch(1);
        var firstPid=new CompletableFuture<Integer>();var secondPid=new CompletableFuture<Integer>();
        var pool=Executors.newFixedThreadPool(2);
        try{
            var a=pool.submit(()->tx.execute(status->{
                firstPid.complete(backendPid());
                return sessions.withActor(firstActor.token(),actor->{
                    A result=first.apply(actor);held.countDown();await(release);return result;
                });
            }));
            await(held);
            var b=pool.submit(()->tx.execute(status->{
                secondPid.complete(backendPid());
                return sessions.withActor(secondActor.token(),second);
            }));
            awaitBlockedBy(secondPid.get(10,TimeUnit.SECONDS),firstPid.get(10,TimeUnit.SECONDS));
            release.countDown();
            A result=a.get(30,TimeUnit.SECONDS);
            try{return new RaceResult<>(result,b.get(30,TimeUnit.SECONDS),null);}
            catch(java.util.concurrent.ExecutionException e){return new RaceResult<>(result,null,e.getCause());}
        }finally{release.countDown();pool.shutdownNow();}
    }
    private static boolean hasSqlState(Throwable failure,String expected){
        for(Throwable e=failure;e!=null;e=e.getCause())
            if(e instanceof java.sql.SQLException sql && expected.equals(sql.getSQLState()))return true;
        return false;
    }
    private int countSku(Fixture f,String sku){
        return jdbc.queryForObject("SELECT count(*) FROM crm.cat_item WHERE tenant_id=? AND sku=?",
                Integer.class,f.tenant(),sku);
    }

    @Test void sellerR0PgNativeDuplicateNormalizedSkuBothOrdersAndLateBatchRollback() throws Exception {
        pgOnly();Fixture f=setup();Account manual=manualEmployee(f,secondWarehouse(f));
        sessions.withActorAndAccounts(f.owner().token(),Set.of(manual.id()),actor->{
            roles.assign(actor,f.tenant(),manual.id(),f.role());return null;
        });
        var plan=prepare(f,"DUP-LATE");
        // The first batch row has already executed before the second insert
        // collides with the manual transaction's normalized SKU.
        var winner=orderedNativeRace(manual,actor->catalog.createDraft(actor,f.tenant(),
                " "+plan.secondSku().toLowerCase(java.util.Locale.ROOT)+" ",CatalogItem.Kind.PRODUCT,
                "ru","Manual winner",null),f.staff(),actor->applyPrepared(f,actor,plan));
        assertThat(winner.secondFailure()).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(hasSqlState(winner.secondFailure(),"23505")).isTrue();
        assertThat(winner.first().sku()).isEqualTo(plan.secondSku());
        assertThat(countSku(f,plan.firstSku())).isZero();
        assertThat(countSku(f,plan.secondSku())).isEqualTo(1);
        assertThat(completeFootprint(f.tenant())).isEqualTo(List.of(1,1,0,0,1,0,0,0,0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND request_key IN (?,?)",
                Integer.class,f.tenant(),plan.firstKey(),plan.secondKey())).isZero();

        var next=prepare(f,"DUP-BATCH");
        var batch=orderedNativeRace(f.staff(),actor->applyPrepared(f,actor,next),manual,actor->
                catalog.createDraft(actor,f.tenant(),next.secondSku().toLowerCase(java.util.Locale.ROOT),
                        CatalogItem.Kind.PRODUCT,"ru","Denied duplicate",null));
        assertThat(batch.secondFailure()).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(hasSqlState(batch.secondFailure(),"23505")).isTrue();
        assertPrepared(f,batch.first(),next);
        assertThat(countSku(f,next.secondSku())).isEqualTo(1);
        assertThat(completeFootprint(f.tenant())).isEqualTo(List.of(3,3,2,2,5,2,2,2,2));
    }

    // Existing published item receipts characterize the owner boundary for
    // later STOCK_RECEIVE. INITIAL_CREATE itself cannot reserve a new DRAFT.
    private record Sellable(UUID item,String slug,UUID offer) {}
    private Sellable sellable(Fixture f,Account manual){
        sessions.withActorAndAccounts(f.owner().token(),Set.of(manual.id()),actor->{
            for(var permission:List.of(DomainPermission.CATALOG_PUBLISH,DomainPermission.STOREFRONT_OFFER_MANAGE,
                    DomainPermission.STOREFRONT_OFFER_PUBLISH))
                roles.grant(actor,f.tenant(),f.role(),permission);
            var role=roles.createRole(actor,f.tenant(),"R0_NATIVE_SALES","Native order operator");
            roles.grant(actor,f.tenant(),role.id(),DomainPermission.SALES_ORDER_CONFIRM);
            roles.grant(actor,f.tenant(),role.id(),DomainPermission.INVENTORY_RESERVE);
            roles.assign(actor,f.tenant(),manual.id(),role.id());
            currencies.initialize(actor,f.tenant());
            return null;
        });
        tenantKeys.provision(f.tenant());
        return sessions.withActor(f.staff().token(),actor->{
            var seed=compose(f,actor,"R0-RESERVABLE","r0-"+UUID.randomUUID());
            var published=catalog.publish(actor,f.tenant(),seed.item(),1);
            var draft=stores.createDraft(actor,f.tenant(),"r0-native-"+UUID.randomUUID());
            var store=stores.publish(actor,f.tenant(),draft.id(),draft.rowVersion());
            var offerDraft=offers.createDraft(actor,f.tenant(),published.id(),"Native sellable",
                    new BigDecimal("123.4500"),"KZT");
            var offer=offers.publish(actor,f.tenant(),offerDraft.id(),offerDraft.rowVersion());
            return new Sellable(published.id(),store.slug(),offer.id());
        });
    }
    private UUID place(Sellable item,int quantity){
        return checkout.checkout(item.slug(),"r0-buyer-"+UUID.randomUUID()+"@example.kz",
                "r0-checkout-"+UUID.randomUUID(),
                List.of(new kz.rm.autoorder.AutoOrderService.Line(item.offer(),quantity))).order().orderId();
    }
    private BigDecimal reserved(Fixture f,UUID item){
        return jdbc.queryForObject("SELECT reserved FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                BigDecimal.class,f.tenant(),f.warehouse(),item);
    }
    private void assertReservation(Fixture f,UUID item,UUID order,int quantity){
        assertThat(jdbc.queryForObject("SELECT status FROM crm.sales_order WHERE tenant_id=? AND id=?",
                String.class,f.tenant(),order)).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.inv_stock_reservation
            WHERE tenant_id=? AND order_id=? AND item_id=? AND location_id=? AND quantity=? AND state='ACTIVE'
            """,Integer.class,f.tenant(),order,item,f.warehouse(),BigDecimal.valueOf(quantity))).isEqualTo(1);
    }
    private kz.rm.inventory.InventoryMovementService.Movement preparedExistingReceipt(
            Fixture f,VerifiedActor actor,UUID item,String key,BigDecimal quantity){
        inventory.fenceReceiptRequests(actor,f.tenant(),f.warehouse(),List.of(key));
        return inventory.receive(actor,f.tenant(),f.warehouse(),item,key,quantity);
    }
    private void assertReceiptLedger(Fixture f,UUID item,String key,BigDecimal before,BigDecimal after){
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.inv_stock_movement m
            JOIN crm.int_canonical_fact c ON c.tenant_id=m.tenant_id AND c.source_id=m.id AND c.source_kind='STOCK_MOVEMENT'
            JOIN crm.int_movement_dimension d ON d.tenant_id=m.tenant_id AND d.movement_id=m.id
            WHERE m.tenant_id=? AND m.item_id=? AND m.location_id=? AND m.request_key=? AND m.reason_code='RECEIPT'
              AND m.balance_before=? AND m.balance_after=?
            """,Integer.class,f.tenant(),item,f.warehouse(),key,before,after)).isEqualTo(1);
    }

    @Test void sellerR0PgNativePreparedReceiptAndSalesReservationBothOrdersPreserveStock() throws Exception {
        pgOnly();Fixture f=setup();Account manual=manualEmployee(f,secondWarehouse(f));
        Sellable item=sellable(f,manual);
        UUID firstOrder=place(item,4);String firstKey="r0-"+UUID.randomUUID();
        // 2.5 is insufficient for this order until the positive receipt commits.
        var receiptFirst=orderedNativeRace(f.staff(),actor->preparedExistingReceipt(f,actor,item.item(),firstKey,
                new BigDecimal("3.5000")),manual,actor->sales.confirm(actor,f.tenant(),firstOrder,f.warehouse()));
        assertThat(receiptFirst.secondFailure()).isNull();
        assertThat(receiptFirst.second().status()).isEqualTo("CONFIRMED");
        assertThat(onHand(f,f.warehouse(),item.item())).isEqualByComparingTo("6");
        assertThat(reserved(f,item.item())).isEqualByComparingTo("4");
        assertReservation(f,item.item(),firstOrder,4);
        assertReceiptLedger(f,item.item(),firstKey,new BigDecimal("2.5"),new BigDecimal("6"));

        UUID secondOrder=place(item,2);String secondKey="r0-"+UUID.randomUUID();
        var reserveFirst=orderedNativeRace(manual,actor->sales.confirm(actor,f.tenant(),secondOrder,f.warehouse()),
                f.staff(),actor->preparedExistingReceipt(f,actor,item.item(),secondKey,BigDecimal.ONE));
        assertThat(reserveFirst.secondFailure()).isNull();
        assertThat(reserveFirst.first().status()).isEqualTo("CONFIRMED");
        assertThat(onHand(f,f.warehouse(),item.item())).isEqualByComparingTo("7");
        assertThat(reserved(f,item.item())).isEqualByComparingTo("6");
        assertReservation(f,item.item(),firstOrder,4);assertReservation(f,item.item(),secondOrder,2);
        assertReceiptLedger(f,item.item(),secondKey,new BigDecimal("6"),new BigDecimal("7"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND item_id=?",
                Integer.class,f.tenant(),item.item())).isEqualTo(3);
    }

    private kz.rm.inventory.dto.InventoryStocktakeDto counted(Fixture f,Account manual,UUID item,BigDecimal quantity){
        return sessions.withActor(manual.token(),actor->{
            var start=inventory.startStocktake(actor,f.tenant(),f.warehouse(),List.of(item),"r0-"+UUID.randomUUID());
            return inventory.recordCount(actor,f.tenant(),start.id(),item,quantity,start.lines().getFirst().rowVersion());
        });
    }

    @Test void sellerR0PgNativePreparedReceiptAndStocktakePostBothOrdersFenceStaleCount() throws Exception {
        pgOnly();Fixture f=setup();Account manual=manualEmployee(f,secondWarehouse(f));
        Outcome seed=sessions.withActor(f.staff().token(),actor->compose(f,actor,"R0-POST-SEED","r0-"+UUID.randomUUID()));
        var stale=counted(f,manual,seed.item(),new BigDecimal("3"));
        String receiptKey="r0-"+UUID.randomUUID(),postKey="r0-"+UUID.randomUUID();
        var receiptFirst=orderedNativeRace(f.staff(),actor->preparedExistingReceipt(f,actor,seed.item(),receiptKey,
                new BigDecimal("1.5")),manual,actor->inventory.postStocktake(actor,f.tenant(),stale.id(),postKey));
        assertThat(receiptFirst.secondFailure()).isInstanceOfSatisfying(kz.rm.inventory.InventoryStocktakeConflict.class,
                e->assertThat(e.code()).isEqualTo(kz.rm.inventory.InventoryStocktakeConflict.Code.RECOUNT_REQUIRED));
        assertThat(onHand(f,f.warehouse(),seed.item())).isEqualByComparingTo("4");
        assertThat(jdbc.queryForObject("SELECT status FROM crm.inv_stocktake WHERE tenant_id=? AND id=?",
                String.class,f.tenant(),stale.id())).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND source_type='STOCKTAKE' AND source_id=?",
                Integer.class,f.tenant(),stale.id())).isZero();
        assertReceiptLedger(f,seed.item(),receiptKey,new BigDecimal("2.5"),new BigDecimal("4"));
        sessions.withActor(manual.token(),actor->inventory.cancelStocktake(actor,f.tenant(),stale.id()));

        var fresh=counted(f,manual,seed.item(),new BigDecimal("5"));
        String nextReceipt="r0-"+UUID.randomUUID(),nextPost="r0-"+UUID.randomUUID();
        var postFirst=orderedNativeRace(manual,actor->inventory.postStocktake(actor,f.tenant(),fresh.id(),nextPost),
                f.staff(),actor->preparedExistingReceipt(f,actor,seed.item(),nextReceipt,BigDecimal.ONE));
        assertThat(postFirst.secondFailure()).isNull();
        assertThat(postFirst.first().status()).isEqualTo("POSTED");
        assertThat(onHand(f,f.warehouse(),seed.item())).isEqualByComparingTo("6");
        assertThat(reserved(f,seed.item())).isEqualByComparingTo("0");
        assertReceiptLedger(f,seed.item(),nextReceipt,new BigDecimal("5"),new BigDecimal("6"));
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.inv_stock_movement m
            JOIN crm.int_canonical_fact c ON c.tenant_id=m.tenant_id AND c.source_id=m.id AND c.source_kind='STOCK_MOVEMENT'
            JOIN crm.int_movement_dimension d ON d.tenant_id=m.tenant_id AND d.movement_id=m.id
            WHERE m.tenant_id=? AND m.source_type='STOCKTAKE' AND m.source_id=?
              AND m.balance_before=4 AND m.balance_after=5 AND m.delta_quantity=1
            """,Integer.class,f.tenant(),fresh.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND item_id=?",
                Integer.class,f.tenant(),seed.item())).isEqualTo(4);
    }


    @Test void onboardR1aNativeContextRequiresCurrentGrantsAndTenantActorBinding()throws Exception {
        pgOnly();Fixture a=setup(),b=setup();
        var adapter=new kz.rm.onboard.AuthorizedProductWorkbookContext(authorization,groups);
        assertThatThrownBy(()->sessions.withActor(a.staff().token(),actor->adapter.issue(actor,a.tenant(),"ru")))
            .isInstanceOf(SecurityException.class);
        sessions.withActorAndAccounts(a.owner().token(),Set.of(a.staff().id()),actor->{
            roles.grant(actor,a.tenant(),a.role(),DomainPermission.CATALOG_READ);return null;
        });
        sessions.withActorAndAccounts(b.owner().token(),Set.of(b.staff().id()),actor->{
            roles.grant(actor,b.tenant(),b.role(),DomainPermission.CATALOG_READ);return null;
        });
        sessions.withActor(b.staff().token(),actor->groups.appendNode(actor,b.tenant(),CatalogItem.Kind.PRODUCT,
            "FOREIGN-GROUP","Foreign",null,0));
        sessions.withActor(a.staff().token(),actor->{
            groups.appendNode(actor,a.tenant(),CatalogItem.Kind.PRODUCT,"R0-NATIVE","New label",null,1);
            groups.appendNode(actor,a.tenant(),CatalogItem.Kind.SERVICE,"SERVICE-GROUP","Service",null,0);
            return null;
        });
        var issued=sessions.withActor(a.staff().token(),actor->adapter.issue(actor,a.tenant(),"ru"));
        byte[] bytes=sessions.withActor(a.staff().token(),actor->adapter.template(actor,a.tenant(),issued));
        try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bytes))){
            var dict=book.getSheet("RM_DICT");
            assertThat(dict.getLastRowNum()).isEqualTo(1);
            assertThat(dict.getRow(1).getCell(0).getStringCellValue()).isEqualTo("R0-NATIVE");
            assertThat(dict.getRow(1).getCell(1).getStringCellValue()).isEqualTo("New label");
        }
        assertThatThrownBy(()->sessions.withActor(b.staff().token(),actor->adapter.template(actor,b.tenant(),issued)))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->sessions.withActor(a.staff().token(),actor->adapter.template(actor,b.tenant(),issued)))
            .isInstanceOf(SecurityException.class);
        sessions.withActorAndAccounts(a.owner().token(),Set.of(a.staff().id()),actor->{
            roles.revoke(actor,a.tenant(),a.role(),DomainPermission.CATALOG_READ);return null;
        });
        assertThatThrownBy(()->sessions.withActor(a.staff().token(),actor->adapter.template(actor,a.tenant(),issued)))
            .isInstanceOf(SecurityException.class);
    }


    private kz.rm.onboard.DurableProductPreview previewEngine(){
        return new kz.rm.onboard.DurableProductPreview(jdbc,authorization,scopes,previewCatalog,groups);
    }
    private void previewSchema(){
        var populator=new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
            new org.springframework.core.io.ClassPathResource("onboard/r1b-preview-candidate.sql"));
        populator.execute(dataSource);
    }
    private void previewGrant(Fixture f){
        sessions.withActorAndAccounts(f.owner().token(),Set.of(f.staff().id()),actor->{
            roles.grant(actor,f.tenant(),f.role(),DomainPermission.CATALOG_READ);return null;
        });
    }
    private byte[] previewInput(byte[] template,String sku,String group,String price,String quantity)throws Exception{
        try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(template));
            var out=new java.io.ByteArrayOutputStream()){
            var row=book.getSheet("RM_DATA").createRow(2);
            row.createCell(0).setCellValue(sku);row.createCell(1).setCellValue("New draft");
            row.createCell(3).setCellValue(group);row.createCell(4).setCellValue(price);row.createCell(5).setCellValue(quantity);
            book.write(out);return out.toByteArray();
        }
    }
    @Test void onboardR1bDurablePreviewRevalidationCancellationAndZeroOwnerWritesPg()throws Exception{
        pgOnly();previewSchema();Fixture f=setup();previewGrant(f);
        var engine=previewEngine();
        var context=sessions.withActor(f.staff().token(),actor->engine.issue(actor,f.tenant(),"ru"));
        byte[] template=sessions.withActor(f.staff().token(),actor->engine.template(actor,f.tenant(),context.id()));
        var scanned=kz.rm.files.ProductWorkbookScanFixture.clean(
            previewInput(template,"000123","R0-NATIVE","123.4500","2.5000"),"ru",context.id().toString());
        var before=completeFootprint(f.tenant());
        var settings=new kz.rm.onboard.ProductPreviewPlan.Settings(f.warehouse()," DOC-1 ",null);
        var p=sessions.withActor(f.staff().token(),actor->engine.validate(actor,f.tenant(),context.id(),settings,scanned));
        assertThat(p.state()).isEqualTo(kz.rm.onboard.ProductPreviewPlan.State.READY);
        assertThat(p.canApply()).isFalse();
        assertThat(p.payload().settings().documentRef()).isEqualTo("DOC-1");
        assertThat(p.payload().rows().getFirst().groupId()).isEqualTo(f.group());
        assertThat(p.payload().rows().getFirst().sku()).isEqualTo("000123");
        assertThat(p.payload().rows().getFirst().unitPrice()).isEqualByComparingTo("123.45");
        assertThat(p.payload().receipts()).isEqualTo(1);
        var restarted=previewEngine();
        var persisted=sessions.withActor(f.staff().token(),actor->restarted.get(actor,f.tenant(),p.validationId()));
        assertThat(persisted).isEqualTo(p);
        var replacement=kz.rm.files.ProductWorkbookScanFixture.clean(
            previewInput(template,"000124","R0-NATIVE","124.50","3"),"ru",context.id().toString());
        var revised=sessions.withActor(f.staff().token(),actor->restarted.revalidate(actor,f.tenant(),p.validationId(),1,replacement));
        assertThat(revised.state()).isEqualTo(kz.rm.onboard.ProductPreviewPlan.State.READY);
        assertThat(revised.requestKey()).isNotEqualTo(p.requestKey());
        assertThat(revised.planDigest()).isNotEqualTo(p.planDigest());
        var old=sessions.withActor(f.staff().token(),actor->restarted.get(actor,f.tenant(),p.validationId()));
        assertThat(old.state()).isEqualTo(kz.rm.onboard.ProductPreviewPlan.State.SUPERSEDED);
        assertThat(old.requestKey()).isNull();
        var canceled=sessions.withActor(f.staff().token(),actor->restarted.cancel(actor,f.tenant(),revised.validationId(),1));
        assertThat(canceled.state()).isEqualTo(kz.rm.onboard.ProductPreviewPlan.State.CANCELED);
        assertThat(canceled.requestKey()).isNull();
        var canceledReplay=sessions.withActor(f.staff().token(),actor->restarted.cancel(actor,f.tenant(),revised.validationId(),1));
        assertThat(canceledReplay).isEqualTo(canceled);
        assertThat(completeFootprint(f.tenant())).isEqualTo(before);
    }
    @Test void onboardR1bExistingSkuForeignGroupAndRevokedReadFailClosedPg()throws Exception{
        pgOnly();previewSchema();Fixture f=setup();previewGrant(f);
        sessions.withActor(f.staff().token(),actor->catalog.createDraft(actor,f.tenant(),"000123",CatalogItem.Kind.SERVICE,"ru","Existing",null));
        var before=completeFootprint(f.tenant());var engine=previewEngine();
        var context=sessions.withActor(f.staff().token(),actor->engine.issue(actor,f.tenant(),"en"));
        byte[] template=sessions.withActor(f.staff().token(),actor->engine.template(actor,f.tenant(),context.id()));
        var scanned=kz.rm.files.ProductWorkbookScanFixture.clean(
            previewInput(template,"000123","FOREIGN-GROUP","","1"),"en",context.id().toString());
        var invalid=sessions.withActor(f.staff().token(),actor->engine.validate(actor,f.tenant(),context.id(),
                new kz.rm.onboard.ProductPreviewPlan.Settings(null,null,null),scanned));
        assertThat(invalid.state()).isEqualTo(kz.rm.onboard.ProductPreviewPlan.State.INVALID);
        assertThat(invalid.previewId()).isNull();assertThat(invalid.requestKey()).isNull();
        assertThat(invalid.payload().issues()).extracting(kz.rm.onboard.ProductPreviewPlan.Issue::code).contains(
            kz.rm.onboard.ProductPreviewPlan.Code.SKU_ALREADY_EXISTS,kz.rm.onboard.ProductPreviewPlan.Code.GROUP_UNAVAILABLE,
            kz.rm.onboard.ProductPreviewPlan.Code.WAREHOUSE_REQUIRED,kz.rm.onboard.ProductPreviewPlan.Code.DOCUMENT_REQUIRED);
        assertThat(completeFootprint(f.tenant())).isEqualTo(before);
        Fixture foreign=setup();previewGrant(foreign);
        assertThatThrownBy(()->sessions.withActor(foreign.staff().token(),actor->engine.get(actor,foreign.tenant(),invalid.validationId())))
            .isInstanceOf(SecurityException.class);
        sessions.withActorAndAccounts(f.owner().token(),Set.of(f.staff().id()),actor->{
            roles.revoke(actor,f.tenant(),f.role(),DomainPermission.CATALOG_READ);return null;
        });
        assertThatThrownBy(()->sessions.withActor(f.staff().token(),actor->engine.get(actor,f.tenant(),invalid.validationId())))
            .isInstanceOf(SecurityException.class);
        assertThat(completeFootprint(f.tenant())).isEqualTo(before);
    }


    private kz.rm.onboard.AtomicProductImport importer(){
        return new kz.rm.onboard.AtomicProductImport(jdbc,sessions,authorization,scopes,catalog,previewCatalog,
            groups,inventory,importEnvironment);
    }
    private kz.rm.onboard.ProductPreviewPlan.Preview importPlan(Fixture f,String sku,String doc)throws Exception{
        var engine=previewEngine();
        var ctx=sessions.withActor(f.staff().token(),actor->engine.issue(actor,f.tenant(),"ru"));
        byte[] template=sessions.withActor(f.staff().token(),actor->engine.template(actor,f.tenant(),ctx.id()));
        var scanned=kz.rm.files.ProductWorkbookScanFixture.clean(
            previewInput(template,sku,"R0-NATIVE","123.4500","2.5000"),"ru",ctx.id().toString());
        return sessions.withActor(f.staff().token(),actor->engine.validate(actor,f.tenant(),ctx.id(),
            new kz.rm.onboard.ProductPreviewPlan.Settings(f.warehouse(),doc,null),scanned));
    }
    private kz.rm.onboard.AtomicProductImport.Confirmation confirm(kz.rm.onboard.ProductPreviewPlan.Preview p){
        return new kz.rm.onboard.AtomicProductImport.Confirmation(p.validationId(),p.previewId(),p.generation(),
            p.requestKey(),p.planDigest(),p.warningsDigest(),true);
    }
    private List<Integer> importFootprint(UUID tenant){
        var result=new java.util.ArrayList<>(completeFootprint(tenant));
        for(String table:List.of("onboard_receipt_r1c","onboard_receipt_row_r1c","onboard_document_r1c"))
            result.add(jdbc.queryForObject("SELECT count(*) FROM crm."+table+" WHERE tenant_id=?",Integer.class,tenant));
        return List.copyOf(result);
    }
    @Test void onboardR1cAtomicCommitReplayDocumentConflictAndFullRollbackPg()throws Exception{
        pgOnly();previewSchema();Fixture f=setup();previewGrant(f);
        var plan=importPlan(f,"000123","DOC-R1C");var c=confirm(plan);
        var other=importPlan(f,"000124"," DOC-R1C ");
        var before=importFootprint(f.tenant());var imp=importer();
        assertThatThrownBy(()->kz.rm.onboard.AtomicProductImportFixture.rollbackAfterEffects(imp,sessions,
            f.staff().token(),f.tenant(),c)).isInstanceOf(IllegalStateException.class)
            .hasMessage("IMPORT_TEST_ROLLBACK_AFTER_EFFECTS");
        assertThat(importFootprint(f.tenant())).isEqualTo(before);
        assertThat(sessions.withActor(f.staff().token(),actor->previewEngine().get(actor,f.tenant(),plan.validationId())).state())
            .isEqualTo(kz.rm.onboard.ProductPreviewPlan.State.READY);
        var receipt=imp.apply(f.staff().token(),f.tenant(),c);
        var row=receipt.rows().getFirst();
        assertThat(row.sku()).isEqualTo("000123");assertThat(row.groupId()).isEqualTo(f.group());
        assertThat(row.priceId()).isNotNull();assertThat(row.movementId()).isNotNull();
        assertThat(row.price()).isEqualByComparingTo("123.45");assertThat(row.after()).isEqualByComparingTo("2.5");
        assertThat(importFootprint(f.tenant())).isEqualTo(List.of(1,1,1,1,2,1,1,1,1,1,1,1));
        assertThat(jdbc.queryForObject("SELECT state FROM crm.cat_item WHERE tenant_id=? AND id=?",String.class,
            f.tenant(),row.itemId())).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_price WHERE tenant_id=? AND id=? AND item_id=?",
            Integer.class,f.tenant(),row.priceId(),row.itemId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_canonical_fact WHERE tenant_id=? AND source_id=? AND source_kind='STOCK_MOVEMENT'",
            Integer.class,f.tenant(),row.movementId())).isEqualTo(1);
        assertThat(importer().apply(f.staff().token(),f.tenant(),c)).isEqualTo(receipt);
        assertThat(importer().resultByRequest(f.staff().token(),f.tenant(),c.requestKey())).isEqualTo(receipt);
        var after=importFootprint(f.tenant());
        assertThatThrownBy(()->imp.apply(f.staff().token(),f.tenant(),confirm(other)))
            .isInstanceOfSatisfying(kz.rm.onboard.AtomicProductImport.Conflict.class,
                e->assertThat(e.code()).isEqualTo(kz.rm.onboard.AtomicProductImport.Code.DOCUMENT_ALREADY_IMPORTED));
        assertThat(importFootprint(f.tenant())).isEqualTo(after);
        var duplicate=importPlan(f,"000125","DOC-R1C");
        assertThat(duplicate.state()).isEqualTo(kz.rm.onboard.ProductPreviewPlan.State.INVALID);
        assertThat(duplicate.payload().issues()).extracting(kz.rm.onboard.ProductPreviewPlan.Issue::code)
            .contains(kz.rm.onboard.ProductPreviewPlan.Code.DOCUMENT_ALREADY_IMPORTED);
        var bad=new kz.rm.onboard.AtomicProductImport.Confirmation(c.validationId(),c.previewId(),c.generation(),
            c.requestKey(),c.planDigest(),c.warningsDigest(),false);
        assertThatThrownBy(()->imp.apply(f.staff().token(),f.tenant(),bad))
            .isInstanceOf(kz.rm.onboard.AtomicProductImport.Conflict.class);
        assertThat(importFootprint(f.tenant())).isEqualTo(after);
    }
    @Test void onboardR1cConcurrentExactKeyAndDifferentDocumentIntentPg()throws Exception{
        pgOnly();previewSchema();Fixture f=setup();previewGrant(f);
        var p=importPlan(f,"R1C-A","R1C-RACE");var other=importPlan(f,"R1C-B","R1C-RACE");
        var first=confirm(p);var second=confirm(other);
        var imp=importer();var start=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(3);
        try{
            var a=pool.submit(()->{await(start);return imp.apply(f.staff().token(),f.tenant(),first);});
            var b=pool.submit(()->{await(start);return importer().apply(f.staff().token(),f.tenant(),first);});
            var c=pool.submit(()->{
                await(start);
                try{return importer().apply(f.staff().token(),f.tenant(),second);}
                catch(kz.rm.onboard.AtomicProductImport.Conflict ex){
                    assertThat(ex.code()).isEqualTo(kz.rm.onboard.AtomicProductImport.Code.DOCUMENT_ALREADY_IMPORTED);return null;
                }
            });
            start.countDown();
            // Either intent may win. The two exact-key attempts must agree.
            kz.rm.onboard.ProductImportReceipt ra=null,rb=null;
            for(var future:List.of(a,b)){
                try{
                    var got=future.get(45,TimeUnit.SECONDS);
                    if(ra==null)ra=got;else rb=got;
                }catch(java.util.concurrent.ExecutionException ex){
                    assertThat(ex.getCause()).isInstanceOfSatisfying(kz.rm.onboard.AtomicProductImport.Conflict.class,
                        e->assertThat(e.code()).isEqualTo(kz.rm.onboard.AtomicProductImport.Code.DOCUMENT_ALREADY_IMPORTED));
                }
            }
            var rc=c.get(45,TimeUnit.SECONDS);
            if(rc==null){assertThat(ra).isNotNull();assertThat(rb).isEqualTo(ra);}
            else{assertThat(ra).isNull();assertThat(rb).isNull();}
            assertThat(importFootprint(f.tenant())).isEqualTo(List.of(1,1,1,1,2,1,1,1,1,1,1,1));
        }finally{start.countDown();pool.shutdownNow();}
    }


    private Fixture secondImporter(Fixture f){
        Account other=register();
        UUID org=jdbc.queryForObject("SELECT organization_id FROM public.iam_workspace WHERE id=?",UUID.class,f.tenant());
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org,other.id(),
            OrganizationMembershipEntity.Role.MEMBER));
        sessions.withActorAndAccounts(f.owner().token(),Set.of(other.id()),actor->{
            roles.assign(actor,f.tenant(),other.id(),f.role());
            scopes.assign(actor,f.tenant(),f.warehouse(),other.id());return null;
        });
        return new Fixture(f.tenant(),f.warehouse(),f.role(),f.group(),f.owner(),other);
    }
    @Test void onboardR1dIndependentNativeActorsSameDocumentAndSkuPg()throws Exception{
        pgOnly();previewSchema();Fixture a=setup();previewGrant(a);Fixture b=secondImporter(a);
        var imp=importer();
        var p=importPlan(a,"R1D-DOC-A","R1D-DOC");var q=importPlan(b,"R1D-DOC-B","R1D-DOC");
        var c=confirm(p);var d=confirm(q);
        var race=orderedNativeRace(a.staff(),actor->kz.rm.onboard.AtomicProductImportFixture.executeInOwningTransaction(imp,actor,a.tenant(),c),
            b.staff(),actor->kz.rm.onboard.AtomicProductImportFixture.executeInOwningTransaction(imp,actor,b.tenant(),d));
        assertThat(race.secondFailure()).isInstanceOfSatisfying(kz.rm.onboard.AtomicProductImport.Conflict.class,
            e->assertThat(e.code()).isEqualTo(kz.rm.onboard.AtomicProductImport.Code.DOCUMENT_ALREADY_IMPORTED));
        assertThat(importFootprint(a.tenant())).isEqualTo(List.of(1,1,1,1,2,1,1,1,1,1,1,1));
        assertThatThrownBy(()->imp.resultByRequest(b.staff().token(),b.tenant(),c.requestKey())).isInstanceOf(SecurityException.class);
        assertThat(imp.apply(a.staff().token(),a.tenant(),c)).isEqualTo(race.first());
        var skuA=importPlan(a,"R1D-SAME-SKU","R1D-SKU-A");var skuB=importPlan(b,"R1D-SAME-SKU","R1D-SKU-B");
        var skuRace=orderedNativeRace(a.staff(),actor->kz.rm.onboard.AtomicProductImportFixture.executeInOwningTransaction(imp,actor,a.tenant(),confirm(skuA)),
            b.staff(),actor->kz.rm.onboard.AtomicProductImportFixture.executeInOwningTransaction(imp,actor,b.tenant(),confirm(skuB)));
        // The losing transaction may reach the unique insert before the first
        // commit, or observe its SKU after waiting on an overlapping bucket.
        assertThat(skuRace.secondFailure()).isNotNull();
        if(skuRace.secondFailure() instanceof kz.rm.onboard.AtomicProductImport.Conflict e)
            assertThat(e.code()).isEqualTo(kz.rm.onboard.AtomicProductImport.Code.SKU_ALREADY_EXISTS);
        else assertThat(hasSqlState(skuRace.secondFailure(),"23505")).isTrue();
        assertThat(importFootprint(a.tenant())).isEqualTo(List.of(2,2,2,2,4,2,2,2,2,2,2,2));
    }
    @Test void onboardR1dCancelApplyBothOrdersAndExpiredPlanPg()throws Exception{
        pgOnly();previewSchema();Fixture f=setup();previewGrant(f);var imp=importer();var engine=previewEngine();
        var p=importPlan(f,"R1D-CANCEL","R1D-CANCEL");var c=confirm(p);
        var first=orderedNativeRace(f.staff(),actor->engine.cancel(actor,f.tenant(),p.validationId(),1),
            f.staff(),actor->kz.rm.onboard.AtomicProductImportFixture.executeInOwningTransaction(imp,actor,f.tenant(),c));
        assertThat(first.first().state()).isEqualTo(kz.rm.onboard.ProductPreviewPlan.State.CANCELED);
        assertThat(first.secondFailure()).isInstanceOfSatisfying(kz.rm.onboard.AtomicProductImport.Conflict.class,
            e->assertThat(e.code()).isEqualTo(kz.rm.onboard.AtomicProductImport.Code.PREVIEW_CHANGED));
        var before=importFootprint(f.tenant());
        var q=importPlan(f,"R1D-EXPIRE","R1D-EXPIRE");
        var expired=sessions.withActor(f.staff().token(),actor->{
            Instant now=jdbc.queryForObject("SELECT clock_timestamp()",java.sql.Timestamp.class).toInstant();
            return kz.rm.onboard.AtomicProductImportFixture.copyWithExpiry(jdbc,q,now.minusSeconds(31),now.minusSeconds(1));
        });
        assertThatThrownBy(()->imp.apply(f.staff().token(),f.tenant(),confirm(expired)))
            .isInstanceOfSatisfying(kz.rm.onboard.AtomicProductImport.Conflict.class,
                e->assertThat(e.code()).isEqualTo(kz.rm.onboard.AtomicProductImport.Code.PREVIEW_EXPIRED));
        assertThat(importFootprint(f.tenant())).isEqualTo(before);
        var committed=orderedNativeRace(f.staff(),actor->kz.rm.onboard.AtomicProductImportFixture.executeInOwningTransaction(imp,actor,f.tenant(),confirm(q)),
            f.staff(),actor->engine.cancel(actor,f.tenant(),q.validationId(),1));
        assertThat(committed.first()).isNotNull();
        assertThat(committed.secondFailure()).isInstanceOf(IllegalStateException.class).hasMessage("PREVIEW_TERMINAL");
        assertThat(imp.apply(f.staff().token(),f.tenant(),confirm(q))).isEqualTo(committed.first());
    }
    @Test void onboardR1dReceiptSealingAndCleanupPreserveReplayPg()throws Exception{
        pgOnly();previewSchema();Fixture f=setup();previewGrant(f);var imp=importer();
        var normal=importPlan(f,"R1D-CLEAN","R1D-CLEAN");
        // Short-lived fixture only; use the real DB clock and normal apply.
        var shortPlan=sessions.withActor(f.staff().token(),actor->{
            Instant now=jdbc.queryForObject("SELECT clock_timestamp()",java.sql.Timestamp.class).toInstant();
            return kz.rm.onboard.AtomicProductImportFixture.copyWithExpiry(jdbc,normal,now,now.plusSeconds(10));
        });
        var c=confirm(shortPlan);var receipt=imp.apply(f.staff().token(),f.tenant(),c);
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO crm.onboard_receipt_row_r1c(tenant_id,receipt_id,row_no,item_id,sku,title,item_version)
            VALUES (?,?,?,?,?,?,0)
            """,f.tenant(),receipt.id(),4,UUID.randomUUID(),"FORGED","Forged"))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE crm.onboard_validation_r1b SET payload_digest=? WHERE id=?",
            "0".repeat(64),normal.validationId())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
        while(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT clock_timestamp()>=?",Boolean.class,
                java.sql.Timestamp.from(shortPlan.payload().expiresAt())))){
            if(System.nanoTime()>until)throw new AssertionError("Preview clock did not advance");
            Thread.sleep(100);
        }
        var before=importFootprint(f.tenant());
        // Bounded cleanup may encounter earlier expired fixture rows as well.
        for(int i=0;i<10;i++){
            kz.rm.onboard.AtomicProductImportFixture.purge(jdbc,manager,100);
            if(jdbc.queryForObject("SELECT count(*) FROM crm.onboard_validation_r1b WHERE id=?",Integer.class,shortPlan.validationId())==0)break;
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.onboard_validation_r1b WHERE id=?",
            Integer.class,shortPlan.validationId())).isZero();
        assertThat(imp.apply(f.staff().token(),f.tenant(),c)).isEqualTo(receipt);
        assertThat(imp.resultByRequest(f.staff().token(),f.tenant(),c.requestKey())).isEqualTo(receipt);
        assertThat(importFootprint(f.tenant())).isEqualTo(before);
    }


    private void heavyOnboardQualification(){
        Assumptions.assumeTrue("true".equals(System.getenv("RM_ONBOARD_R1D_HEAVY")),
            "Dedicated R1D qualification required");
    }
    private int runImportWorker(String mode,Fixture f,java.nio.file.Path secret,java.nio.file.Path output)throws Exception{
        String cp=System.getProperty("surefire.test.class.path");
        if(cp==null||cp.isBlank())throw new IllegalStateException("ONBOARD_JVM_CLASSPATH_REQUIRED");
        var process=new ProcessBuilder(java.nio.file.Path.of(System.getProperty("java.home"),"bin","java").toString(),
            "-cp",cp,"kz.rm.onboard.ProductImportCrashWorker",mode,f.tenant().toString(),secret.toString(),output.toString())
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try{
            if(!process.waitFor(100,TimeUnit.SECONDS))throw new AssertionError("Onboard child JVM timeout");
            return process.exitValue();
        }finally{if(process.isAlive()){process.destroyForcibly();process.waitFor(10,TimeUnit.SECONDS);}}
    }
    @Test void onboardR1dIndependentJvmBeforeAfterCommitAndReplayPg()throws Exception{
        pgOnly();heavyOnboardQualification();previewSchema();Fixture f=setup();previewGrant(f);
        var p=importPlan(f,"R1D-JVM","R1D-JVM");var c=confirm(p);
        var dir=java.nio.file.Files.createTempDirectory("onboard-r1d-");
        var secret=dir.resolve("credential");var output=dir.resolve("receipt");
        try{
            java.nio.file.Files.createFile(secret,java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
            java.nio.file.Files.write(secret,List.of(f.staff().token(),c.validationId().toString(),c.previewId().toString(),
                Long.toString(c.generation()),c.requestKey(),c.planDigest(),c.warningsDigest()));
            var before=importFootprint(f.tenant());
            assertThat(runImportWorker("PRE",f,secret,output)).isEqualTo(86);
            assertThat(importFootprint(f.tenant())).isEqualTo(before);
            assertThat(runImportWorker("POST",f,secret,output)).isEqualTo(87);
            var committed=importer().resultByRequest(f.staff().token(),f.tenant(),c.requestKey());
            assertThat(importFootprint(f.tenant())).isEqualTo(List.of(1,1,1,1,2,1,1,1,1,1,1,1));
            var after=importFootprint(f.tenant());
            assertThat(runImportWorker("REPLAY",f,secret,output)).isZero();
            assertThat(java.nio.file.Files.readString(output)).isEqualTo(committed.id().toString());
            assertThat(importFootprint(f.tenant())).isEqualTo(after);
        }finally{java.nio.file.Files.deleteIfExists(output);java.nio.file.Files.deleteIfExists(secret);java.nio.file.Files.deleteIfExists(dir);}
    }
    @Test void onboardR1dOneThousandRowsAllOrNothingMeasurementPg()throws Exception{
        pgOnly();heavyOnboardQualification();previewSchema();Fixture f=setup();previewGrant(f);
        var engine=previewEngine();var imp=importer();
        Account manual=manualEmployee(f,secondWarehouse(f));
        // Three sizes; genuine XLSX -> scan stub -> validation -> actual owner TX.
        // Measurement candidate, not asserted SLA or production proof.
        // 1000-row timing includes invalid-preview and forced manual receipt contention.
        for(int size:List.of(10,100,1000)){
            var ctx=sessions.withActor(f.staff().token(),actor->engine.issue(actor,f.tenant(),"ru"));
            byte[] template=sessions.withActor(f.staff().token(),actor->engine.template(actor,f.tenant(),ctx.id()));
            byte[] bytes;
            try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(template));
                var out=new java.io.ByteArrayOutputStream()){
                for(int i=0;i<size;i++){
                    var row=book.getSheet("RM_DATA").createRow(i+2);
                    row.createCell(0).setCellValue("R1D-"+size+"-"+i);row.createCell(1).setCellValue("Load fixture");
                    row.createCell(3).setCellValue("R0-NATIVE");row.createCell(4).setCellValue("123.4500");row.createCell(5).setCellValue("2.5000");
                }
                book.write(out);bytes=out.toByteArray();
            }
            long start=System.nanoTime();
            var scanned=kz.rm.files.ProductWorkbookScanFixture.clean(bytes,"ru",ctx.id().toString());
            long parsed=System.nanoTime();
            var before=importFootprint(f.tenant());
            var settings=new kz.rm.onboard.ProductPreviewPlan.Settings(f.warehouse(),"R1D-LOAD-"+size,null);
            if(size==1000){
                // Reject the last physical data row; no owner writes or apply token.
                byte[] invalidBytes;
                try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bytes));
                    var out=new java.io.ByteArrayOutputStream()){
                    book.getSheet("RM_DATA").getRow(1001).getCell(3).setCellValue("UNKNOWN-GROUP");
                    book.write(out);invalidBytes=out.toByteArray();
                }
                var invalidScan=kz.rm.files.ProductWorkbookScanFixture.clean(invalidBytes,"ru",ctx.id().toString());
                var invalid=sessions.withActor(f.staff().token(),actor->engine.validate(actor,f.tenant(),ctx.id(),settings,invalidScan));
                assertThat(invalid.state()).isEqualTo(kz.rm.onboard.ProductPreviewPlan.State.INVALID);
                assertThat(invalid.requestKey()).isNull();
                assertThat(invalid.previewId()).isNull();
                assertThat(invalid.payload().issues()).anyMatch(issue->issue.rowNo()==1002&&!issue.warning());
                assertThat(importFootprint(f.tenant())).isEqualTo(before);
            }
            var p=sessions.withActor(f.staff().token(),actor->engine.validate(actor,f.tenant(),ctx.id(),settings,scanned));
            long validated=System.nanoTime();
            assertThat(p.state()).isEqualTo(kz.rm.onboard.ProductPreviewPlan.State.READY);
            assertThat(importFootprint(f.tenant())).isEqualTo(before);
            kz.rm.onboard.ProductImportReceipt receipt;
            if(size==1000){
                // Existing stock from the 10-row import; use a different key
                // in the same physical receipt bucket as a planned batch row.
                UUID existing=jdbc.queryForObject("SELECT id FROM crm.cat_item WHERE tenant_id=? AND sku=?",
                    UUID.class,f.tenant(),"R1D-10-0");
                String plannedKey=p.payload().rows().getFirst().receiptKey();
                int bucket=Math.floorMod(java.util.Arrays.hashCode(java.security.MessageDigest.getInstance("SHA-256")
                    .digest((f.tenant()+":"+plannedKey).getBytes(java.nio.charset.StandardCharsets.UTF_8))),64);
                String manualKey=keyAt(f.tenant(),bucket,"r1d-load-manual");
                assertThat(manualKey).isNotEqualTo(plannedKey);
                var race=orderedNativeRace(manual,actor->inventory.receive(actor,f.tenant(),f.warehouse(),
                    existing,manualKey,new BigDecimal("1.5000")),f.staff(),actor->
                    kz.rm.onboard.AtomicProductImportFixture.executeInOwningTransaction(imp,actor,f.tenant(),confirm(p)));
                assertThat(race.secondFailure()).isNull();
                assertThat(race.first().after()).isEqualByComparingTo("4");
                receipt=race.second();
                assertReceiptLedger(f,existing,manualKey,new BigDecimal("2.5"),new BigDecimal("4"));
                assertThat(onHand(f,f.warehouse(),existing)).isEqualByComparingTo("4");
                System.out.println("ONBOARD_R1D_MIXED_RECEIPT_WAIT_EDGE rows=1000");
            }else{
                receipt=imp.apply(f.staff().token(),f.tenant(),confirm(p));
            }
            long committed=System.nanoTime();
            assertThat(receipt.rows()).hasSize(size);
            var after=importFootprint(f.tenant());
            int manualDelta=size==1000?1:0;
            var expected=List.of(size,size,size,size,2*size,size,size+manualDelta,size+manualDelta,size+manualDelta,1,size,1);
            for(int i=0;i<expected.size();i++)assertThat(after.get(i)-before.get(i)).isEqualTo(expected.get(i));
            assertThat(imp.apply(f.staff().token(),f.tenant(),confirm(p))).isEqualTo(receipt);
            assertThat(importFootprint(f.tenant())).isEqualTo(after);
            System.out.printf(java.util.Locale.ROOT,"ONBOARD_R1D_MEASURE rows=%d bytes=%d parseMs=%.3f previewMs=%.3f applyMs=%.3f%n",
                size,bytes.length,(parsed-start)/1e6,(validated-parsed)/1e6,(committed-validated)/1e6);
        }
    }


    private kz.rm.onboard.ProductPreviewPlan.Preview mixedImportPlan(Fixture f,String tag,int size)throws Exception{
        var engine=previewEngine();
        var context=sessions.withActor(f.staff().token(),actor->engine.issue(actor,f.tenant(),"ru"));
        byte[] template=sessions.withActor(f.staff().token(),actor->engine.template(actor,f.tenant(),context.id()));
        byte[] bytes;
        try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(template));
            var out=new java.io.ByteArrayOutputStream()){
            for(int i=0;i<size;i++){
                var row=book.getSheet("RM_DATA").createRow(i+2);
                row.createCell(0).setCellValue(tag+"-"+i);row.createCell(1).setCellValue("Mixed load draft");
                row.createCell(3).setCellValue("R0-NATIVE");row.createCell(4).setCellValue("123.45");
                row.createCell(5).setCellValue("2.5");
            }
            book.write(out);bytes=out.toByteArray();
        }
        var scan=kz.rm.files.ProductWorkbookScanFixture.clean(bytes,"ru",context.id().toString());
        var p=sessions.withActor(f.staff().token(),actor->engine.validate(actor,f.tenant(),context.id(),
            new kz.rm.onboard.ProductPreviewPlan.Settings(f.warehouse(),tag,null),scan));
        assertThat(p.state()).isEqualTo(kz.rm.onboard.ProductPreviewPlan.State.READY);
        assertThat(p.payload().rows()).hasSize(size);
        return p;
    }

    private String collisionKey(Fixture f,kz.rm.onboard.ProductPreviewPlan.Preview p,String prefix)throws Exception{
        String planned=p.payload().rows().getFirst().receiptKey();
        int bucket=Math.floorMod(java.util.Arrays.hashCode(java.security.MessageDigest.getInstance("SHA-256")
            .digest((f.tenant()+":"+planned).getBytes(java.nio.charset.StandardCharsets.UTF_8))),64);
        String key=keyAt(f.tenant(),bucket,prefix);
        assertThat(key).isNotEqualTo(planned);
        return key;
    }

    private kz.rm.onboard.ProductImportReceipt executeMixed(Fixture f,VerifiedActor actor,
            kz.rm.onboard.ProductPreviewPlan.Preview p){
        return kz.rm.onboard.AtomicProductImportFixture.executeInOwningTransaction(importer(),actor,f.tenant(),confirm(p));
    }

    private void assertMixedBatch(Fixture f,kz.rm.onboard.ProductPreviewPlan.Preview p,
            kz.rm.onboard.ProductImportReceipt receipt){
        int size=p.payload().rows().size();
        assertThat(receipt.rows()).hasSize(size);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.onboard_receipt_row_r1c r
            JOIN crm.cat_item i ON i.tenant_id=r.tenant_id AND i.id=r.item_id
            JOIN crm.cat_price pr ON pr.tenant_id=r.tenant_id AND pr.id=r.price_id AND pr.item_id=r.item_id
            JOIN crm.inv_stock_balance b ON b.tenant_id=r.tenant_id AND b.item_id=r.item_id AND b.location_id=?
            JOIN crm.inv_stock_movement m ON m.tenant_id=r.tenant_id AND m.id=r.movement_id
              AND m.item_id=r.item_id AND m.location_id=b.location_id
            JOIN crm.int_canonical_fact c ON c.tenant_id=m.tenant_id AND c.source_id=m.id AND c.source_kind='STOCK_MOVEMENT'
            JOIN crm.int_movement_dimension d ON d.tenant_id=m.tenant_id AND d.movement_id=m.id
            WHERE r.tenant_id=? AND r.receipt_id=? AND i.state='DRAFT' AND i.sku=r.sku
              AND pr.unit_price=123.45 AND b.on_hand=2.5 AND b.reserved=0
              AND m.reason_code='RECEIPT' AND m.balance_before=0 AND m.balance_after=2.5
            """,Integer.class,f.warehouse(),f.tenant(),receipt.id())).isEqualTo(size);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.onboard_document_r1c WHERE tenant_id=? AND receipt_id=?",
            Integer.class,f.tenant(),receipt.id())).isEqualTo(1);
        var before=importFootprint(f.tenant());
        assertThat(importer().apply(f.staff().token(),f.tenant(),confirm(p))).isEqualTo(receipt);
        assertThat(importFootprint(f.tenant())).isEqualTo(before);
    }

    // For distinct positions, do not invent a blocking edge. Both root transactions
    // must start before either owner command, then either legal commit order is accepted.
    private <A,B> RaceResult<A,B> concurrentNativeCommands(Account a,Function<VerifiedActor,A> left,
            Account b,Function<VerifiedActor,B> right)throws Exception{
        var ready=new CountDownLatch(2);var start=new CountDownLatch(1);
        var leftPid=new CompletableFuture<Integer>();var rightPid=new CompletableFuture<Integer>();
        var tx=admittedTx();var pool=Executors.newFixedThreadPool(2);
        try{
            var first=pool.submit(()->tx.execute(status->{
                leftPid.complete(backendPid());ready.countDown();await(start);
                return sessions.withActor(a.token(),left);
            }));
            var second=pool.submit(()->tx.execute(status->{
                rightPid.complete(backendPid());ready.countDown();await(start);
                return sessions.withActor(b.token(),right);
            }));
            await(ready);
            assertThat(leftPid.get(10,TimeUnit.SECONDS)).isNotEqualTo(rightPid.get(10,TimeUnit.SECONDS));
            start.countDown();
            return new RaceResult<>(first.get(45,TimeUnit.SECONDS),second.get(45,TimeUnit.SECONDS),null);
        }finally{start.countDown();pool.shutdownNow();}
    }

    @Test void onboardR1dRepeatedBatchTransferStocktakeAndReservationPg()throws Exception{
        pgOnly();heavyOnboardQualification();previewSchema();Fixture f=setup();previewGrant(f);
        UUID target=secondWarehouse(f);Account manual=manualEmployee(f,target);
        Outcome seed=sessions.withActor(f.staff().token(),actor->compose(f,actor,"R1D-MIX-SEED","r1d-"+UUID.randomUUID()));
        Sellable published=sellable(f,manual);
        int size=100;
        // Forced owner-bucket collision in both legal orders.
        var transferFirst=mixedImportPlan(f,"R1D-MIX-TA",size);
        String transferKey=collisionKey(f,transferFirst,"r1d-mix-transfer-a");
        var a=orderedNativeRace(manual,actor->inventory.transfer(actor,f.tenant(),f.warehouse(),target,seed.item(),
            new BigDecimal("0.5"),transferKey),f.staff(),actor->executeMixed(f,actor,transferFirst));
        assertThat(a.secondFailure()).isNull();assertMixedBatch(f,transferFirst,a.second());
        var importFirst=mixedImportPlan(f,"R1D-MIX-TB",size);
        String transferKey2=collisionKey(f,importFirst,"r1d-mix-transfer-b");
        var b=orderedNativeRace(f.staff(),actor->executeMixed(f,actor,importFirst),manual,actor->
            inventory.transfer(actor,f.tenant(),f.warehouse(),target,seed.item(),new BigDecimal("0.5"),transferKey2));
        assertThat(b.secondFailure()).isNull();assertMixedBatch(f,importFirst,b.first());
        assertThat(onHand(f,f.warehouse(),seed.item())).isEqualByComparingTo("1.5");
        assertThat(onHand(f,target,seed.item())).isEqualByComparingTo("1");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.inv_stock_movement m
            JOIN crm.int_canonical_fact c ON c.tenant_id=m.tenant_id AND c.source_id=m.id AND c.source_kind='STOCK_MOVEMENT'
            JOIN crm.int_movement_dimension d ON d.tenant_id=m.tenant_id AND d.movement_id=m.id
            WHERE m.tenant_id=? AND m.item_id=? AND m.source_type='TRANSFER' AND m.source_id IN (?,?)
            """,Integer.class,f.tenant(),seed.item(),a.first().id(),b.second().id())).isEqualTo(4);

        var countFirst=mixedImportPlan(f,"R1D-MIX-SA",size);
        String countKey=collisionKey(f,countFirst,"r1d-mix-count-a");
        var c=orderedNativeRace(manual,actor->inventory.startStocktake(actor,f.tenant(),f.warehouse(),List.of(seed.item()),countKey),
            f.staff(),actor->executeMixed(f,actor,countFirst));
        assertThat(c.secondFailure()).isNull();assertMixedBatch(f,countFirst,c.second());
        assertThat(c.first().lines().getFirst().bookOnHand()).isEqualByComparingTo("1.5");
        sessions.withActor(manual.token(),actor->inventory.cancelStocktake(actor,f.tenant(),c.first().id()));

        var batchFirst=mixedImportPlan(f,"R1D-MIX-SB",size);
        String countKey2=collisionKey(f,batchFirst,"r1d-mix-count-b");
        var e=orderedNativeRace(f.staff(),actor->executeMixed(f,actor,batchFirst),manual,actor->
            inventory.startStocktake(actor,f.tenant(),f.warehouse(),List.of(seed.item()),countKey2));
        assertThat(e.secondFailure()).isNull();assertMixedBatch(f,batchFirst,e.first());
        assertThat(e.second().lines().getFirst().bookOnHand()).isEqualByComparingTo("1.5");
        sessions.withActor(manual.token(),actor->inventory.cancelStocktake(actor,f.tenant(),e.second().id()));

        var reservationPlan=mixedImportPlan(f,"R1D-MIX-R",size);
        UUID order=place(published,1);
        var reservedRace=concurrentNativeCommands(f.staff(),actor->executeMixed(f,actor,reservationPlan),
            manual,actor->sales.confirm(actor,f.tenant(),order,f.warehouse()));
        assertMixedBatch(f,reservationPlan,reservedRace.first());
        assertThat(reservedRace.second().status()).isEqualTo("CONFIRMED");
        assertReservation(f,published.item(),order,1);
        assertThat(onHand(f,f.warehouse(),published.item())).isEqualByComparingTo("2.5");
        assertThat(reserved(f,published.item())).isEqualByComparingTo("1");

        var count=counted(f,manual,seed.item(),new BigDecimal("2"));
        var postPlan=mixedImportPlan(f,"R1D-MIX-POST",size);
        var posted=concurrentNativeCommands(f.staff(),actor->executeMixed(f,actor,postPlan),
            manual,actor->inventory.postStocktake(actor,f.tenant(),count.id(),"r1d-"+UUID.randomUUID()));
        assertMixedBatch(f,postPlan,posted.first());
        assertThat(posted.second().status()).isEqualTo("POSTED");
        assertThat(onHand(f,f.warehouse(),seed.item())).isEqualByComparingTo("2");
        assertThat(onHand(f,target,seed.item())).isEqualByComparingTo("1");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.inv_stock_movement m
            JOIN crm.int_canonical_fact c ON c.tenant_id=m.tenant_id AND c.source_id=m.id AND c.source_kind='STOCK_MOVEMENT'
            JOIN crm.int_movement_dimension d ON d.tenant_id=m.tenant_id AND d.movement_id=m.id
            WHERE m.tenant_id=? AND m.source_type='STOCKTAKE' AND m.source_id=?
              AND m.balance_before=1.5 AND m.balance_after=2 AND m.delta_quantity=0.5
            """,Integer.class,f.tenant(),count.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.onboard_receipt_r1c WHERE tenant_id=?",
            Integer.class,f.tenant())).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.onboard_receipt_row_r1c WHERE tenant_id=?",
            Integer.class,f.tenant())).isEqualTo(6*size);
        System.out.println("ONBOARD_R1D_REPEATED_MIXED_BATCHES count=6 rowsPerBatch=100");
    }

    @Test void onboardR1dCandidateSchemaOnPopulatedOwnersPreservesExistingFactsPg()throws Exception{
        pgOnly();Fixture f=setup();
        Outcome existing=sessions.withActor(f.staff().token(),actor->compose(f,actor,"R1D-POPULATED-SEED","r1d-"+UUID.randomUUID()));
        var before=completeFootprint(f.tenant());
        previewSchema();previewSchema(); // test-only idempotent candidate DDL, not Liquibase admission
        assertThat(completeFootprint(f.tenant())).isEqualTo(before);
        assertThat(onHand(f,f.warehouse(),existing.item())).isEqualByComparingTo("2.5");
        previewGrant(f);
        var p=importPlan(f,"R1D-POPULATED-NEW","R1D-POPULATED-DOC");
        var receipt=importer().apply(f.staff().token(),f.tenant(),confirm(p));
        assertMixedBatch(f,p,receipt);
        assertThat(onHand(f,f.warehouse(),existing.item())).isEqualByComparingTo("2.5");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_canonical_fact WHERE tenant_id=? AND source_id=? AND source_kind='STOCK_MOVEMENT'",
            Integer.class,f.tenant(),existing.movement())).isEqualTo(1);
    }

    @Test void onboardR1dFinalContextAndPreviewQuotaPg()throws Exception{
        pgOnly();previewSchema();Fixture f=setup();previewGrant(f);var engine=previewEngine();
        var before=importFootprint(f.tenant());
        for(int n=0;n<19;n++)sessions.withActor(f.staff().token(),actor->engine.issue(actor,f.tenant(),"ru"));
        var race=orderedNativeRace(f.staff(),actor->engine.issue(actor,f.tenant(),"ru"),
            f.staff(),actor->engine.issue(actor,f.tenant(),"ru"));
        assertThat(race.secondFailure()).isNotNull();
        assertThat(hasSqlState(race.secondFailure(),"23514")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.onboard_template_context_r1b WHERE tenant_id=? AND actor_id=?",
            Integer.class,f.tenant(),f.staff().id())).isEqualTo(20);
        var ctx=race.first();
        byte[] template=sessions.withActor(f.staff().token(),actor->engine.template(actor,f.tenant(),ctx.id()));
        var scanned=kz.rm.files.ProductWorkbookScanFixture.clean(
            previewInput(template,"R1D-INVALID","UNKNOWN-GROUP","","1"),"ru",ctx.id().toString());
        var settings=new kz.rm.onboard.ProductPreviewPlan.Settings(f.warehouse(),"R1D-QUOTA",null);
        for(int n=0;n<20;n++){
            var plan=sessions.withActor(f.staff().token(),actor->engine.validate(actor,f.tenant(),ctx.id(),settings,scanned));
            assertThat(plan.state()).isEqualTo(kz.rm.onboard.ProductPreviewPlan.State.INVALID);
        }
        assertThatThrownBy(()->sessions.withActor(f.staff().token(),actor->
            engine.validate(actor,f.tenant(),ctx.id(),settings,scanned)))
            .satisfies(ex->assertThat(hasSqlState(ex,"23514")).isTrue());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.onboard_validation_r1b WHERE tenant_id=? AND actor_id=?",
            Integer.class,f.tenant(),f.staff().id())).isEqualTo(20);
        Fixture other=secondImporter(f);
        var otherContext=sessions.withActor(other.staff().token(),actor->engine.issue(actor,other.tenant(),"en"));
        assertThat(otherContext).isNotNull();
        assertThat(importFootprint(f.tenant())).isEqualTo(before);
    }
}
