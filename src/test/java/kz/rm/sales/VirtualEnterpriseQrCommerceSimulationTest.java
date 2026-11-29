package kz.rm.sales;

import kz.rm.autoorder.AutoOrderService;
import kz.rm.autoorder.PublishedQrCheckoutService;
import kz.rm.catalog.CatalogItem;
import kz.rm.catalog.CatalogItemService;
import kz.rm.iam.*;
import kz.rm.inventory.AuthenticatedInventoryCommands;
import kz.rm.organization.AuthenticatedOrganizationLocations;
import kz.rm.organization.OrganizationLocationEntity;
import kz.rm.organization.TenantCurrencyPolicyService;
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
    @Autowired AuthenticatedSalesCommands sales;
    @Autowired SalesOrderPreparationService prep;
    @Autowired SalesPickupHandoverService pickup;
    @Autowired SalesReturnRequestService returns;
    @Autowired SalesReturnReviewService review;
    @Autowired SalesReturnReceptionProofService receptionProof;
    @Autowired SalesReturnPhysicalService physical;
    @Autowired JdbcTemplate jdbc;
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
                DomainPermission.ORGANIZATION_LOCATION_WRITE,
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
        String request=key();
        UUID id=listCheckout.checkoutVerified(s.buyer(),s.publicQr(),quantity,s.offerVersion(),
                LIST_PRICE,"KZT",request).order().orderId();
        UUID fact=CheckoutCanonicalEvidence.assertPlaced(jdbc,s.tenant(),id);
        assertThat(listCheckout.checkoutVerified(s.buyer(),s.publicQr(),quantity,s.offerVersion(),
                LIST_PRICE,"KZT",request).order().orderId()).isEqualTo(id);
        assertThat(CheckoutCanonicalEvidence.assertPlaced(jdbc,s.tenant(),id)).isEqualTo(fact);
        order(s,id,"PLACED",quantity,LIST_PRICE);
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
    }
}
