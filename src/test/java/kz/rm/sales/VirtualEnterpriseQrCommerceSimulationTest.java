package kz.rm.sales;

import kz.rm.autoorder.AutoOrderService;
import kz.rm.autoorder.PublishedQrCheckoutService;
import kz.rm.catalog.CatalogItem;
import kz.rm.catalog.CatalogItemService;
import kz.rm.fx.FxRateProvider;
import kz.rm.fx.NbrkRateRevisionWriter;
import kz.rm.fx.SkuFxSellerApprovalService;
import kz.rm.iam.*;
import kz.rm.intelligence.CalendarPolicyService;
import kz.rm.intelligence.CanonicalFactDeliveryService;
import kz.rm.intelligence.L1ProjectionService;
import kz.rm.intelligence.MetricRegistry;
import kz.rm.intelligence.MetricQuery;
import kz.rm.intelligence.MetricQueryService;
import kz.rm.intelligence.MetricSelection;
import kz.rm.intelligence.DataQuality;
import kz.rm.inventory.AuthenticatedInventoryCommands;
import kz.rm.organization.AuthenticatedOrganizationLocations;
import kz.rm.organization.OrganizationLocationEntity;
import kz.rm.organization.TenantCurrencyPolicyService;
import kz.rm.simulation.engine.SimulationEngine;
import kz.rm.simulation.enterprise.VirtualEnterpriseOrderPlan;
import kz.rm.storefront.PublishedOfferCardQuery;
import kz.rm.storefront.PublishedOfferQrService;
import kz.rm.storefront.StorefrontManagementService;
import kz.rm.storefront.StorefrontOfferService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/**
 * RM-VE-R1.0C: interleaved QR business lifecycle across two tenants and one
 * verified buyer. The expected stock ledger is derived only from input
 * quantities and selected dispositions. SQL is read-only; only synthetic
 * account fixtures bypass registration of the external identity.
 * No live email delivery, payment, concurrency or multi-JVM claims.
 */
