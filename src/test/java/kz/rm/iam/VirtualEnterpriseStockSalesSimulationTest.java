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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/**
 * RM-VE-R1.0A: bounded sequential business simulation, supporting CORE-XD-01/03.
 * Randomness controls quantities/outcomes only; mandatory shortage, retry and
 * tenant-denial steps run every round. No direct business-state SQL writes.
 * Not a replacement for PostgreSQL concurrency, migration or admission gates.
 */
@SpringBootTest(properties={
    "rm.mvp.service-mode.enabled=true",
    "rm.currency.commerce-admission.enabled=true",
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
class VirtualEnterpriseStockSalesSimulationTest {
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
    @Autowired JdbcTemplate jdbc;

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


    private static final long SEED = 20261129L;
    private static final int ROUNDS = 6;
    private static final BigDecimal PRICE = new BigDecimal("75.0000");

    private enum State { PLACED, CONFIRMED, CANCELLED, COMPLETED }

    private static final class Order {
        final UUID id;
        final int quantity;
        State state = State.PLACED;
        Order(UUID id, int quantity) { this.id=id; this.quantity=quantity; }
    }

    // Input-side ledger: no production calculation or SQL result feeds expectations.
    private static final class Enterprise {
        final UUID tenant, warehouse, item, offer;
        final VerifiedActor staff;
        final String slug;
        final List<Order> orders = new ArrayList<>();
        int received, receipts;
        Enterprise(UUID tenant, UUID warehouse, UUID item, UUID offer,
                   VerifiedActor staff, String slug) {
            this.tenant=tenant; this.warehouse=warehouse; this.item=item;
            this.offer=offer; this.staff=staff; this.slug=slug;
        }
        int units(State state) {
            return orders.stream().filter(o->o.state==state).mapToInt(o->o.quantity).sum();
        }
        int onHand() { return received-units(State.COMPLETED); }
        int reserved() { return units(State.CONFIRMED); }
        int available() { return onHand()-reserved(); }
    }

    private Enterprise enterprise(String name) {
        UUID ownerId=account("ve-owner"), staffId=account("ve-staff");
        proveInitialOwnerEmail(ownerId);
        VerifiedActor owner=actor(ownerId), staff=actor(staffId);
        UUID tenant=UUID.randomUUID();
        assertThat(onboarding.createFirstTenant(owner,tenant,
                "VE "+name+" LLP","VE "+name,"KZ").tenantId()).isEqualTo(tenant);
        assertThat(onboarding.selectTenant(owner,tenant).tenantId()).isEqualTo(tenant);
        assertThat(enrollment.invite(owner,tenant,staffId).status()).isEqualTo("INVITED");
        assertThat(enrollment.accept(staff,tenant).status()).isEqualTo("ACTIVE");
        var role=roles.createRole(owner,tenant,"VE_SELLER","VE seller warehouse");
        for(var permission:List.of(
                DomainPermission.ORGANIZATION_LOCATION_WRITE,
                DomainPermission.CATALOG_WRITE,DomainPermission.CATALOG_PRICE_MANAGE,
                DomainPermission.CATALOG_PUBLISH,
                DomainPermission.STOREFRONT_OFFER_MANAGE,DomainPermission.STOREFRONT_OFFER_PUBLISH,
                DomainPermission.INVENTORY_RECEIVE,DomainPermission.INVENTORY_STOCK_READ,
                DomainPermission.SALES_ORDER_CONFIRM,DomainPermission.INVENTORY_RESERVE,
                DomainPermission.SALES_ORDER_FULFILL,DomainPermission.INVENTORY_FULFILL,
                DomainPermission.SALES_ORDER_READ,DomainPermission.SALES_ORDER_CANCEL,
                DomainPermission.INVENTORY_RELEASE))
            roles.grant(owner,tenant,role.id(),permission);
        roles.assign(owner,tenant,staffId,role.id());
        roles.enable(owner,tenant);
        currencies.initialize(owner,tenant);
        tenantKeys.provision(tenant);
        String kato=jdbc.queryForObject("""
                SELECT code FROM public.ref_kato_territory
                WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
                """,String.class);
        var warehouse=locations.create(staff,tenant,OrganizationLocationEntity.Type.WAREHOUSE,
                "VE warehouse",kato,"VE warehouse address");
        warehouseScope.assign(owner,tenant,warehouse.id(),staffId);
        var draft=catalog.createDraft(staff,tenant,"VE-"+UUID.randomUUID(),
                CatalogItem.Kind.PRODUCT,"ru","VE product",null);
        var priced=catalog.addPriceRevision(staff,tenant,draft.id(),
                new BigDecimal("50.0000"),"KZT",Instant.now().minusSeconds(100),draft.rowVersion());
        var item=catalog.publish(staff,tenant,priced.id(),priced.rowVersion());
        var storeDraft=stores.createDraft(staff,tenant,"ve-"+UUID.randomUUID());
        var store=stores.publish(staff,tenant,storeDraft.id(),storeDraft.rowVersion());
        var offerDraft=offers.createDraft(staff,tenant,item.id(),"VE product",PRICE,"KZT");
        var offer=offers.publish(staff,tenant,offerDraft.id(),offerDraft.rowVersion());
        return new Enterprise(tenant,warehouse.id(),item.id(),offer.id(),staff,store.slug());
    }

    @Test
    void seededTwoEnterpriseStockSalesAndShortageSimulation() {
        Random random=new Random(SEED);
        Enterprise a=enterprise("A"), b=enterprise("B");
        receive(a,5); receive(b,5);
        for(int round=0;round<ROUNDS;round++) {
            try {
                runRound(a,b,random,round);
                runRound(b,a,random,round);
            } catch(AssertionError | RuntimeException ex) {
                throw new AssertionError("VE seed="+SEED+" round="+round,ex);
            }
        }
        for(Enterprise e:List.of(a,b)) {
            assertLedger(e);
            assertThat(e.orders).hasSize(2*ROUNDS);
            assertThat(e.reserved()).isZero();
            assertThat(e.units(State.CANCELLED)).isPositive();
            assertThat(e.units(State.COMPLETED)).isPositive();
            assertThat(JourneySqlEvidence.invoices(jdbc,e.tenant)).isEmpty();
        }
    }

    private void runRound(Enterprise e, Enterprise other, Random random,int round) {
        if(e.onHand()<5) receive(e,5-e.onHand());
        int firstQty=2+random.nextInt(2);
        Order first=place(e,firstQty);
        Order second=place(e,e.available()-firstQty+1);
        confirm(e,first);

        // Two valid placed orders compete for the same finite stock.
        var before=snapshot(e,second);
        assertThatThrownBy(()->sales.confirm(e.staff,e.tenant,second.id,e.warehouse))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Insufficient available inventory");
        assertThat(snapshot(e,second)).isEqualTo(before);
        assertLedger(e);

        // Cross-tenant denial must be side-effect free for both enterprises.
        var firstBefore=snapshot(e,first);
        var foreignBefore=snapshot(other,second);
        assertThatThrownBy(()->sales.confirm(other.staff,e.tenant,second.id,e.warehouse))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->sales.confirm(other.staff,other.tenant,second.id,other.warehouse))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Order not found in tenant");
        assertThat(snapshot(e,first)).isEqualTo(firstBefore);
        assertThat(snapshot(e,second)).isEqualTo(before);
        assertThat(snapshot(other,second)).isEqualTo(foreignBefore);
        assertLedger(other);

        // Alternate first-order terminal outcome to guarantee both branches.
        finish(e,first,round%2==0);
        if(e.available()<second.quantity) receive(e,second.quantity-e.available());
        confirm(e,second);
        finish(e,second,random.nextBoolean());
        assertLedger(other);
    }

    private List<Object> snapshot(Enterprise e, Order o) {
        return JourneySqlEvidence.orderAndStock(jdbc,e.tenant,o.id,e.warehouse,e.item);
    }

    private void receive(Enterprise e,int quantity) {
        assertThat(quantity).isPositive();
        stock.receive(e.staff,e.tenant,e.warehouse,e.item,"ve-receive-"+UUID.randomUUID(),
                BigDecimal.valueOf(quantity));
        e.received+=quantity; e.receipts++;
        assertLedger(e);
    }

    private Order place(Enterprise e,int quantity) {
        String email="ve-buyer-"+UUID.randomUUID()+"@example.kz", key="ve-order-"+UUID.randomUUID();
        var lines=List.of(new AutoOrderService.Line(e.offer,quantity));
        UUID id=checkout.checkout(e.slug,email,key,lines).order().orderId();
        Order order=new Order(id,quantity);
        e.orders.add(order);
        UUID fact=CheckoutCanonicalEvidence.assertPlaced(jdbc,e.tenant,id);
        assertLedger(e);
        var before=snapshot(e,order);
        assertThat(checkout.checkout(e.slug,email,key,lines).order().orderId()).isEqualTo(id);
        assertThat(CheckoutCanonicalEvidence.assertPlaced(jdbc,e.tenant,id)).isEqualTo(fact);
        assertThat(snapshot(e,order)).isEqualTo(before);
        return order;
    }

    private void confirm(Enterprise e,Order order) {
        assertThat(e.available()).isGreaterThanOrEqualTo(order.quantity);
        assertThat(sales.confirm(e.staff,e.tenant,order.id,e.warehouse).status()).isEqualTo("CONFIRMED");
        order.state=State.CONFIRMED;
        UUID fact=CheckoutCanonicalEvidence.assertStatus(jdbc,e.tenant,order.id,"CONFIRMED");
        assertLedger(e);
        var before=snapshot(e,order);
        assertThat(sales.confirm(e.staff,e.tenant,order.id,e.warehouse).affectedLines()).isZero();
        assertThat(CheckoutCanonicalEvidence.assertStatus(jdbc,e.tenant,order.id,"CONFIRMED")).isEqualTo(fact);
        assertThat(snapshot(e,order)).isEqualTo(before);
    }

    private void finish(Enterprise e,Order order,boolean complete) {
        State state=complete?State.COMPLETED:State.CANCELLED;
        var result=complete?sales.fulfill(e.staff,e.tenant,order.id):sales.cancel(e.staff,e.tenant,order.id);
        assertThat(result.status()).isEqualTo(state.name());
        order.state=state;
        UUID fact=CheckoutCanonicalEvidence.assertStatus(jdbc,e.tenant,order.id,state.name());
        CheckoutCanonicalEvidence.assertAbsent(jdbc,e.tenant,order.id,
                complete?"CANCELLED":"COMPLETED");
        assertLedger(e);
        var before=snapshot(e,order);
        var retry=complete?sales.fulfill(e.staff,e.tenant,order.id):sales.cancel(e.staff,e.tenant,order.id);
        assertThat(retry.affectedLines()).isZero();
        assertThat(CheckoutCanonicalEvidence.assertStatus(jdbc,e.tenant,order.id,state.name())).isEqualTo(fact);
        assertThat(snapshot(e,order)).isEqualTo(before);
    }

    private void assertLedger(Enterprise e) {
        assertThat(e.available()).isNotNegative();
        assertThat(jdbc.queryForObject("""
                SELECT on_hand FROM crm.inv_stock_balance
                WHERE tenant_id=? AND location_id=? AND item_id=?
                """,BigDecimal.class,e.tenant,e.warehouse,e.item))
                .isEqualByComparingTo(BigDecimal.valueOf(e.onHand()));
        assertThat(jdbc.queryForObject("""
                SELECT reserved FROM crm.inv_stock_balance
                WHERE tenant_id=? AND location_id=? AND item_id=?
                """,BigDecimal.class,e.tenant,e.warehouse,e.item))
                .isEqualByComparingTo(BigDecimal.valueOf(e.reserved()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_order WHERE tenant_id=?",
                Long.class,e.tenant)).isEqualTo((long)e.orders.size());
        long completed=e.orders.stream().filter(o->o.state==State.COMPLETED).count();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND item_id=?
                """,Long.class,e.tenant,e.item)).isEqualTo(e.receipts+completed);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id=? AND item_id=? AND state='ACTIVE'
                """,Long.class,e.tenant,e.item)).isEqualTo(e.orders.stream()
                .filter(o->o.state==State.CONFIRMED).count());
        for(Order order:e.orders) {
            assertThat(jdbc.queryForObject("SELECT status FROM crm.sales_order WHERE tenant_id=? AND id=?",
                    String.class,e.tenant,order.id)).isEqualTo(order.state.name());
            assertThat(jdbc.queryForObject("SELECT total_amount FROM crm.sales_order WHERE tenant_id=? AND id=?",
                    BigDecimal.class,e.tenant,order.id))
                    .isEqualByComparingTo(PRICE.multiply(BigDecimal.valueOf(order.quantity)));
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.inv_stock_movement
                    WHERE tenant_id=? AND item_id=? AND movement_kind='FULFILLMENT'
                      AND source_type='SALES_ORDER' AND source_id=?
                    """,Long.class,e.tenant,e.item,order.id))
                    .isEqualTo(order.state==State.COMPLETED?1L:0L);
        }
    }
}
