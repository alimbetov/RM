package kz.rm.iam;

import kz.rm.autoorder.AutoOrderService;
import kz.rm.catalog.CatalogItem;
import kz.rm.catalog.CatalogItemService;
import kz.rm.inventory.AuthenticatedInventoryCommands;
import kz.rm.organization.AuthenticatedOrganizationLocations;
import kz.rm.organization.OrganizationLocationEntity;
import kz.rm.organization.TenantCurrencyPolicyService;
import kz.rm.sales.AuthenticatedSalesCommands;
import kz.rm.security.kms.TenantKeyService;
import kz.rm.storefront.StorefrontManagementService;
import kz.rm.storefront.StorefrontOfferService;
import kz.rm.tasks.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/**
 * VE-B01..08: lifecycle continuity through signed service boundaries.
 * B07 sequential revoke/regrant here complements the existing actual PostgreSQL
 * commit-order tests in SalesInventoryRbacQualificationTest, not replaces them.
 * Only synthetic account identities are inserted as fixtures. SQL is read-only.
 */
@SpringBootTest(properties={
    "rm.mvp.service-mode.enabled=true",
    "rm.currency.commerce-admission.enabled=true",
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
class VirtualEnterpriseWorkforceSimulationTest {
    @Autowired UserAccountRepository users;
    @Autowired EmailIdentityService emails;
    @Autowired EmailIdentityCrypto emailCrypto;
    @Autowired SelfServiceTenantOnboardingService onboarding;
    @Autowired TenantMemberEnrollmentService enrollment;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired TenantCurrencyPolicyService currencies;
    @Autowired AuthenticatedOrganizationLocations locations;
    @Autowired WarehouseStaffScopeService warehouseScope;
    @Autowired TenantKeyService tenantKeys;
    @Autowired CatalogItemService catalog;
    @Autowired StorefrontManagementService stores;
    @Autowired StorefrontOfferService offers;
    @Autowired AuthenticatedInventoryCommands stock;
    @Autowired AutoOrderService checkout;
    @Autowired AuthenticatedSalesCommands sales;
    @Autowired TenantAccessStatusService access;
    @Autowired TenantOwnershipTransferService transfers;
    @Autowired TaskService tasks;
    @Autowired ReportingHierarchyService hierarchy;
    @Autowired TenantEmployeeSeparationService separation;
    @Autowired EmployeeResponsibilityRecoveryService recovery;
    @Autowired MyAccessService myAccess;
    @Autowired kz.rm.crm.AuthenticatedCrmCommands crm;
    @Autowired kz.rm.crm.AuthenticatedCrmQueries crmReads;
    @Autowired kz.rm.crm.CrmInteractionService interactions;
    @Autowired kz.rm.sales.SalesOrderPreparationService picking;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;

    private byte[] personEnvelope(UUID tenant,UUID person){
        return jdbc.queryForObject("SELECT name_envelope FROM crm_pii.customer_secret WHERE tenant_id=? AND customer_id=?",
                byte[].class,tenant,person);
    }

    private void assertKeyUnchanged(UUID tenant,kz.rm.security.kms.TenantKeyEntity.Slot before){
        var current=tenantKeys.active(tenant);
        assertThat(current.generation()).isEqualTo(before.generation());
        assertThat(current.status()).isEqualTo(before.status());
        assertThat(current.wrappingKeyId()).isEqualTo(before.wrappingKeyId());
        assertThat(current.wrappedKey()).containsExactly(before.wrappedKey());
    }

    private UUID account(String prefix) {
        return users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),prefix+"-"+UUID.randomUUID(),prefix)).getId();
    }

    private static JourneySignedActorFixture signedActors;
    @org.junit.jupiter.api.BeforeAll static void startIssuer() throws Exception { signedActors=new JourneySignedActorFixture(); }
    @org.junit.jupiter.api.AfterAll static void stopIssuer(){ if(signedActors!=null)signedActors.close(); }
    private VerifiedActor actor(UUID user){ return signedActors.resolve(jdbc,users,user); }

    private void proveInitialOwnerEmail(UUID ownerId) {
        emails.requestInitialVerification(actor(ownerId),
                "bus-owner-"+UUID.randomUUID()+"@example.kz");
        Object[] challenge=jdbc.query("""
                SELECT c.id,c.token_envelope
                FROM public.iam_email_verification_challenge c
                JOIN public.iam_email_identity e ON e.id=c.email_identity_id
                WHERE e.user_id=? AND c.purpose='REGISTRATION'
                ORDER BY c.created_at DESC
                """,rs->{
                    if(!rs.next())throw new AssertionError("Missing registration proof");
                    return new Object[]{rs.getObject(1,UUID.class),rs.getBytes(2)};
                },ownerId);
        assertThat(emails.verifyRegistration((UUID)challenge[0],
                emailCrypto.decrypt((byte[])challenge[1]))).isTrue();
    }



    private static final BigDecimal PRICE=new BigDecimal("75.0000");
    private static final List<DomainPermission> OPERATIONS=List.of(
            DomainPermission.ORGANIZATION_LOCATION_WRITE,
            DomainPermission.CATALOG_WRITE,DomainPermission.CATALOG_PRICE_MANAGE,
            DomainPermission.CATALOG_PUBLISH,
            DomainPermission.STOREFRONT_OFFER_MANAGE,DomainPermission.STOREFRONT_OFFER_PUBLISH,
            DomainPermission.INVENTORY_RECEIVE,DomainPermission.INVENTORY_STOCK_READ,
            DomainPermission.SALES_ORDER_CONFIRM,DomainPermission.INVENTORY_RESERVE,
            DomainPermission.SALES_ORDER_FULFILL,DomainPermission.INVENTORY_FULFILL,
            DomainPermission.SALES_ORDER_READ,DomainPermission.SALES_ORDER_CANCEL,
            DomainPermission.INVENTORY_RELEASE,
            DomainPermission.TASK_MANAGE,DomainPermission.TASK_READ,DomainPermission.TASK_EXECUTE,
            DomainPermission.CRM_WRITE,DomainPermission.CRM_READ);

    private record Business(UUID tenant,UUID organization,UUID ownerId,VerifiedActor owner,UUID role,
                            UUID warehouse,UUID sku,UUID offer,String slug) {}

    private String key(String purpose){return "ve-"+purpose+"-"+UUID.randomUUID();}

    private Business openBusiness(String name){
        UUID ownerId=account("ve-owner"), tenant=UUID.randomUUID();
        proveInitialOwnerEmail(ownerId);
        VerifiedActor owner=actor(ownerId);
        var result=onboarding.createFirstTenant(owner,tenant,"VE "+name+" LLP","VE "+name,"KZ");
        assertThat(result.tenantId()).isEqualTo(tenant);
        assertThat(result.ownerUserId()).isEqualTo(ownerId);
        assertThat(onboarding.createFirstTenant(owner,tenant,"VE "+name+" LLP","VE "+name,"KZ"))
                .isEqualTo(result);
        assertThat(onboarding.selectTenant(owner,tenant).tenantId()).isEqualTo(tenant);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_workspace WHERE id=? AND organization_id=? AND status='ACTIVE'",
                Long.class,tenant,result.organizationId())).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_org_membership WHERE organization_id=?",
                Long.class,result.organizationId())).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_org_membership WHERE organization_id=? AND user_id=? AND role='OWNER' AND status='ACTIVE'",
                Long.class,result.organizationId(),ownerId)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_rbac_event WHERE tenant_id=? AND action_code='TENANT_PROVISIONED'",
                Long.class,tenant)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_user_role WHERE tenant_id=?",
                Long.class,tenant)).isZero();

        // B02: sole owner has no implicit functional permission. Explicit
        // operational opt-in is the only supported self-assignment path.
        String kato=jdbc.queryForObject("""
                SELECT code FROM public.ref_kato_territory
                WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
                """,String.class);
        assertThatThrownBy(()->catalog.createDraft(owner,tenant,key("denied"),
                CatalogItem.Kind.PRODUCT,"ru","VE denied",null)).isInstanceOf(SecurityException.class);
        var role=roles.createRole(owner,tenant,"VE_OPERATIONS","VE operations");
        for(var permission:OPERATIONS)roles.grant(owner,tenant,role.id(),permission);
        assertThatThrownBy(()->roles.assign(owner,tenant,ownerId,role.id())).isInstanceOf(SecurityException.class);
        roles.assignOwnWorkingRole(owner,tenant,role.id());
        roles.assignOwnWorkingRole(owner,tenant,role.id());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='ROLE_ASSIGNED' AND actor_user_id=? AND target_user_id=?
                """,Long.class,tenant,ownerId,ownerId)).isEqualTo(1L);
        roles.enable(owner,tenant);
        currencies.initialize(owner,tenant);
        tenantKeys.provision(tenant);
        var warehouse=locations.create(owner,tenant,OrganizationLocationEntity.Type.WAREHOUSE,
                "VE stock",kato,"VE stock address");
        warehouseScope.assign(owner,tenant,warehouse.id(),ownerId);
        var draft=catalog.createDraft(owner,tenant,key("sku"),CatalogItem.Kind.PRODUCT,"ru","VE product",null);
        var priced=catalog.addPriceRevision(owner,tenant,draft.id(),new BigDecimal("50.0000"),
                "KZT",Instant.now().minusSeconds(100),draft.rowVersion());
        var item=catalog.publish(owner,tenant,priced.id(),priced.rowVersion());
        var storeDraft=stores.createDraft(owner,tenant,key("store"));
        var store=stores.publish(owner,tenant,storeDraft.id(),storeDraft.rowVersion());
        var offerDraft=offers.createDraft(owner,tenant,item.id(),"VE product",PRICE,"KZT");
        var offer=offers.publish(owner,tenant,offerDraft.id(),offerDraft.rowVersion());
        stock.receive(owner,tenant,warehouse.id(),item.id(),key("receipt"),BigDecimal.TEN);
        var b=new Business(tenant,result.organizationId(),ownerId,owner,role.id(),warehouse.id(),item.id(),offer.id(),store.slug());
        balance(b,10,0);
        return b;
    }

    private void enroll(Business b,UUID id,VerifiedActor staff){
        assertThat(enrollment.invite(b.owner(),b.tenant(),id).status()).isEqualTo("INVITED");
        assertThat(enrollment.accept(staff,b.tenant()).status()).isEqualTo("ACTIVE");
        assertThat(member(b,id)).isEqualTo("MEMBER:ACTIVE");
        hierarchy.setManager(b.owner(),b.tenant(),id,b.ownerId(),0);
    }

    private void delegate(Business b,UUID id){
        roles.assign(b.owner(),b.tenant(),id,b.role());
        warehouseScope.assign(b.owner(),b.tenant(),b.warehouse(),id);
    }

    private String member(Business b,UUID id){
        return jdbc.queryForObject("""
                SELECT role||':'||status FROM public.iam_org_membership
                WHERE organization_id=? AND user_id=?
                """,String.class,b.organization(),id);
    }

    private UUID place(Business b,int quantity){
        UUID id=checkout.checkout(b.slug(),key("buyer")+"@example.kz",key("checkout"),
                List.of(new AutoOrderService.Line(b.offer(),quantity))).order().orderId();
        CheckoutCanonicalEvidence.assertPlaced(jdbc,b.tenant(),id);
        order(b,id,"PLACED",quantity);
        return id;
    }

    private void order(Business b,UUID id,String status,int quantity){
        assertThat(jdbc.queryForObject("SELECT status FROM crm.sales_order WHERE tenant_id=? AND id=?",
                String.class,b.tenant(),id)).isEqualTo(status);
        assertThat(jdbc.queryForObject("SELECT total_amount FROM crm.sales_order WHERE tenant_id=? AND id=?",
                BigDecimal.class,b.tenant(),id)).isEqualByComparingTo(PRICE.multiply(BigDecimal.valueOf(quantity)));
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id=? AND order_id=? AND state='ACTIVE'
                """,Long.class,b.tenant(),id)).isEqualTo("CONFIRMED".equals(status)?1L:0L);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_movement
                WHERE tenant_id=? AND source_type='SALES_ORDER' AND source_id=? AND movement_kind='FULFILLMENT'
                """,Long.class,b.tenant(),id)).isEqualTo("COMPLETED".equals(status)?1L:0L);
    }

    private void balance(Business b,int onHand,int reserved){
        assertThat(jdbc.queryForObject("""
                SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?
                """,BigDecimal.class,b.tenant(),b.warehouse(),b.sku())).isEqualByComparingTo(BigDecimal.valueOf(onHand));
        assertThat(jdbc.queryForObject("""
                SELECT reserved FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?
                """,BigDecimal.class,b.tenant(),b.warehouse(),b.sku())).isEqualByComparingTo(BigDecimal.valueOf(reserved));
    }

    private List<Object> snapshot(Business b,UUID id){
        return JourneySqlEvidence.orderAndStock(jdbc,b.tenant(),id,b.warehouse(),b.sku());
    }

    private List<Object> taskSnapshot(Business b,UUID id){
        return List.of(jdbc.queryForList("SELECT * FROM crm.task_item WHERE tenant_id=? AND id=?",b.tenant(),id),
                jdbc.queryForList("SELECT * FROM crm.task_event WHERE tenant_id=? AND task_id=? ORDER BY new_version",b.tenant(),id));
    }

    private void confirm(Business b,VerifiedActor actor,UUID id){
        assertThat(sales.confirm(actor,b.tenant(),id,b.warehouse()).status()).isEqualTo("CONFIRMED");
        CheckoutCanonicalEvidence.assertStatus(jdbc,b.tenant(),id,"CONFIRMED");
    }

    private void fulfill(Business b,VerifiedActor actor,UUID id){
        assertThat(sales.fulfill(actor,b.tenant(),id).status()).isEqualTo("COMPLETED");
        CheckoutCanonicalEvidence.assertStatus(jdbc,b.tenant(),id,"COMPLETED");
    }

    private void assertRehireBlocked(Business b,UUID employee,long version,UUID key){
        assertThatThrownBy(()->enrollment.rehire(b.owner(),b.tenant(),employee,version,key))
            .isInstanceOfSatisfying(IamLifecycleException.class,e->
                assertThat(e.code()).isEqualTo(IamLifecycleException.Code.IAM_RESPONSIBILITY_RECOVERY_REQUIRED));
    }

    @Test
    void enterpriseMultiWarehouseLifecycleConservesStockAndIsolatesStaff(){
        Business a=openBusiness("Multi-A"), b=openBusiness("Multi-B");
        UUID firstId=account("ve-first-warehouse"), secondId=account("ve-second-warehouse");
        var first=actor(firstId);var second=actor(secondId);
        enroll(a,firstId,first);enroll(a,secondId,second);enroll(b,firstId,first);
        delegate(a,firstId);delegate(b,firstId);
        roles.assign(a.owner(),a.tenant(),secondId,a.role());
        roles.grant(a.owner(),a.tenant(),a.role(),DomainPermission.ORGANIZATION_LOCATION_READ);
        roles.grant(a.owner(),a.tenant(),a.role(),DomainPermission.INVENTORY_ADJUST);
        String kato=jdbc.queryForObject("""
            SELECT code FROM public.ref_kato_territory
            WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
            """,String.class);
        var branch=locations.create(a.owner(),a.tenant(),OrganizationLocationEntity.Type.BRANCH,"VE branch",kato,null);
        var point=locations.create(a.owner(),a.tenant(),OrganizationLocationEntity.Type.POINT_OF_SALE,"VE shop",kato,null);
        var east=locations.create(a.owner(),a.tenant(),OrganizationLocationEntity.Type.WAREHOUSE,"VE east depot",kato,null);
        warehouseScope.assign(a.owner(),a.tenant(),east.id(),secondId);
        warehouseScope.assign(a.owner(),a.tenant(),east.id(),a.ownerId());
        // Reporting admission is transaction-bound; keep the rest of the journey
        // outside this transaction so that service commits remain independently visible.
        var hierarchyTx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        hierarchyTx.executeWithoutResult(status->{
            assertThat(hierarchy.isDirectReport(a.owner(),a.tenant(),firstId)).isTrue();
            assertThat(hierarchy.isDirectReport(a.owner(),a.tenant(),secondId)).isTrue();
        });
        assertThat(locations.search(first,a.tenant(),null,0,20).getTotalElements()).isEqualTo(4);
        assertThatThrownBy(()->warehouseScope.assign(a.owner(),a.tenant(),branch.id(),firstId)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->warehouseScope.assign(a.owner(),a.tenant(),point.id(),firstId)).isInstanceOf(IllegalArgumentException.class);
        String transferKey=key("multi");
        assertThatThrownBy(()->stock.transfer(first,a.tenant(),a.warehouse(),east.id(),a.sku(),BigDecimal.valueOf(4),transferKey)).isInstanceOf(SecurityException.class);
        balance(a,10,0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_transfer WHERE tenant_id=?",Long.class,a.tenant())).isZero();
        var transfer=stock.transfer(a.owner(),a.tenant(),a.warehouse(),east.id(),a.sku(),BigDecimal.valueOf(4),transferKey);
        assertThat(stock.transfer(a.owner(),a.tenant(),a.warehouse(),east.id(),a.sku(),BigDecimal.valueOf(4),transferKey).id()).isEqualTo(transfer.id());
        balance(a,6,0);multiBalance(a,east.id(),4,0);
        UUID sale=place(a,3);
        assertThatThrownBy(()->sales.confirm(first,a.tenant(),sale,east.id())).isInstanceOf(SecurityException.class);
        assertThat(sales.confirm(second,a.tenant(),sale,east.id()).status()).isEqualTo("CONFIRMED");
        multiBalance(a,east.id(),4,3);
        assertThatThrownBy(()->locations.deactivate(a.owner(),a.tenant(),east.id(),0)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->stock.transfer(a.owner(),a.tenant(),east.id(),a.warehouse(),a.sku(),BigDecimal.valueOf(2),key("reserved"))).isInstanceOf(IllegalStateException.class);
        warehouseScope.revoke(a.owner(),a.tenant(),east.id(),secondId);
        assertThatThrownBy(()->sales.fulfill(second,a.tenant(),sale)).isInstanceOf(SecurityException.class);
        multiBalance(a,east.id(),4,3);
        assertThat(sales.fulfill(a.owner(),a.tenant(),sale).status()).isEqualTo("COMPLETED");
        order(a,sale,"COMPLETED",3);
        multiBalance(a,east.id(),1,0);
        var paused=locations.deactivate(a.owner(),a.tenant(),east.id(),0);
        assertThatThrownBy(()->stock.transfer(a.owner(),a.tenant(),east.id(),a.warehouse(),a.sku(),BigDecimal.ONE,key("paused"))).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->locations.close(a.owner(),a.tenant(),east.id(),paused.rowVersion())).isInstanceOf(IllegalStateException.class);
        var active=locations.reactivate(a.owner(),a.tenant(),east.id(),paused.rowVersion());
        stock.transfer(a.owner(),a.tenant(),east.id(),a.warehouse(),a.sku(),BigDecimal.ONE,key("drain"));
        multiBalance(a,east.id(),0,0);balance(a,7,0);
        var inactive=locations.deactivate(a.owner(),a.tenant(),east.id(),active.rowVersion());
        var closed=locations.close(a.owner(),a.tenant(),east.id(),inactive.rowVersion());
        assertThat(closed.status()).isEqualTo(OrganizationLocationEntity.Status.CLOSED);
        assertThatThrownBy(()->locations.reactivate(a.owner(),a.tenant(),east.id(),closed.rowVersion())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->warehouseScope.assign(a.owner(),a.tenant(),east.id(),secondId)).isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_transfer WHERE tenant_id=?",Long.class,a.tenant())).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT sum(delta_quantity) FROM crm.inv_stock_movement WHERE tenant_id=? AND item_id=?",BigDecimal.class,a.tenant(),a.sku())).isEqualByComparingTo("7");
        assertThat(jdbc.queryForObject("SELECT sum(on_hand) FROM crm.inv_stock_balance WHERE tenant_id=? AND item_id=?",BigDecimal.class,a.tenant(),a.sku())).isEqualByComparingTo("7");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id=? AND state='ACTIVE'",Long.class,a.tenant())).isZero();
        assertThat(locations.get(a.owner(),a.tenant(),branch.id()).status()).isEqualTo(OrganizationLocationEntity.Status.ACTIVE);
        assertThat(locations.get(a.owner(),a.tenant(),point.id()).status()).isEqualTo(OrganizationLocationEntity.Status.ACTIVE);
        balance(b,10,0);
        UUID foreignSale=place(b,2);
        confirm(b,first,foreignSale);fulfill(b,first,foreignSale);
        balance(b,8,0);balance(a,7,0);
        assertThatThrownBy(()->locations.get(first,a.tenant(),b.warehouse())).isInstanceOf(IllegalArgumentException.class);
    }

    private void multiBalance(Business b,UUID warehouse,int onHand,int reserved){
        assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
            BigDecimal.class,b.tenant(),warehouse,b.sku())).isEqualByComparingTo(BigDecimal.valueOf(onHand));
        assertThat(jdbc.queryForObject("SELECT reserved FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
            BigDecimal.class,b.tenant(),warehouse,b.sku())).isEqualByComparingTo(BigDecimal.valueOf(reserved));
    }

    @Test
    void enterpriseContinuesThroughHiringSuspensionHandoffAndOwnerTransfer(){
        // B01/B02: real onboarding, owner opt-in, first sale without employees.
        Business a=openBusiness("A"), b=openBusiness("B");
        UUID first=place(a,2);
        confirm(a,a.owner(),first);
        fulfill(a,a.owner(),first);
        order(a,first,"COMPLETED",2);
        balance(a,8,0);
        var firstHistory=jdbc.queryForList("""
                SELECT id,event_type,occurred_at FROM crm.sales_order_status_event
                WHERE tenant_id=? AND order_id=? ORDER BY id
                """,a.tenant(),first);

        // B03/B04: same signed employee joins two independent businesses.
        UUID staffId=account("ve-shared"), replacementId=account("ve-replacement");
        VerifiedActor staff=actor(staffId), replacement=actor(replacementId);
        enroll(a,staffId,staff); enroll(b,staffId,staff); enroll(a,replacementId,replacement);
        UUID pending=place(a,3), other=place(b,1);
        var before=snapshot(a,pending);
        assertThatThrownBy(()->sales.confirm(staff,a.tenant(),pending,a.warehouse())).isInstanceOf(SecurityException.class);
        assertThat(snapshot(a,pending)).isEqualTo(before);
        delegate(a,staffId); delegate(a,replacementId);
        var otherBefore=snapshot(b,other);
        assertThatThrownBy(()->sales.confirm(staff,b.tenant(),other,b.warehouse())).isInstanceOf(SecurityException.class);
        assertThat(snapshot(b,other)).isEqualTo(otherBefore);
        delegate(b,staffId);
        confirm(a,staff,pending);
        confirm(b,staff,other);
        balance(a,8,3); balance(b,10,1);

        String kato=jdbc.queryForObject("""
            SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
            """,String.class);
        var customer=crm.createCompany(a.owner(),a.tenant(),"VE responsibility customer",kato);
        // Separate PII grants from operational roles; real encrypted CRM writes.
        roles.grant(a.owner(),a.tenant(),a.role(),DomainPermission.CRM_PII_READ);
        roles.grant(b.owner(),b.tenant(),b.role(),DomainPermission.CRM_PII_READ);
        var personA=crm.createPerson(a.owner(),a.tenant(),"VE private person A",kato);
        var personB=crm.createPerson(b.owner(),b.tenant(),"VE private person B",kato);
        var contactA=crm.addContact(a.owner(),a.tenant(),customer.id(),"VE private contact",
                "ve-"+UUID.randomUUID()+"@example.kz",null);
        var contactBefore=crmReads.getContact(staff,a.tenant(),contactA.id());
        assertThat(contactBefore.name()).isEqualTo("VE private contact");
        assertThat(crmReads.getCustomer(staff,a.tenant(),personA.id()).name()).isEqualTo("VE private person A");
        assertThat(crmReads.getCustomer(staff,b.tenant(),personB.id()).name()).isEqualTo("VE private person B");
        var keysA=tenantKeys.active(a.tenant());
        var keysB=tenantKeys.active(b.tenant());
        assertThat(java.util.Arrays.equals(keysA.wrappedKey(),keysB.wrappedKey())).isFalse();
        byte[] cipherA=personEnvelope(a.tenant(),personA.id());
        byte[] cipherB=personEnvelope(b.tenant(),personB.id());
        assertThat(cipherA).isNotEmpty();
        assertThat(cipherB).isNotEmpty();

        var interaction=interactions.record(a.owner(),a.tenant(),customer.id(),null,
            kz.rm.crm.CrmInteractionService.Kind.CALL,staffId,Instant.now(),Instant.now().plusSeconds(3600),key("crm"));
        var work=picking.getPickingWork(a.owner(),a.tenant(),pending,a.warehouse());
        var picker=picking.assignPicker(a.owner(),a.tenant(),pending,a.warehouse(),staffId,work.rowVersion(),key("picker"));
        assertThat(picking.getPickingWork(a.owner(),a.tenant(),pending,a.warehouse()).assignee()).isEqualTo(staffId);
        var task=tasks.create(a.owner(),a.tenant(),"Review order",staffId,
                Instant.now().plusSeconds(3600),key("task"));
        var started=tasks.start(staff,a.tenant(),task.id(),task.version());
        assertThat(started.state().name()).isEqualTo("IN_PROGRESS");

        // B05: immediate loss of A access; no automatic cancellation, task
        // rewrite, reservation release or global B membership suspension.
        var pendingBefore=snapshot(a,pending);
        var taskBefore=taskSnapshot(a,task.id());
        access.suspendMember(a.owner(),a.tenant(),staffId);
        access.suspendMember(a.owner(),a.tenant(),staffId);
        assertThat(member(a,staffId)).isEqualTo("MEMBER:SUSPENDED");
        assertThat(member(b,staffId)).isEqualTo("MEMBER:ACTIVE");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='MEMBER_SUSPENDED' AND target_user_id=?
                """,Long.class,a.tenant(),staffId)).isEqualTo(1L);
        assertThatThrownBy(()->sales.fulfill(staff,a.tenant(),pending)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.complete(staff,a.tenant(),task.id(),started.version())).isInstanceOf(SecurityException.class);
        assertThat(snapshot(a,pending)).isEqualTo(pendingBefore);
        assertThat(taskSnapshot(a,task.id())).isEqualTo(taskBefore);
        assertThat(tasks.managerUnavailableAssigneeTasks(a.owner(),a.tenant(),20,null).items())
                .extracting(TaskService.Task::id).containsExactly(task.id());
        assertThat(tasks.managerUnavailableAssigneeTasks(b.owner(),b.tenant(),20,null).items()).isEmpty();
        fulfill(b,staff,other);
        order(b,other,"COMPLETED",1); balance(b,9,0);
        assertThat(snapshot(a,pending)).isEqualTo(pendingBefore);

        // B06: final separation with live obligations in all three domains.
        long suspendedVersion=jdbc.queryForObject("""
            SELECT row_version FROM public.iam_org_membership WHERE organization_id=? AND user_id=?
            """,Long.class,a.organization(),staffId);
        long leftVersion=separation.offboard(a.owner(),a.tenant(),staffId,suspendedVersion).rowVersion();
        assertThat(member(a,staffId)).isEqualTo("MEMBER:LEFT");
        assertThatThrownBy(()->crmReads.getCustomer(staff,a.tenant(),personA.id())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->crmReads.getContact(staff,a.tenant(),contactA.id())).isInstanceOf(SecurityException.class);
        assertThat(crmReads.getCustomer(replacement,a.tenant(),personA.id()).name()).isEqualTo("VE private person A");
        assertThat(crmReads.getContact(replacement,a.tenant(),contactA.id())).isEqualTo(contactBefore);
        assertThat(crmReads.getCustomer(staff,b.tenant(),personB.id()).name()).isEqualTo("VE private person B");
        assertKeyUnchanged(a.tenant(),keysA);
        assertKeyUnchanged(b.tenant(),keysB);
        assertThat(personEnvelope(a.tenant(),personA.id())).containsExactly(cipherA);
        assertThat(personEnvelope(b.tenant(),personB.id())).containsExactly(cipherB);

        assertThat(member(b,staffId)).isEqualTo("MEMBER:ACTIVE");
        assertThat(recovery.review(a.owner(),a.tenant(),staffId).pending()).containsExactlyInAnyOrderEntriesOf(
            java.util.Map.of(EmployeeResponsibilityProbe.Domain.CRM,1L,
                EmployeeResponsibilityProbe.Domain.TASKS,1L,EmployeeResponsibilityProbe.Domain.QR,1L));
        UUID rehireKey=UUID.randomUUID();
        assertRehireBlocked(a,staffId,leftVersion,rehireKey);
        assertThatThrownBy(()->interactions.complete(staff,a.tenant(),interaction.id(),interaction.rowVersion()))
            .isInstanceOf(SecurityException.class);
        assertThat(interactions.get(a.owner(),a.tenant(),interaction.id())).isEqualTo(interaction);
        assertThatThrownBy(()->picking.startPreparing(staff,a.tenant(),pending,a.warehouse(),picker.rowVersion(),key("denied-pick")))
            .isInstanceOf(SecurityException.class);
        assertThat(snapshot(a,pending)).isEqualTo(pendingBefore);
        // A rolled-back CRM reassignment cannot clear an obligation or admit rehire.
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status->{
            interactions.assignResponsible(a.owner(),a.tenant(),interaction.id(),replacementId,interaction.rowVersion());
            status.setRollbackOnly();
        });
        assertThat(interactions.get(a.owner(),a.tenant(),interaction.id())).isEqualTo(interaction);
        assertThat(recovery.review(a.owner(),a.tenant(),staffId).pending()).containsExactlyInAnyOrderEntriesOf(
            java.util.Map.of(EmployeeResponsibilityProbe.Domain.CRM,1L,
                EmployeeResponsibilityProbe.Domain.TASKS,1L,EmployeeResponsibilityProbe.Domain.QR,1L));
        assertRehireBlocked(a,staffId,leftVersion,rehireKey);
        picking.assignPicker(a.owner(),a.tenant(),pending,a.warehouse(),replacementId,picker.rowVersion(),key("picker-recovery"));
        assertThat(picking.getPickingWork(replacement,a.tenant(),pending,a.warehouse()).assignee()).isEqualTo(replacementId);
        assertThat(recovery.review(a.owner(),a.tenant(),staffId).pending()).containsExactlyInAnyOrderEntriesOf(
            java.util.Map.of(EmployeeResponsibilityProbe.Domain.CRM,1L,
                EmployeeResponsibilityProbe.Domain.TASKS,1L,EmployeeResponsibilityProbe.Domain.QR,0L));
        assertRehireBlocked(a,staffId,leftVersion,rehireKey);
        var reassignedInteraction=interactions.assignResponsible(a.owner(),a.tenant(),interaction.id(),replacementId,interaction.rowVersion());
        assertThat(reassignedInteraction.responsibleUserId()).isEqualTo(replacementId);
        assertThat(recovery.review(a.owner(),a.tenant(),staffId).pending()).containsExactlyInAnyOrderEntriesOf(
            java.util.Map.of(EmployeeResponsibilityProbe.Domain.CRM,0L,
                EmployeeResponsibilityProbe.Domain.TASKS,1L,EmployeeResponsibilityProbe.Domain.QR,0L));
        assertRehireBlocked(a,staffId,leftVersion,rehireKey);

        // Explicit task recovery, queue, reassignment and completion.
        var blocked=tasks.stopUnavailableAssigneeWork(a.owner(),a.tenant(),task.id(),started.version(),key("stop"));
        assertThat(blocked.state().name()).isEqualTo("BLOCKED");
        assertRehireBlocked(a,staffId,leftVersion,rehireKey);
        String queueKey=key("queue");
        tx.executeWithoutResult(status->{
            tasks.ownerRequeueForRecovery(a.owner(),a.tenant(),task.id(),blocked.version(),queueKey);
            status.setRollbackOnly();
        });
        assertThat(recovery.review(a.owner(),a.tenant(),staffId).pending()).containsExactlyInAnyOrderEntriesOf(
            java.util.Map.of(EmployeeResponsibilityProbe.Domain.CRM,0L,
                EmployeeResponsibilityProbe.Domain.TASKS,1L,EmployeeResponsibilityProbe.Domain.QR,0L));
        assertRehireBlocked(a,staffId,leftVersion,rehireKey);
        var queued=tasks.ownerRequeueForRecovery(a.owner(),a.tenant(),task.id(),blocked.version(),queueKey);
        assertThat(queued.state().name()).isEqualTo("QUEUED");
        assertThat(queued.assigneeUserId()).isNull();
        var assigned=tasks.ownerAssignForRecovery(a.owner(),a.tenant(),task.id(),replacementId,queued.version(),key("assign"));
        assertThat(assigned.state().name()).isEqualTo("OPEN");
        assertThat(assigned.assigneeUserId()).isEqualTo(replacementId);
        var running=tasks.start(replacement,a.tenant(),task.id(),assigned.version());
        var done=tasks.complete(replacement,a.tenant(),task.id(),running.version());
        assertThat(done.state().name()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?",
                Long.class,a.tenant(),task.id())).isEqualTo(6L);
        assertThat(jdbc.queryForList("""
                SELECT action_code FROM crm.task_event WHERE tenant_id=? AND task_id=? ORDER BY new_version
                """,String.class,a.tenant(),task.id())).containsExactly("CREATED","STARTED","BLOCKED","REQUEUED","ASSIGNED","STARTED","COMPLETED");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=? AND reason_code='ASSIGNEE_UNAVAILABLE'
                """,Long.class,a.tenant(),task.id())).isEqualTo(1L);
        assertThat(tasks.managerUnavailableAssigneeTasks(a.owner(),a.tenant(),20,null).items()).isEmpty();
        assertThat(recovery.review(a.owner(),a.tenant(),staffId).clear()).isTrue();
        var invitation=enrollment.rehire(a.owner(),a.tenant(),staffId,leftVersion,rehireKey);
        assertThat(invitation.generation()).isGreaterThan(1);
        assertThat(enrollment.rehire(a.owner(),a.tenant(),staffId,leftVersion,rehireKey)).isEqualTo(invitation);
        assertThat(enrollment.acceptVersioned(staff,a.tenant(),invitation.invitationId(),invitation.generation(),invitation.rowVersion()).status())
            .isEqualTo("ACTIVE");
        assertThat(myAccess.myEffectiveAccess(staff,a.tenant()).permissions()).isEmpty();
        assertThatThrownBy(()->crmReads.getCustomer(staff,a.tenant(),personA.id())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->crmReads.getContact(staff,a.tenant(),contactA.id())).isInstanceOf(SecurityException.class);
        assertThat(crmReads.getCustomer(replacement,a.tenant(),personA.id()).name()).isEqualTo("VE private person A");
        assertThat(crmReads.getContact(replacement,a.tenant(),contactA.id())).isEqualTo(contactBefore);
        assertThat(crmReads.getCustomer(staff,b.tenant(),personB.id()).name()).isEqualTo("VE private person B");
        assertKeyUnchanged(a.tenant(),keysA);
        assertKeyUnchanged(b.tenant(),keysB);
        assertThat(personEnvelope(a.tenant(),personA.id())).containsExactly(cipherA);
        assertThat(personEnvelope(b.tenant(),personB.id())).containsExactly(cipherB);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_effective_reporting_line WHERE tenant_id=? AND employee_id=?",
            Integer.class,a.tenant(),staffId)).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM public.iam_warehouse_staff_scope
            WHERE tenant_id=? AND actor_user_id=? AND state='ACTIVE'
            """,Integer.class,a.tenant(),staffId)).isZero();
        assertThatThrownBy(()->tasks.create(a.owner(),a.tenant(),"Review order",staffId,Instant.now().plusSeconds(3600),key("rehire-denied")))
            .isInstanceOf(SecurityException.class);
        assertThat(member(b,staffId)).isEqualTo("MEMBER:ACTIVE");
        assertThat(myAccess.myEffectiveAccess(staff,b.tenant()).permissions()).contains(DomainPermission.TASK_EXECUTE);
        fulfill(a,replacement,pending);
        order(a,pending,"COMPLETED",3); balance(a,5,0);

        // B07: revoke a functional grant on a placed order, prove a rejected
        // command has no writes, then explicitly regrant and continue.
        UUID next=place(a,1);
        roles.revoke(a.owner(),a.tenant(),a.role(),DomainPermission.SALES_ORDER_CONFIRM);
        var revoked=snapshot(a,next);
        assertThatThrownBy(()->sales.confirm(replacement,a.tenant(),next,a.warehouse())).isInstanceOf(SecurityException.class);
        assertThat(snapshot(a,next)).isEqualTo(revoked);
        roles.grant(a.owner(),a.tenant(),a.role(),DomainPermission.SALES_ORDER_CONFIRM);
        confirm(a,replacement,next);
        balance(a,5,1);

        // B08: transfer while a confirmed order is live. Owner change does
        // not rewrite history or stock; former owner loses administration.
        var transferBefore=snapshot(a,next);
        var taskDone=taskSnapshot(a,task.id());
        var request=transfers.requestTransfer(a.owner(),a.tenant(),replacementId);
        assertThat(request.state()).isEqualTo("PENDING");
        assertThatThrownBy(()->transfers.acceptTransfer(staff,a.tenant(),request.id())).isInstanceOf(SecurityException.class);
        assertThat(transfers.acceptTransfer(replacement,a.tenant(),request.id()).state()).isEqualTo("ACCEPTED");
        assertThat(transfers.acceptTransfer(replacement,a.tenant(),request.id()).state()).isEqualTo("ACCEPTED");
        assertThat(member(a,a.ownerId())).isEqualTo("MEMBER:ACTIVE");
        assertThat(member(a,replacementId)).isEqualTo("OWNER:ACTIVE");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_org_membership WHERE organization_id=? AND role='OWNER' AND status='ACTIVE'
                """,Long.class,a.organization())).isEqualTo(1L);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event WHERE tenant_id=? AND action_code='OWNER_TRANSFER_ACCEPTED'
                """,Long.class,a.tenant())).isEqualTo(1L);
        assertThatThrownBy(()->roles.revoke(a.owner(),a.tenant(),a.role(),DomainPermission.SALES_ORDER_CONFIRM))
                .isInstanceOf(SecurityException.class);
        assertThat(snapshot(a,next)).isEqualTo(transferBefore);
        assertThat(taskSnapshot(a,task.id())).isEqualTo(taskDone);
        fulfill(a,replacement,next);
        order(a,next,"COMPLETED",1); balance(a,4,0);
        order(a,first,"COMPLETED",2); order(a,pending,"COMPLETED",3);
        assertThat(jdbc.queryForList("""
                SELECT id,event_type,occurred_at FROM crm.sales_order_status_event
                WHERE tenant_id=? AND order_id=? ORDER BY id
                """,a.tenant(),first)).isEqualTo(firstHistory);
        assertThat(JourneySqlEvidence.invoices(jdbc,a.tenant())).isEmpty();
        assertThat(JourneySqlEvidence.invoices(jdbc,b.tenant())).isEmpty();
        assertThat(member(b,staffId)).isEqualTo("MEMBER:ACTIVE");
        balance(b,9,0);
    }

    @Test
    void virtualMonthRoleRevocationIsTenantLocalAndPreservesPendingBusiness() {
        Business a=openBusiness("Month A"), b=openBusiness("Month B");
        UUID staffId=account("ve-month-staff"), successorId=account("ve-month-successor");
        VerifiedActor staff=actor(staffId), successor=actor(successorId);
        enroll(a,staffId,staff); enroll(b,staffId,staff); enroll(a,successorId,successor);
        var limited=roles.createRole(a.owner(),a.tenant(),"VE_TASK_WORKER","Independent task worker");
        roles.grant(a.owner(),a.tenant(),limited.id(),DomainPermission.TASK_EXECUTE);
        roles.grant(a.owner(),a.tenant(),limited.id(),DomainPermission.TASK_READ);
        roles.assign(a.owner(),a.tenant(),staffId,limited.id());
        delegate(b,staffId); delegate(a,successorId);
        var start=Instant.parse("2026-01-01T00:00:00Z");
        var sim=new kz.rm.simulation.engine.SimulationEngine(start,java.time.ZoneOffset.UTC,20261129);
        var ta=tasks.create(a.owner(),a.tenant(),"Review order",staffId,Instant.now().plusSeconds(3600),key("task-a"));
        var tb=tasks.create(b.owner(),b.tenant(),"Review document",staffId,Instant.now().plusSeconds(3600),key("task-b"));
        var runningA=tasks.start(staff,a.tenant(),ta.id(),ta.version());
        var runningB=tasks.start(staff,b.tenant(),tb.id(),tb.version());
        UUID oa=place(a,3), ob=place(b,2);
        confirm(a,a.owner(),oa); confirm(b,staff,ob);
        var taskBefore=taskSnapshot(a,ta.id());
        var orderBefore=snapshot(a,oa);
        sim.schedule(start.plusSeconds(86400),"revoke-A",()->{
            roles.revoke(a.owner(),a.tenant(),limited.id(),DomainPermission.TASK_EXECUTE);
            assertThatThrownBy(()->tasks.complete(actor(staffId),a.tenant(),ta.id(),runningA.version()))
                    .isInstanceOf(SecurityException.class);
            assertThat(member(a,staffId)).isEqualTo("MEMBER:ACTIVE");
            assertThat(taskSnapshot(a,ta.id())).isEqualTo(taskBefore);
            assertThat(snapshot(a,oa)).isEqualTo(orderBefore);
        });
        sim.schedule(start.plusSeconds(7*86400L),"continue-B",()->{
            assertThat(tasks.complete(actor(staffId),b.tenant(),tb.id(),runningB.version()).state().name())
                    .isEqualTo("COMPLETED");
            fulfill(b,actor(staffId),ob);
            order(b,ob,"COMPLETED",2); balance(b,8,0);
            assertThat(taskSnapshot(a,ta.id())).isEqualTo(taskBefore);
            assertThat(snapshot(a,oa)).isEqualTo(orderBefore);
        });
        sim.schedule(start.plusSeconds(15*86400L),"role-only-handoff-A",()->{
            assertThat(member(a,staffId)).isEqualTo("MEMBER:ACTIVE");
            assertThat(tasks.managerUnavailableAssigneeTasks(actor(a.ownerId()),a.tenant(),20,null).items())
                    .containsExactly(runningA);
            assertThat(tasks.managerUnavailableAssigneeTasks(actor(b.ownerId()),b.tenant(),20,null).items()).isEmpty();
            var blocked=tasks.stopUnavailableAssigneeWork(actor(a.ownerId()),a.tenant(),ta.id(),runningA.version(),key("stop"));
            var assigned=tasks.ownerAssignForRecovery(actor(a.ownerId()),a.tenant(),ta.id(),successorId,blocked.version(),key("assign"));
            var resumed=tasks.resume(actor(successorId),a.tenant(),ta.id(),assigned.version());
            assertThat(tasks.complete(actor(successorId),a.tenant(),ta.id(),resumed.version()).state().name())
                    .isEqualTo("COMPLETED");
            fulfill(a,actor(successorId),oa);
            order(a,oa,"COMPLETED",3); balance(a,7,0);
        });
        sim.schedule(start.plusSeconds(30*86400L),"reconcile",()->{
            roles.grant(actor(a.ownerId()),a.tenant(),limited.id(),DomainPermission.TASK_EXECUTE);
            assertThat(member(a,staffId)).isEqualTo("MEMBER:ACTIVE");
            assertThat(member(b,staffId)).isEqualTo("MEMBER:ACTIVE");
            assertThatThrownBy(()->tasks.getMine(actor(staffId),a.tenant(),ta.id()))
                    .isInstanceOf(SecurityException.class);
            assertThat(tasks.managerUnavailableAssigneeTasks(actor(a.ownerId()),a.tenant(),20,null).items()).isEmpty();
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND target_user_id=? AND action_code='MEMBER_SUSPENDED'
                """,Long.class,a.tenant(),staffId)).isZero();
            balance(a,7,0); balance(b,8,0);
            assertThat(JourneySqlEvidence.invoices(jdbc,a.tenant())).isEmpty();
            assertThat(JourneySqlEvidence.invoices(jdbc,b.tenant())).isEmpty();
            assertThat(jdbc.queryForList("""
                SELECT action_code FROM crm.task_event WHERE tenant_id=? AND task_id=? ORDER BY new_version
                """,String.class,a.tenant(),ta.id()))
                .containsExactly("CREATED","STARTED","BLOCKED","ASSIGNED","RESUMED","COMPLETED");
        });
        sim.runUntil(start.plusSeconds(30*86400L),4);
        assertThat(sim.trace()).hasSize(4);
    }

    @Test
    void ownerWorkingRoleWithdrawalDoesNotCancelConfirmedOrderOrTransferOwnership() {
        Business a=openBusiness("Owner withdrawal");
        UUID staffId=account("ve-owner-successor");
        VerifiedActor staff=actor(staffId);
        enroll(a,staffId,staff); delegate(a,staffId);
        UUID id=place(a,4);
        confirm(a,a.owner(),id);
        var before=snapshot(a,id);
        roles.unassignOwnWorkingRole(a.owner(),a.tenant(),a.role());
        roles.unassignOwnWorkingRole(a.owner(),a.tenant(),a.role());
        assertThat(member(a,a.ownerId())).isEqualTo("OWNER:ACTIVE");
        assertThatThrownBy(()->sales.fulfill(a.owner(),a.tenant(),id)).isInstanceOf(SecurityException.class);
        assertThat(snapshot(a,id)).isEqualTo(before);
        balance(a,10,4);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM public.iam_tenant_rbac_event
            WHERE tenant_id=? AND action_code='ROLE_UNASSIGNED' AND actor_user_id=? AND target_user_id=?
            """,Long.class,a.tenant(),a.ownerId(),a.ownerId())).isEqualTo(1L);
        fulfill(a,staff,id);
        order(a,id,"COMPLETED",4); balance(a,6,0);
        roles.assignOwnWorkingRole(a.owner(),a.tenant(),a.role());
        UUID next=place(a,1);
        confirm(a,a.owner(),next); fulfill(a,a.owner(),next);
        order(a,next,"COMPLETED",1); balance(a,5,0);
        order(a,id,"COMPLETED",4);
        assertThat(JourneySqlEvidence.invoices(jdbc,a.tenant())).isEmpty();
    }
}