@SpringBootTest(properties={
    "rm.mvp.service-mode.enabled=true",
    "rm.currency.commerce-admission.enabled=true",
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
class VirtualEnterpriseQrCommerceSimulationTest {
    @Autowired SelfServiceTenantOnboardingService onboarding;
    @Autowired TenantMemberEnrollmentService enrollment;
    @Autowired EmailIdentityService emails;
    @Autowired AuthenticatedOrganizationLocations locations;
    @Autowired UserAccountRepository users;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired WarehouseStaffScopeService scopes;
    @Autowired TenantCurrencyPolicyService currencies;
    @Autowired EmailIdentityCrypto crypto;
    @Autowired CatalogItemService catalog;
    @Autowired StorefrontManagementService stores;
    @Autowired StorefrontOfferService offers;
    @Autowired PublishedOfferQrService qr;
    @Autowired PublishedOfferCardQuery publicCards;
    @Autowired PublishedQrCheckoutService listCheckout;
    @Autowired SalesPriceProposalService proposals;
    @Autowired AutoOrderService quoteCheckout;
    @Autowired AuthenticatedInventoryCommands inventory;
    @Autowired NbrkRateRevisionWriter rates;
    @Autowired SkuFxSellerApprovalService fx;
    @Autowired AuthenticatedSalesCommands sales;
    @Autowired SalesOrderPreparationService prep;
    @Autowired SalesPickupHandoverService pickup;
    @Autowired SalesReturnRequestService returns;
    @Autowired SalesReturnReviewService review;
    @Autowired SalesReturnReceptionProofService receptionProof;
    @Autowired SalesReturnPhysicalService physical;
    @Autowired JdbcTemplate jdbc;
    @Autowired CalendarPolicyService calendar;
    @Autowired L1ProjectionService l1;
    @Autowired CanonicalFactDeliveryService delivery;
    @Autowired MetricQueryService metrics;
    @Autowired kz.rm.security.kms.TenantKeyService tenantKeys;

    private record Scenario(UUID tenant,UUID warehouse,UUID sku,UUID offer,
                            String publicQr,long offerVersion,
                            VerifiedActor owner,VerifiedActor staff,VerifiedActor buyer) {}
    private static final BigDecimal LIST_PRICE=new BigDecimal("100.0000");
    private static final BigDecimal QUOTE_PRICE=new BigDecimal("80.0000");

    private static String key(){return "QR_MVP_"+UUID.randomUUID().toString().replace("-","");}

    private static JourneySignedActorFixture signedActors;
    @org.junit.jupiter.api.BeforeAll static void startIssuer() throws Exception { signedActors=new JourneySignedActorFixture(); }
    @org.junit.jupiter.api.AfterAll static void stopIssuer(){ if(signedActors!=null)signedActors.close(); }
    private VerifiedActor actor(UUID user){ return signedActors.resolve(jdbc,users,user); }


    private VerifiedActor newVerifiedAccount(String name){
        UUID id=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                name+"-"+UUID.randomUUID(),name)).getId();
        VerifiedActor a=actor(id);
        VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,a,key()+"@example.kz");
        return a;
    }

    private Scenario setup(String name,VerifiedActor buyer){
        VerifiedActor owner=newVerifiedAccount("VE-QR-owner");
        UUID tenant=UUID.randomUUID();
        onboarding.createFirstTenant(owner,tenant,"VE QR "+name+" LLP","VE QR "+name,"KZ");
        UUID staffId=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "ve-qr-staff-"+UUID.randomUUID(),"VE staff")).getId();
        VerifiedActor staff=actor(staffId);
        assertThat(enrollment.invite(owner,tenant,staffId).status()).isEqualTo("INVITED");
        assertThat(enrollment.accept(staff,tenant).status()).isEqualTo("ACTIVE");
        var role=roles.createRole(owner,tenant,"VE_QR","VE QR operator");
        for(var permission:List.of(
                DomainPermission.ORGANIZATION_LOCATION_WRITE, DomainPermission.ORGANIZATION_LOCATION_READ,
                DomainPermission.CATALOG_WRITE,DomainPermission.CATALOG_PRICE_MANAGE,
                DomainPermission.CATALOG_PUBLISH,DomainPermission.STOREFRONT_OFFER_MANAGE,
                DomainPermission.STOREFRONT_OFFER_PUBLISH,DomainPermission.SALES_PROPOSAL_RESPOND,
                DomainPermission.INVENTORY_RECEIVE,DomainPermission.INVENTORY_STOCK_READ,
                DomainPermission.SALES_ORDER_CONFIRM,DomainPermission.INVENTORY_RESERVE,
                DomainPermission.SALES_ORDER_READ,DomainPermission.SALES_ORDER_FULFILL,
                DomainPermission.INVENTORY_FULFILL,DomainPermission.SALES_ORDER_CANCEL,
                DomainPermission.INVENTORY_RELEASE,DomainPermission.SALES_RETURN_REVIEW,
                DomainPermission.SALES_RETURN_RECEIVE,DomainPermission.SALES_RETURN_INSPECT,
                DomainPermission.SALES_RETURN_POST,DomainPermission.INVENTORY_ADJUST,
                DomainPermission.CRM_WRITE,DomainPermission.CRM_READ))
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
                "VE QR warehouse",kato,"VE warehouse address");
        scopes.assign(owner,tenant,warehouse.id(),staffId);
        var draft=catalog.createDraft(staff,tenant,"VEQR-"+UUID.randomUUID(),
                CatalogItem.Kind.PRODUCT,"ru","VE QR product",null);
        var priced=catalog.addPriceRevision(staff,tenant,draft.id(),LIST_PRICE,"KZT",
                Instant.now().minusSeconds(100),draft.rowVersion());
        var product=catalog.publish(staff,tenant,priced.id(),priced.rowVersion());
        var sfDraft=stores.createDraft(staff,tenant,"ve-qr-"+UUID.randomUUID());
        stores.publish(staff,tenant,sfDraft.id(),sfDraft.rowVersion());
        var draftOffer=offers.createDraft(staff,tenant,product.id(),"VE QR item",LIST_PRICE,"KZT");
        var published=offers.publish(staff,tenant,draftOffer.id(),draftOffer.rowVersion());
        inventory.receive(staff,tenant,warehouse.id(),product.id(),key(),BigDecimal.TEN);
        var reference=qr.issueOrGet(staff,tenant,published.id(),published.rowVersion(),key());
        assertThat(publicCards.findPublished(reference.publicRef(),"ru").currency()).isEqualTo("KZT");
        return new Scenario(tenant,warehouse.id(),product.id(),published.id(),
                reference.publicRef(),published.rowVersion(),owner,staff,buyer);
    }

    private long orderVersion(Scenario s,UUID orderId) {
        return jdbc.queryForObject("""
                SELECT row_version FROM crm.sales_order WHERE tenant_id=? AND id=?
                """,Long.class,s.tenant(),orderId);
    }

    private BigDecimal sellable(Scenario s) {
        return jdbc.queryForObject("""
                SELECT on_hand FROM crm.inv_stock_balance
                WHERE tenant_id=? AND location_id=? AND item_id=?
                """,BigDecimal.class,s.tenant(),s.warehouse(),s.sku());
    }

    private String orderRef(Scenario s,UUID orderId) {
        return jdbc.queryForObject("""
                SELECT public_ref FROM crm.sales_order_qr_reference
                WHERE tenant_id=? AND order_id=? AND state='ACTIVE'
                """,String.class,s.tenant(),orderId);
    }


    private void ledger(Scenario s,int onHand,int reserved,int quarantine){
        assertThat(sellable(s)).isEqualByComparingTo(BigDecimal.valueOf(onHand));
        assertThat(jdbc.queryForObject("""
                SELECT reserved FROM crm.inv_stock_balance
                WHERE tenant_id=? AND location_id=? AND item_id=?
                """,BigDecimal.class,s.tenant(),s.warehouse(),s.sku()))
                .isEqualByComparingTo(BigDecimal.valueOf(reserved));
        assertThat(jdbc.queryForObject("""
                SELECT coalesce(sum(quantity),0) FROM crm.inv_return_quarantine_balance
                WHERE tenant_id=? AND warehouse_id=? AND item_id=?
                """,BigDecimal.class,s.tenant(),s.warehouse(),s.sku()))
                .isEqualByComparingTo(BigDecimal.valueOf(quarantine));
    }

    private UUID listOrder(Scenario s,int quantity){
        return listOrder(s, quantity, s.offerVersion(), LIST_PRICE);
    }

    private UUID listOrder(Scenario s, int quantity, long offerVersion, BigDecimal price) {
        String request=key();
        UUID id=listCheckout.checkoutVerified(s.buyer(),s.publicQr(),quantity,offerVersion,
                price,"KZT",request).order().orderId();
        UUID fact=CheckoutCanonicalEvidence.assertPlaced(jdbc,s.tenant(),id);
        assertThat(listCheckout.checkoutVerified(s.buyer(),s.publicQr(),quantity,offerVersion,
                price,"KZT",request).order().orderId()).isEqualTo(id);
        assertThat(CheckoutCanonicalEvidence.assertPlaced(jdbc,s.tenant(),id)).isEqualTo(fact);
        order(s,id,"PLACED",quantity,price);
        return id;
    }

    private UUID quoteOrder(Scenario s,int quantity){
        var proposed=proposals.submit(s.buyer(),s.publicQr(),quantity,QUOTE_PRICE,"KZT",key());
        var accepted=proposals.sellerRespond(s.staff(),s.tenant(),proposed.proposalId(),
                proposed.revision(),SalesPriceProposalService.Action.ACCEPT,null,key());
        var ack=new AutoOrderService.AcceptedQuoteAck(proposed.revision(),quantity,QUOTE_PRICE,"KZT");
        String request=key();
        UUID id=quoteCheckout.checkoutAcceptedQuote(s.buyer(),s.tenant(),accepted.quoteId(),ack,request).order().orderId();
        UUID fact=CheckoutCanonicalEvidence.assertPlaced(jdbc,s.tenant(),id);
        assertThat(quoteCheckout.checkoutAcceptedQuote(s.buyer(),s.tenant(),accepted.quoteId(),ack,request)
                .order().orderId()).isEqualTo(id);
        assertThat(CheckoutCanonicalEvidence.assertPlaced(jdbc,s.tenant(),id)).isEqualTo(fact);
        order(s,id,"PLACED",quantity,QUOTE_PRICE);
        return id;
    }

    private void order(Scenario s,UUID id,String status,int qty,BigDecimal price){
        assertThat(jdbc.queryForObject("SELECT status FROM crm.sales_order WHERE tenant_id=? AND id=?",
                String.class,s.tenant(),id)).isEqualTo(status);
        assertThat(jdbc.queryForObject("SELECT total_amount FROM crm.sales_order WHERE tenant_id=? AND id=?",
                BigDecimal.class,s.tenant(),id)).isEqualByComparingTo(price.multiply(BigDecimal.valueOf(qty)));
        assertThat(jdbc.queryForObject("SELECT buyer_user_id FROM crm.sales_order WHERE tenant_id=? AND id=?",
                UUID.class,s.tenant(),id)).isEqualTo(s.buyer().userId());
        assertThat(jdbc.queryForObject("SELECT fulfillment_mode FROM crm.sales_order WHERE tenant_id=? AND id=?",
                String.class,s.tenant(),id)).isEqualTo("PICKUP_PROOF_REQUIRED");
        assertThat(jdbc.queryForObject("SELECT unit_price_snapshot FROM crm.sales_order_line WHERE tenant_id=? AND order_id=?",
                BigDecimal.class,s.tenant(),id)).isEqualByComparingTo(price);
    }

    private UUID prepare(Scenario s,UUID order,int qty){
        assertThat(sales.confirm(s.staff(),s.tenant(),order,s.warehouse()).status()).isEqualTo("CONFIRMED");
        prep.startPreparing(s.staff(),s.tenant(),order,s.warehouse(),orderVersion(s,order),key());
        UUID line=jdbc.queryForObject("SELECT id FROM crm.sales_order_line WHERE tenant_id=? AND order_id=?",
                UUID.class,s.tenant(),order);
        prep.confirmPicked(s.staff(),s.tenant(),order,s.warehouse(),line,qty,orderVersion(s,order),key());
        assertThat(prep.markReadyForPickup(s.staff(),s.tenant(),order,s.warehouse(),orderVersion(s,order),key()).status())
                .isEqualTo("READY_FOR_PICKUP");
        return line;
    }

    private void handover(Scenario s,Scenario foreign,UUID id){
        var proof=pickup.issue(s.buyer(),orderRef(s,id),key());
        var before=JourneySqlEvidence.orderAndStock(jdbc,s.tenant(),id,s.warehouse(),s.sku());
        assertThatThrownBy(()->pickup.preview(foreign.staff(),foreign.tenant(),foreign.warehouse(),proof.rawProof()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->sales.fulfill(s.staff(),s.tenant(),id))
                .isInstanceOf(IllegalStateException.class).hasMessage("ORDER_FULFILL_REQUIRES_PICKUP_PROOF");
        assertThat(JourneySqlEvidence.orderAndStock(jdbc,s.tenant(),id,s.warehouse(),s.sku())).isEqualTo(before);
        assertThat(pickup.preview(s.staff(),s.tenant(),s.warehouse(),proof.rawProof()).status()).isEqualTo("READY_FOR_PICKUP");
        long v=orderVersion(s,id);
        String request=key();
        var completed=pickup.complete(s.staff(),s.tenant(),s.warehouse(),proof.rawProof(),true,v,request);
        assertThat(completed.status()).isEqualTo("COMPLETED");
        var after=JourneySqlEvidence.orderAndStock(jdbc,s.tenant(),id,s.warehouse(),s.sku());
        assertThat(pickup.complete(s.staff(),s.tenant(),s.warehouse(),proof.rawProof(),true,v,request).handoverId())
                .isEqualTo(completed.handoverId());
        assertThat(JourneySqlEvidence.orderAndStock(jdbc,s.tenant(),id,s.warehouse(),s.sku())).isEqualTo(after);
        CanonicalProducerEvidence.assertHandover(jdbc,s.tenant(),id,1);
    }

    private void returned(Scenario s,UUID order,UUID line,int qty,SalesReturnPhysicalService.Disposition disposition){
        String request=key();
        var claim=returns.request(s.buyer(),orderRef(s,order),line,qty,"DAMAGED","UAT_1",request);
        assertThat(returns.request(s.buyer(),orderRef(s,order),line,qty,"DAMAGED","UAT_1",request).requestId())
                .isEqualTo(claim.requestId());
        review.startReview(s.staff(),s.tenant(),claim.requestId(),0,"UAT_1",key());
        review.approve(s.staff(),s.tenant(),claim.requestId(),1,"UAT_1",key());
        var proof=receptionProof.issue(s.buyer(),s.tenant(),claim.requestId(),key());
        physical.receive(s.staff(),s.tenant(),s.warehouse(),claim.requestId(),2,proof.rawProof(),key());
        physical.inspect(s.staff(),s.tenant(),s.warehouse(),claim.requestId(),4,disposition,"INSPECT_MVP",key());
        String postingKey=key();
        var posted=physical.post(s.staff(),s.tenant(),s.warehouse(),claim.requestId(),5,postingKey);
        assertThat(physical.post(s.staff(),s.tenant(),s.warehouse(),claim.requestId(),5,postingKey).evidenceId())
                .isEqualTo(posted.evidenceId());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_return_posting
                WHERE tenant_id=? AND return_id=? AND disposition=?
                """,Long.class,s.tenant(),claim.requestId(),disposition.name())).isEqualTo(1L);
    }

    private void repackAndNoShow(Scenario s,UUID order,UUID line,int qty){
        var obsolete=pickup.issue(s.buyer(),orderRef(s,order),key());
        prep.reportException(s.staff(),s.tenant(),order,s.warehouse(),
                SalesOrderPreparationService.ExceptionReason.INTERRUPTED,null,orderVersion(s,order),key());
        var incident=prep.getOpenException(s.staff(),s.tenant(),order,s.warehouse());
        assertThatThrownBy(()->prep.restartInterruptedPreparation(s.staff(),s.tenant(),order,s.warehouse(),
                incident.id(),orderVersion(s,order),key())).hasMessage("REPACK_RETURN_INCOMPLETE");
        prep.confirmRepackReturn(s.staff(),s.tenant(),order,s.warehouse(),incident.id(),line,s.sku(),qty,
                orderVersion(s,order),key());
        long v=orderVersion(s,order);String request=key();
        var restarted=prep.restartInterruptedPreparation(s.staff(),s.tenant(),order,s.warehouse(),incident.id(),v,request);
        assertThat(restarted.status()).isEqualTo("PREPARING");
        assertThat(prep.restartInterruptedPreparation(s.staff(),s.tenant(),order,s.warehouse(),incident.id(),v,request))
                .isEqualTo(restarted);
        assertThat(prep.getPickingWork(s.staff(),s.tenant(),order,s.warehouse()).generation()).isEqualTo(2);
        assertThatThrownBy(()->prep.markReadyForPickup(s.staff(),s.tenant(),order,s.warehouse(),orderVersion(s,order),key()))
                .hasMessage("PICKING_INCOMPLETE");
        prep.confirmPicked(s.staff(),s.tenant(),order,s.warehouse(),line,qty,orderVersion(s,order),key());
        prep.markReadyForPickup(s.staff(),s.tenant(),order,s.warehouse(),orderVersion(s,order),key());
        assertThatThrownBy(()->pickup.preview(s.staff(),s.tenant(),s.warehouse(),obsolete.rawProof()))
                .isInstanceOf(SecurityException.class);
        pickup.startPickupNoShowRecovery(s.staff(),s.tenant(),order,s.warehouse(),orderVersion(s,order),key());
        assertThatThrownBy(()->pickup.completePickupNoShowRecovery(s.staff(),s.tenant(),order,s.warehouse(),
                orderVersion(s,order),key())).hasMessage("REVERSE_PICK_INCOMPLETE");
        pickup.confirmReversePickLine(s.staff(),s.tenant(),order,s.warehouse(),line,s.sku(),qty,orderVersion(s,order),key());
        assertThat(pickup.completePickupNoShowRecovery(s.staff(),s.tenant(),order,s.warehouse(),
                orderVersion(s,order),key()).status()).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForList("""
                SELECT picking_generation FROM crm.sales_order_pick_confirmation
                WHERE tenant_id=? AND order_id=? ORDER BY picking_generation
                """,Integer.class,s.tenant(),order)).containsExactly(1,2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_pickup_handover WHERE tenant_id=? AND order_id=?
                """,Long.class,s.tenant(),order)).isZero();
    }

    @Test
    void twoEnterprisesQrSalesRepackingNoShowAndPhysicalReturns(){
        runCommerce();
    }

    @Test
    void scheduledVerticalsReconcileFxQrPickingAndReturns() {
        VerifiedActor buyer = newVerifiedAccount("VE-FINAL-buyer");
        Scenario electronics = setup("VE-02", buyer);
        Scenario ecommerce = setup("VE-08", buyer);
        Scenario appliances = setup("VE-12", buyer);

        ZoneId zone = ZoneId.of("Asia/Almaty");
        var plan = new VirtualEnterpriseOrderPlan(VirtualEnterpriseOrderPlan.Mode.SMOKE,
                LocalDate.of(2025, 1, 1), VirtualEnterpriseOrderPlan.DEFAULT_SEED);
        var engine = new SimulationEngine(plan.start().atStartOfDay(zone).toInstant(), zone, plan.seed());
        Map<String, Runnable> journeys = Map.of(
                "VE-02", () -> fxRepricingPreservesOrderSnapshots(electronics, ecommerce),
                "VE-08", () -> {
                    UUID order = quoteOrder(ecommerce, 2);
                    prepare(ecommerce, order, 2);
                    handover(ecommerce, electronics, order);
                    order(ecommerce, order, "COMPLETED", 2, QUOTE_PRICE);
                    ledger(ecommerce, 8, 0, 0);
                },
                "VE-12", () -> recoverPickingAndPostReturns(appliances, ecommerce));
        var schedule = plan.orders();
        for (String profile : journeys.keySet().stream().sorted().toList()) {
            var slot = schedule.stream().filter(order -> order.enterpriseId().equals(profile))
                    .findFirst().orElseThrow();
            engine.schedule(slot.date().atStartOfDay(zone).toInstant(), profile, journeys.get(profile));
        }
        engine.runUntil(plan.start().plusDays(plan.mode().days()).atStartOfDay(zone).toInstant(),
                journeys.size());
        assertThat(engine.trace()).extracting(SimulationEngine.Trace::id)
                .containsExactlyInAnyOrderElementsOf(journeys.keySet());
        for (Scenario tenant : List.of(electronics, ecommerce, appliances)) {
            CanonicalProducerEvidence.assertSales(jdbc, tenant.tenant());
            CanonicalProducerEvidence.assertInventory(jdbc, tenant.tenant());
            assertThat(activeReservations(tenant)).isZero();
        }
    }

    private void fxRepricingPreservesOrderSnapshots(Scenario s, Scenario foreign) {
        UUID oldOrder = listOrder(s, 1);
        var currencyPolicy = currencies.get(s.owner(), s.tenant());
        var enabled = currencies.setCurrencyEnabled(s.owner(), s.tenant(), "USD", "SALES_INTERNAL", true,
                currencyPolicy.rowVersion());
        var initialPolicy = pricingPolicy(s, "USD", "0.20", 0);
        guardrails(s, "5", 0);
        LocalDate validDate = LocalDate.now(ZoneId.of("Asia/Almaty")).minusDays(1);

        UUID firstRate = rateRevision(validDate, "USD", 510);
        var smallIncrease = calculate(s, initialPolicy, firstRate, "102");
        assertPublicPrice(s, "100");
        UUID correctedRate = rateRevision(validDate, "USD", 550);
        assertThat(correctedRate).isNotEqualTo(firstRate);
        rejectApproval(s, smallIncrease, "CUR_R2A_RATE_SUPERSEDED", "100");
        approve(s, calculate(s, initialPolicy, correctedRate, "110"), "110"); // exactly +10%

        UUID spikeRate = rateRevision(validDate, "USD", 610);
        var spike = calculate(s, initialPolicy, spikeRate, "122");
        rejectApproval(s, spike, "CUR_R2B_PRICE_DELTA_EXCEEDED", "110");

        var updatedPolicy = pricingPolicy(s, "USD", "0.19", initialPolicy.revision());
        rejectApproval(s, spike, "CUR_R2A_POLICY_STALE", "110");
        var disabled = currencies.setCurrencyEnabled(s.owner(), s.tenant(), "USD", "SALES_INTERNAL", false,
                enabled.rowVersion());
        assertThatThrownBy(() -> fx.calculate(s.staff(), s.tenant(), updatedPolicy.id(), spikeRate))
                .hasMessage("TENANT_CURRENCY_PURPOSE_NOT_ALLOWED");
        assertThatThrownBy(() -> currencies.setCurrencyEnabled(s.owner(), s.tenant(),
                "USD", "SALES_INTERNAL", true, enabled.rowVersion()))
                .hasMessage("TENANT_CURRENCY_STALE_VERSION");
        currencies.setCurrencyEnabled(s.owner(), s.tenant(), "USD", "SALES_INTERNAL", true, disabled.rowVersion());
        assertPublicPrice(s, "110");

        UUID lowerRate = rateRevision(validDate, "USD", 550);
        approve(s, calculate(s, updatedPolicy, lowerRate, "104.50"), "104.50"); // exactly -5%
        UUID dropRate = rateRevision(validDate, "USD", 520);
        var drop = calculate(s, updatedPolicy, dropRate, "98.80");
        rejectApproval(s, drop, "CUR_R2B_PRICE_DELTA_EXCEEDED", "104.50");
        guardrails(s, "6", 1);
        rejectApproval(s, drop, "CUR_R2B_GUARDRAIL_STALE", "104.50");
        approve(s, calculate(s, updatedPolicy, dropRate, "98.80"), "98.80");

        long latestCurrencyVersion = currencies.get(s.owner(), s.tenant()).rowVersion();
        currencies.setCurrencyEnabled(s.owner(), s.tenant(), "EUR", "SALES_INTERNAL", true, latestCurrencyVersion);
        var euroPolicy = pricingPolicy(s, "EUR", "0.17", updatedPolicy.revision());
        assertThatThrownBy(() -> fx.calculate(s.staff(), s.tenant(), euroPolicy.id(), dropRate))
                .hasMessage("CUR_R2A_TRUSTED_RATE_REQUIRED");
        UUID euroRate = rateRevision(validDate, "EUR", 600);
        approve(s, calculate(s, euroPolicy, euroRate, "102"), "102");
        var updated = publicCards.findPublished(s.publicQr(), "ru");
        BigDecimal newPrice = new BigDecimal("102");
        assertThat(updated.offerRowVersion()).isEqualTo(s.offerVersion() + 4);
        assertThatThrownBy(() -> listCheckout.checkoutVerified(s.buyer(), s.publicQr(), 1,
                s.offerVersion(), LIST_PRICE, "KZT", key()))
                .hasMessage("PRICE_RECONFIRM_REQUIRED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_order WHERE tenant_id = ?",
                Integer.class, s.tenant())).isEqualTo(1);
        ledger(s, 10, 0, 0);
        UUID newOrder = listOrder(s, 2, updated.offerRowVersion(), newPrice);
        prepare(s, oldOrder, 1);
        prepare(s, newOrder, 2);
        handover(s, foreign, oldOrder);
        handover(s, foreign, newOrder);
        order(s, oldOrder, "COMPLETED", 1, LIST_PRICE);
        order(s, newOrder, "COMPLETED", 2, newPrice);
        ledger(s, 7, 0, 0);
    }

    private UUID rateRevision(LocalDate validDate, String currency, int value) {
        // A synthetic correction of the same official date, imported through the rate writer.
        rates.persist(validDate, List.of(new FxRateProvider.Rate(currency, "KZT",
                BigDecimal.valueOf(value), BigDecimal.ONE, validDate, "NBRK")), "%064x".formatted(value));
        return jdbc.queryForObject("""
                SELECT id FROM crm.fx_official_rate_snapshot
                WHERE provider_code = 'NBRK' AND base_currency = ? AND valid_date = ?
                ORDER BY source_revision DESC LIMIT 1
                """, UUID.class, currency, validDate);
    }

    private SkuFxSellerApprovalService.Policy pricingPolicy(Scenario s, String currency, String anchor, long version) {
        return fx.configure(s.staff(), s.tenant(), s.offer(), currency, new BigDecimal(anchor),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("0.01"), version);
    }

    private void guardrails(Scenario s, String maxDecrease, long version) {
        fx.configureGuardrails(s.staff(), s.tenant(), s.offer(), BigDecimal.TEN, new BigDecimal(maxDecrease),
                BigDecimal.ONE, new BigDecimal("1000"), 7, 3600, version);
    }

    private SkuFxSellerApprovalService.Calculation calculate(Scenario s, SkuFxSellerApprovalService.Policy policy,
                                                            UUID snapshot, String expected) {
        var calculation = fx.calculate(s.staff(), s.tenant(), policy.id(), snapshot);
        assertThat(calculation.suggestedKzt()).isEqualByComparingTo(expected);
        return calculation;
    }

    private void approve(Scenario s, SkuFxSellerApprovalService.Calculation calculation, String expected) {
        String request = key();
        var approved = fx.decide(s.staff(), s.tenant(), calculation.id(), true, request);
        assertThat(approved.priceRevisionId()).isNotNull();
        assertThat(fx.decide(s.staff(), s.tenant(), calculation.id(), true, request)).isEqualTo(approved);
        assertPublicPrice(s, expected);
    }

    private void rejectApproval(Scenario s, SkuFxSellerApprovalService.Calculation calculation,
                                String reason, String expectedPrice) {
        var before = publicCards.findPublished(s.publicQr(), "ru");
        assertThatThrownBy(() -> fx.decide(s.staff(), s.tenant(), calculation.id(), true, key()))
                .hasMessage(reason);
        assertPublicPrice(s, expectedPrice);
        assertThat(publicCards.findPublished(s.publicQr(), "ru").offerRowVersion())
                .isEqualTo(before.offerRowVersion());
    }

    private void assertPublicPrice(Scenario s, String expected) {
        var card = publicCards.findPublished(s.publicQr(), "ru");
        assertThat(card.unitPrice()).isEqualByComparingTo(expected);
        assertThat(card.currency()).isEqualTo("KZT");
    }

    private void recoverPickingAndPostReturns(Scenario s, Scenario foreign) {
        UUID completed = listOrder(s, 3);
        UUID line = prepare(s, completed, 3);
        var exception = prep.reportException(s.staff(), s.tenant(), completed, s.warehouse(),
                SalesOrderPreparationService.ExceptionReason.DAMAGED_ITEM, line,
                orderVersion(s, completed), key());
        assertThatThrownBy(() -> pickup.issue(s.buyer(), orderRef(s, completed), key()))
                .hasMessage("PREPARATION_EXCEPTION_OPEN");
        var incident = prep.getOpenException(s.staff(), s.tenant(), completed, s.warehouse());
        assertThatThrownBy(() -> prep.resolvePhysicalException(s.staff(), s.tenant(), completed, s.warehouse(),
                incident.id(), 2, exception.rowVersion(), key())).hasMessage("PHYSICAL_RECHECK_QUANTITY_MISMATCH");
        ledger(s, 10, 3, 0);
        prep.resolvePhysicalException(s.staff(), s.tenant(), completed, s.warehouse(), incident.id(),
                3, exception.rowVersion(), key());
        handover(s, foreign, completed);
        ledger(s, 7, 0, 0);

        UUID interrupted = listOrder(s, 2);
        repackAndNoShow(s, interrupted, prepare(s, interrupted, 2), 2);
        ledger(s, 7, 0, 0);

        returned(s, completed, line, 1, SalesReturnPhysicalService.Disposition.RESTOCK);
        ledger(s, 8, 0, 0);
        returned(s, completed, line, 1, SalesReturnPhysicalService.Disposition.QUARANTINE);
        ledger(s, 8, 0, 1);
        returned(s, completed, line, 1, SalesReturnPhysicalService.Disposition.WRITE_OFF);
        ledger(s, 8, 0, 1);
        assertThatThrownBy(() -> returns.request(s.buyer(), orderRef(s, completed), line, 1,
                "DAMAGED", "UAT_1", key())).hasMessage("RETURN_QUANTITY_EXCEEDS_FULFILLED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_return_posting WHERE tenant_id = ?",
                Integer.class, s.tenant())).isEqualTo(3);
        reconcileWarehouseMovements(s);
    }

    private record Movement(String reason, int delta, int before, int after) {}

    private List<Movement> stockMovements(Scenario s, UUID warehouse) {
        return jdbc.query("""
                SELECT reason_code, delta_quantity, balance_before, balance_after
                FROM crm.inv_stock_movement
                WHERE tenant_id = ? AND location_id = ? AND item_id = ?
                ORDER BY posting_version
                """, (rs, row) -> new Movement(rs.getString(1), rs.getBigDecimal(2).intValueExact(),
                rs.getBigDecimal(3).intValueExact(), rs.getBigDecimal(4).intValueExact()),
                s.tenant(), warehouse, s.sku());
    }

    private void reconcileWarehouseMovements(Scenario s) {
        // Only sellable stock movements appear here. A cancelled pick and a write-off from a return have no sellable leg.
        assertThat(stockMovements(s, s.warehouse())).containsExactly(
                new Movement("RECEIPT", 10, 0, 10),
                new Movement("ORDER_FULFILLMENT", -3, 10, 7),
                new Movement("RECEIPT", 1, 7, 8));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM crm.sales_return_posting p
                JOIN crm.inv_stock_movement m ON m.tenant_id = p.tenant_id AND m.id = p.movement_id
                  AND m.location_id = p.warehouse_id AND m.item_id = p.item_id
                WHERE p.tenant_id = ? AND p.disposition = 'RESTOCK'
                  AND p.quarantine_movement_id IS NULL AND m.reason_code = 'RECEIPT'
                  AND m.delta_quantity = 1 AND m.balance_before = 7 AND m.balance_after = 8
                """, Integer.class, s.tenant())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM crm.sales_return_posting p
                JOIN crm.inv_return_quarantine_movement m
                  ON m.tenant_id = p.tenant_id AND m.id = p.quarantine_movement_id
                  AND m.return_id = p.return_id AND m.warehouse_id = p.warehouse_id AND m.item_id = p.item_id
                WHERE p.tenant_id = ? AND p.disposition = 'QUARANTINE'
                  AND p.movement_id IS NULL AND m.delta_quantity = 1
                  AND m.before_quantity = 0 AND m.after_quantity = 1
                """, Integer.class, s.tenant())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM crm.sales_return_posting
                WHERE tenant_id = ? AND disposition = 'WRITE_OFF'
                  AND quantity = 1 AND movement_id IS NULL AND quarantine_movement_id IS NULL
                """, Integer.class, s.tenant())).isEqualTo(1);

        var source = locations.get(s.staff(), s.tenant(), s.warehouse());
        UUID reserve = locations.create(s.staff(), s.tenant(), OrganizationLocationEntity.Type.WAREHOUSE,
                "VE reserve warehouse", source.katoCode(), null).id();
        scopes.assign(s.owner(), s.tenant(), reserve, s.staff().userId());
        String request = key();
        var transfer = inventory.transfer(s.staff(), s.tenant(), s.warehouse(), reserve,
                s.sku(), BigDecimal.valueOf(2), request);
        var replay = inventory.transfer(s.staff(), s.tenant(), s.warehouse(), reserve,
                s.sku(), BigDecimal.valueOf(2), request);
        assertThat(replay.id()).isEqualTo(transfer.id());
        assertThat(replay.quantity()).isEqualByComparingTo(transfer.quantity());
        assertThat(stockMovements(s, s.warehouse())).endsWith(new Movement("TRANSFER_OUT", -2, 8, 6));
        assertThat(stockMovements(s, reserve)).containsExactly(new Movement("TRANSFER_IN", 2, 0, 2));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM crm.inv_stock_movement
                WHERE tenant_id = ? AND source_type = 'TRANSFER' AND source_id = ?
                """, Integer.class, s.tenant(), transfer.id())).isEqualTo(2);
        ledger(s, 6, 0, 1);
    }

    private long activeReservations(Scenario scenario) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id = ? AND state = 'ACTIVE'
                """, Long.class, scenario.tenant());
    }

    private record EnterprisePair(Scenario a,Scenario b) {}

    private EnterprisePair runCommerce(){
        VerifiedActor buyer=newVerifiedAccount("VE-QR-buyer");
        Scenario a=setup("A",buyer), b=setup("B",buyer);
        ledger(a,10,0,0);ledger(b,10,0,0);
        UUID aSale=listOrder(a,3), bSale=quoteOrder(b,2), noShow=listOrder(a,2);
        UUID aLine=prepare(a,aSale,3), bLine=prepare(b,bSale,2);
        UUID noShowLine=prepare(a,noShow,2);
        ledger(a,10,5,0);ledger(b,10,2,0);
        handover(a,b,aSale);
        ledger(a,7,2,0);ledger(b,10,2,0);
        handover(b,a,bSale);
        ledger(a,7,2,0);ledger(b,8,0,0);
        repackAndNoShow(a,noShow,noShowLine,2);
        ledger(a,7,0,0);ledger(b,8,0,0);
        returned(a,aSale,aLine,2,SalesReturnPhysicalService.Disposition.RESTOCK);
        ledger(a,9,0,0);ledger(b,8,0,0);
        returned(b,bSale,bLine,1,SalesReturnPhysicalService.Disposition.QUARANTINE);
        ledger(a,9,0,0);ledger(b,8,0,1);
        returned(a,aSale,aLine,1,SalesReturnPhysicalService.Disposition.WRITE_OFF);
        ledger(a,9,0,0);ledger(b,8,0,1);
        long countBefore=jdbc.queryForObject("SELECT count(*) FROM crm.sales_return_request WHERE tenant_id=?",Long.class,a.tenant());
        assertThatThrownBy(()->returns.request(a.buyer(),orderRef(a,aSale),aLine,1,"DAMAGED","UAT_1",key()))
                .isInstanceOf(IllegalStateException.class).hasMessage("RETURN_QUANTITY_EXCEEDS_FULFILLED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_return_request WHERE tenant_id=?",Long.class,a.tenant()))
                .isEqualTo(countBefore);
        ledger(a,9,0,0);ledger(b,8,0,1);
        // Released stock is reusable for a fresh QR sale.
        UUID next=listOrder(a,1);
        prepare(a,next,1);ledger(a,9,1,0);
        handover(a,b,next);ledger(a,8,0,0);ledger(b,8,0,1);
        order(a,aSale,"COMPLETED",3,LIST_PRICE);
        order(a,noShow,"CANCELLED",2,LIST_PRICE);
        order(a,next,"COMPLETED",1,LIST_PRICE);
        order(b,bSale,"COMPLETED",2,QUOTE_PRICE);
        for(Scenario s:List.of(a,b)){
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id=? AND state='ACTIVE'
                    """,Long.class,s.tenant())).isZero();
            assertThat(JourneySqlEvidence.invoices(jdbc,s.tenant())).isEmpty();
            CanonicalProducerEvidence.assertSales(jdbc,s.tenant());
            CanonicalProducerEvidence.assertInventory(jdbc,s.tenant());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_pickup_handover WHERE tenant_id=?",
                Long.class,a.tenant())).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_pickup_handover WHERE tenant_id=?",
                Long.class,b.tenant())).isEqualTo(1L);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND movement_kind='FULFILLMENT'
                """,Long.class,a.tenant())).isEqualTo(2L);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND movement_kind='FULFILLMENT'
                """,Long.class,b.tenant())).isEqualTo(1L);
        // The source oracle uses business inputs, not projection output.
        assertSource(a,EXPECTED_A);
        assertSource(b,EXPECTED_B);
        return new EnterprisePair(a,b);
    }

    // D.1: exact business input model. Booked includes cancelled orders;
    // completed amount is not cash received. Quarantine is outside main stock.
    private record Expected(int placed,int confirmed,int fulfilled,int cancelled,
                            BigDecimal booked,BigDecimal completed,
                            int received,int restocked,int issued,int fulfilMovements,
                            int quarantine,int writtenOff) {
        int stockIn(){return received+restocked;}
        int available(){return stockIn()-issued;}
        int inboundMovements(){return 1+(restocked>0?1:0);}
        int canonicalFacts(){return placed+confirmed+fulfilled+cancelled+inboundMovements()+fulfilMovements;}
    }
    private static final Expected EXPECTED_A=new Expected(3,3,2,1,
        LIST_PRICE.multiply(BigDecimal.valueOf(3+2+1)),LIST_PRICE.multiply(BigDecimal.valueOf(3+1)),
        10,2,4,2,0,1);
    private static final Expected EXPECTED_B=new Expected(1,1,1,0,
        QUOTE_PRICE.multiply(BigDecimal.valueOf(2)),QUOTE_PRICE.multiply(BigDecimal.valueOf(2)),
        10,0,2,1,1,0);

    private void assertSource(Scenario s,Expected e){
        IntelligenceSourceOracle.assertTenantFacts(jdbc,s.tenant(),s.warehouse(),s.sku(),
            e.placed(),e.booked().toPlainString(),e.confirmed(),e.fulfilled(),e.cancelled(),
            Integer.toString(e.stockIn()),Integer.toString(e.issued()),Integer.toString(e.available()));
        assertThat(jdbc.queryForObject("""
                SELECT coalesce(sum(total_amount),0) FROM crm.sales_order WHERE tenant_id=? AND status='COMPLETED'
                """,BigDecimal.class,s.tenant())).isEqualByComparingTo(e.completed());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_canonical_fact WHERE tenant_id=?
                """,Long.class,s.tenant())).isEqualTo((long)e.canonicalFacts());
        ledger(s,e.available(),0,e.quarantine());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_return_posting
                WHERE tenant_id=? AND disposition='WRITE_OFF'
                """,Long.class,s.tenant())).isEqualTo(e.writtenOff()>0?1L:0L);
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="RM_TEST_DB_URL",matches="jdbc:postgresql:.*")
    void canonicalBusinessFactsFeedIndependentL1OracleAndRebuildPg(){
        // Capture the actual time window rather than presuming CI cannot
        // cross UTC midnight. This is a bounded live fixture, not historical coverage.
        LocalDate from=Instant.now().atZone(ZoneOffset.UTC).toLocalDate().minusDays(1);
        var pair=runCommerce();
        LocalDate until=Instant.now().atZone(ZoneOffset.UTC).toLocalDate().plusDays(2);
        qualifyL1(pair.a(),pair.b(),EXPECTED_A,from,until);
        qualifyL1(pair.b(),pair.a(),EXPECTED_B,from,until);
    }

    private record Aggregate(BigDecimal amount,long observations) {
        Aggregate plus(L1ProjectionService.Bucket b){
            return new Aggregate(amount.add(b.amount()),Math.addExact(observations,b.observations()));
        }
    }
    private static Aggregate aggregate(long amount,long observations){
        return new Aggregate(BigDecimal.valueOf(amount),observations);
    }

    private void qualifyL1(Scenario s,Scenario foreign,Expected e,LocalDate from,LocalDate until){
        long version=calendar.append(s.owner(),s.tenant(),"Etc/UTC",0).version();
        UUID generation=UUID.randomUUID(),rebuilt=UUID.randomUUID();
        var g=l1.open(s.tenant(),generation,version,from,until);
        assertThat(l1.open(s.tenant(),generation,version,from,until)).isEqualTo(g);
        assertThatThrownBy(()->l1.buckets(foreign.tenant(),generation,from))
            .hasMessage("L1_GENERATION_NOT_FOUND");
        var empty=l1.prove(s.tenant(),generation);
        assertThat(empty.parity()).isFalse();
        assertThat(empty.pendingFacts()).isEqualTo((long)e.canonicalFacts());
        assertThat(l1.fenceStatus(s.tenant(),generation,empty.id()))
            .isEqualTo(L1ProjectionService.FenceStatus.INCOMPLETE);
        consume(s,generation,e,2);
        var proof=l1.prove(s.tenant(),generation);
        assertThat(proof.parity()).isTrue();
        assertThat(l1.fenceStatus(s.tenant(),generation,proof.id()))
            .isEqualTo(L1ProjectionService.FenceStatus.CURRENT);
        assertThat(l1.lifecycle(s.tenant(),generation).state()).isEqualTo("BUILDING");
        var expected=new EnumMap<MetricRegistry.Code,Aggregate>(MetricRegistry.Code.class);
        expected.put(MetricRegistry.Code.PLACED_ORDERS,aggregate(e.placed(),e.placed()));
        expected.put(MetricRegistry.Code.BOOKED_ORDER_AMOUNT,new Aggregate(e.booked(),e.placed()));
        expected.put(MetricRegistry.Code.CONFIRMED_ORDERS,aggregate(e.confirmed(),e.confirmed()));
        expected.put(MetricRegistry.Code.FULFILLED_ORDERS,aggregate(e.fulfilled(),e.fulfilled()));
        expected.put(MetricRegistry.Code.CANCELLED_ORDERS,aggregate(e.cancelled(),e.cancelled()));
        expected.put(MetricRegistry.Code.STOCK_IN_QTY,aggregate(e.stockIn(),e.inboundMovements()));
        expected.put(MetricRegistry.Code.STOCK_OUT_QTY,aggregate(e.issued(),e.fulfilMovements()));
        var first=assertBuckets(s,generation,from,until,expected);
        // Rebuild with a different batch size, same immutable fact history.
        l1.open(s.tenant(),rebuilt,version,from,until);
        consume(s,rebuilt,e,500);
        assertThat(l1.prove(s.tenant(),rebuilt).parity()).isTrue();
        assertThat(assertBuckets(s,rebuilt,from,until,expected)).isEqualTo(first);
        assertThat(l1.advance(s.tenant(),generation,500)).isEmpty();
        assertThat(assertBuckets(s,generation,from,until,expected)).isEqualTo(first);
        assertThat(l1.route(s.tenant(),version,1,from,until).materialized()).isFalse();
        // CURRENT_AVAILABLE is a live position, never a summed L1 bucket.
        var liveQuery=new MetricQuery(MetricRegistry.Code.CURRENT_AVAILABLE,1,
            new MetricSelection.LivePosition(s.warehouse(),s.sku()));
        var live=metrics.calculate(s.staff(),s.tenant(),liveQuery);
        assertThat(live.quality()).isEqualTo(DataQuality.READY);
        assertThat(live.cells()).hasSize(1);
        assertThat(live.cells().getFirst().value()).isEqualByComparingTo(BigDecimal.valueOf(e.available()));
        assertThatThrownBy(()->metrics.calculate(foreign.staff(),s.tenant(),liveQuery))
            .isInstanceOf(SecurityException.class);
        assertSource(s,e);
    }

    private void consume(Scenario s,UUID generation,Expected e,int batch){
        var keys=new java.util.HashSet<kz.rm.intelligence.CanonicalFactKey>();
        // Every nonempty call must consume distinct facts; one final empty
        // call terminates the bounded loop even if the implementation regresses.
        for(int i=0;i<=e.canonicalFacts();i++){
            var steps=l1.advance(s.tenant(),generation,batch);
            if(steps.isEmpty())break;
            for(var step:steps){
                assertThat(step.disposition()).isEqualTo(CanonicalFactDeliveryService.Disposition.APPLIED);
                assertThat(step.key().tenantId()).isEqualTo(s.tenant());
                assertThat(keys.add(step.key())).isTrue();
            }
        }
        assertThat(keys).hasSize(e.canonicalFacts());
        var coverage=delivery.consumerCoverage(s.tenant(),"l1:"+generation);
        assertThat(coverage.facts()).isEqualTo((long)e.canonicalFacts());
        assertThat(coverage.caughtUp()).isTrue();
        assertThat(l1.advance(s.tenant(),generation,500)).isEmpty();
    }

    private List<L1ProjectionService.Bucket> assertBuckets(Scenario s,UUID generation,LocalDate from,
            LocalDate until,Map<MetricRegistry.Code,Aggregate> expected){
        var buckets=new ArrayList<L1ProjectionService.Bucket>();
        var totals=new EnumMap<MetricRegistry.Code,Aggregate>(MetricRegistry.Code.class);
        UUID none=new UUID(0,0);
        for(LocalDate day=from;day.isBefore(until);day=day.plusDays(1)){
            for(var b:l1.buckets(s.tenant(),generation,day)){
                assertThat(b.day()).isEqualTo(day);
                assertThat(expected).containsKey(b.metric());
                assertThat(b.observations()).isPositive();
                assertThat(b.currency()).isEqualTo(b.metric()==MetricRegistry.Code.BOOKED_ORDER_AMOUNT?"KZT":"~");
                boolean stock=b.metric()==MetricRegistry.Code.STOCK_IN_QTY||b.metric()==MetricRegistry.Code.STOCK_OUT_QTY;
                assertThat(b.warehouse()).isEqualTo(stock?s.warehouse():none);
                assertThat(b.sku()).isEqualTo(stock?s.sku():none);
                totals.put(b.metric(),totals.getOrDefault(b.metric(),aggregate(0,0)).plus(b));
                buckets.add(b);
            }
        }
        expected.forEach((metric,want)->{
            var actual=totals.getOrDefault(metric,aggregate(0,0));
            assertThat(actual.amount()).as(metric.name()).isEqualByComparingTo(want.amount());
            assertThat(actual.observations()).as(metric.name()+" observations").isEqualTo(want.observations());
        });
        return List.copyOf(buckets);
    }
}
