package kz.rm.autoorder;

import kz.rm.time.BusinessEventTime;
import kz.rm.iam.EmailIdentityService;
import kz.rm.intelligence.CanonicalFactAppender;
import kz.rm.intelligence.CanonicalFactKey;
import kz.rm.organization.CommerceCurrencyAdmission;
import kz.rm.sales.SalesOrderQrReferenceService;
import kz.rm.sales.CommercialConflictException;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.ConnectionCallback;
import jakarta.annotation.PostConstruct;
import java.math.RoundingMode;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * First server-side AUTOORDER R1 foundation; NOT a public REST adapter.
 * Email delivery / OIDC claim admission are gated on the next integration slice.
 * Public controllers must never expose challenge tokens or accept userId as proof.
 */
@Service
public class AutoOrderService {
    private final JdbcTemplate jdbc;
    private final EmailIdentityService emailIdentities;
    private final SalesOrderQrReferenceService orderQrReferences;
    private final CommerceCurrencyAdmission currencyAdmission;
    private final CanonicalFactAppender canonicalFacts;
    private final BusinessEventTime businessTime;
    private String verifiedBuyerIdentityLockSql;
    private boolean postgresOrderClock;
    private Timestamp orderTimestamp(){
        // The existing seller workspace lock precedes the shared database clock.
        return Timestamp.from(businessTime.occurrence(() -> postgresOrderClock
                ? Objects.requireNonNull(jdbc.queryForObject("SELECT clock_timestamp()",Timestamp.class)).toInstant()
                : Instant.now()));
    }

    public AutoOrderService(JdbcTemplate jdbc, EmailIdentityService emailIdentities,
                            SalesOrderQrReferenceService orderQrReferences,
                            CommerceCurrencyAdmission currencyAdmission,
                            CanonicalFactAppender canonicalFacts, BusinessEventTime businessTime) {
        this.jdbc=jdbc;
        this.emailIdentities=emailIdentities;
        this.orderQrReferences=orderQrReferences;
        this.currencyAdmission=currencyAdmission;
        this.canonicalFacts=Objects.requireNonNull(canonicalFacts);
        this.businessTime=businessTime;
    }

    // The owner source is already persisted and sealed inside the caller transaction.
    // A new source must insert a new fact; a collision is not a checkout replay.
    private void appendPlacedFact(UUID tenant,UUID eventId) {
        var outcome=canonicalFacts.appendLive(new CanonicalFactKey(tenant,CanonicalFactKey.Owner.SALES,
            CanonicalFactKey.Kind.ORDER_PLACED,eventId));
        if(outcome!=CanonicalFactAppender.Outcome.INSERTED)
            throw new IllegalStateException("CANONICAL_NEW_SOURCE_ALREADY_PRESENT");
    }

    private void lockCurrencyMarket(UUID tenant) {
        if(currencyAdmission!=null)currencyAdmission.lockKzMarket(tenant);
    }
    private void requireCurrency(String currency) {
        if(currencyAdmission!=null)currencyAdmission.assertKzt(currency);
    }

    public record Line(UUID offerId,int quantity){}
    public record OrderReceipt(UUID orderId,String status,UUID tenantId){
        public OrderReceipt(UUID orderId,String status){this(orderId,status,null);}
    }
    /** Safe to expose only after transport-level anti-abuse checks and authentication are implemented. */
    public record CheckoutResult(OrderReceipt order){}

    /**
     * QR-03 price acknowledgement is a CHECK, never an amount override.
     * The current store/offer/PRODUCT/QR state and authoritative unit price
     * are compared under the existing checkout's SQL row locks.
     */
    public record QrPriceAcknowledgement(String publicRef,UUID offerId,
                                         long offerRowVersion,
                                         BigDecimal acceptedUnitPrice,String currency) {}

    @Transactional
    public CheckoutResult checkout(String slug,String email,String idempotencyKey,List<Line> lines) {
        return checkoutInternal(slug,email,idempotencyKey,lines,null,null,null);
    }

    /**
     * Historical QR-03A signature retained for source compatibility only.
     * No deployment property may enable email-first private QR checkout.
     */
    @Transactional
    public CheckoutResult checkoutPublishedQr(String slug,String email,String idempotencyKey,
                                               Line line,QrPriceAcknowledgement acknowledged) {
        throw new SecurityException("QR_VERIFIED_BUYER_REQUIRED");
    }

    @Transactional
    public CheckoutResult checkoutVerifiedPublishedQr(VerifiedActor buyer,String slug,
            String idempotencyKey,Line line,QrPriceAcknowledgement acknowledged) {
        if(buyer==null)throw new SecurityException("QR_VERIFIED_BUYER_REQUIRED");
        validateQrAcknowledgement(line,acknowledged);
        if(!"KZT".equals(acknowledged.currency()))
            throw new CommercialConflictException(CommercialConflictException.Code.PUBLIC_MARKET_CURRENCY_NOT_ALLOWED);
        return checkoutInternal(slug,null,idempotencyKey,List.of(line),acknowledged,buyer,null);
    }

    private static void validateQrAcknowledgement(Line line,QrPriceAcknowledgement acknowledged) {
        if(line==null||acknowledged==null||acknowledged.offerId()==null
                ||!acknowledged.offerId().equals(line.offerId())
                ||acknowledged.offerRowVersion()<0
                ||acknowledged.publicRef()==null
                ||!acknowledged.publicRef().matches("[A-Za-z0-9_-]{32}")
                ||acknowledged.acceptedUnitPrice()==null
                ||acknowledged.acceptedUnitPrice().signum()<0
                ||acknowledged.acceptedUnitPrice().scale()>4
                ||acknowledged.acceptedUnitPrice().precision()
                        -acknowledged.acceptedUnitPrice().scale()>15
                ||acknowledged.currency()==null
                ||!acknowledged.currency().matches("[A-Z]{3}"))
            throw new IllegalArgumentException("QR_CHECKOUT_INVALID_ACKNOWLEDGEMENT");
    }

    private record ManualOrder(VerifiedActor seller,UUID tenant,UUID customer,UUID contact,long contactVersion,
            UUID accountHint,Map<UUID,Long> versions,kz.rm.crm.AuthenticatedCrmQueries crm) {}

    /** Package-private: only the ordered native checkout composition may call this. */
    CheckoutResult checkoutManual(VerifiedActor seller,UUID tenant,UUID customer,UUID contact,long contactVersion,
            String normalizedEmail,UUID accountHint,String requestKey,List<NativeManualOrderCheckout.Line> requested,
            kz.rm.crm.AuthenticatedCrmQueries crm) {
        if(seller==null||!seller.isNativeSession()||tenant==null||customer==null||contact==null||contactVersion<0
                ||requested==null||requested.isEmpty()||requested.size()>100)
            throw new IllegalArgumentException("Invalid manual checkout");
        var versions=new TreeMap<UUID,Long>();
        var lines=new ArrayList<Line>();
        for(var line:requested){
            if(line==null||line.offerId()==null||line.expectedOfferVersion()<0
                    ||versions.putIfAbsent(line.offerId(),line.expectedOfferVersion())!=null)
                throw new IllegalArgumentException("Invalid or duplicate manual offer");
            lines.add(new Line(line.offerId(),line.quantity()));
        }
        String slug=jdbc.query("SELECT slug FROM crm.store_front WHERE tenant_id=?",
            rs->rs.next()?rs.getString(1):null,tenant);
        return checkoutInternal(slug,normalizedEmail,requestKey,lines,null,null,
            new ManualOrder(seller,tenant,customer,contact,contactVersion,accountHint,versions,crm));
    }

    private CheckoutResult checkoutInternal(String slug,String email,
            String idempotencyKey,List<Line> lines,
            QrPriceAcknowledgement acknowledged,VerifiedActor buyer,ManualOrder manual) {
        UUID principalId=buyer==null?null:buyer.userId();
        String normalized=buyer==null?emailIdentities.normalize(email):null;
        if(slug==null||slug.isBlank()||idempotencyKey==null
                ||!idempotencyKey.matches("[A-Za-z0-9_-]{8,100}")
                ||lines==null||lines.isEmpty()||lines.size()>100)
            throw new IllegalArgumentException("Invalid checkout");
        Map<UUID,Integer> basket=new TreeMap<>();
        for(Line line:lines) {
            if(line==null||line.offerId()==null||line.quantity()<1||line.quantity()>1000)
                throw new IllegalArgumentException("Invalid line");
            // The per-line limit must also hold after duplicate offer IDs are merged.
            // Reject before reading tenant data or creating any IAM/SALES side effects.
            basket.merge(line.offerId(),line.quantity(),(current, added) -> {
                int total=Math.addExact(current,added);
                if(total>1000) throw new IllegalArgumentException("Aggregated offer quantity exceeds limit");
                return total;
            });
        }
        UUID tenant=jdbc.query("""
            SELECT tenant_id FROM crm.store_front WHERE slug=?
            """,rs->{if(!rs.next())throw new IllegalArgumentException("Store not accepting orders");
                return rs.getObject(1,UUID.class);},slug);
        if(manual!=null&&!manual.tenant().equals(tenant))throw new SecurityException("Store tenant mismatch");
        // Legacy email-first checkout's fingerprint is unchanged. QR mode gets
        // an operation-aware suffix, so the shared seller checkout receipt cannot
        // be replayed across QR/non-QR modes with a misleading result.
        String qrIntent=acknowledged==null?"":"|QR_LIST_V1|"+acknowledged.publicRef()
                +"|"+acknowledged.offerId()+"|"+acknowledged.offerRowVersion()
                +"|"+acknowledged.acceptedUnitPrice().stripTrailingZeros().toPlainString()
                +"|"+acknowledged.currency();
        String buyerFingerprint=buyer==null?normalized:
                "RM/QR-VERIFIED-LIST/V1|"+tenant+"|"+principalId;
        byte[] requestHash=digest(buyerFingerprint+"|"+basket.entrySet().stream()
                .map(e->e.getKey()+":"+e.getValue()).collect(Collectors.joining(","))
                +qrIntent+(manual==null?"":"|RM/SELLER-MANUAL/V1|"+manual.seller().userId()
                    +"|"+tenant+"|"+manual.customer()+"|"+manual.contact()+"|"+manual.contactVersion()
                    +"|"+manual.versions().entrySet().stream().map(e->e.getKey()+":"+e.getValue()).collect(Collectors.joining(","))));
        // An existing legacy receipt is immutable; retain its historical replay
        // contract without re-provisioning an address that may now be retired.
        if(buyer==null&&manual==null){
            var committed=checkoutReceipts(tenant,idempotencyKey,requestHash,null);
            if(!committed.isEmpty())return new CheckoutResult(committed.getFirst());
        }
        // Global IAM admission precedes checkout stripe and workspace for every
        // NEW checkout. Native admission already holds its account lock.
        // Legacy provisioning is in this SAME transaction: invalid price/store,
        // receipt conflict or a failed commit rolls it back with the order.
        BuyerProof buyerProof=buyer==null?null:lockVerifiedBuyer(buyer);
        // Manual retries already hold the email stripe. A committed receipt is
        // a hint to skip IAM provisioning, not authorization to return it.
        // Always fence workspace and repeat seller/contact admission first.
        boolean manualReplay=manual!=null&&Boolean.TRUE.equals(jdbc.query("""
            SELECT 1 FROM crm.sales_checkout_receipt WHERE tenant_id=? AND idempotency_key=?
            """,(org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),tenant,idempotencyKey));
        UUID legacyIdentity=buyer==null&&!manualReplay?(manual==null?emailIdentities.findOrProvision(normalized):
            emailIdentities.findOrProvisionForManualOrder(normalized,manual.accountHint())).identityId():null;
        lockStripe("crm.sales_checkout_lock", tenant + ":" + idempotencyKey);
        if(manual!=null){
            lockActiveCheckoutWorkspace(tenant);
            var contact=manual.crm().manualOrderContact(manual.seller(),tenant,manual.customer(),manual.contact());
            if(contact.rowVersion()!=manual.contactVersion()||!normalized.equals(emailIdentities.normalize(contact.email())))
                throw new IllegalArgumentException("Manual order contact changed");
            manual.seller().userId();
        }
        List<OrderReceipt> existing=checkoutReceipts(tenant,idempotencyKey,requestHash,buyerProof);
        if(!existing.isEmpty()) {
            if(buyer!=null)buyer.userId();
            return new CheckoutResult(existing.get(0));
        }
        if(manualReplay)throw new IllegalStateException("Committed manual checkout receipt unavailable");
        // New checkout must be serialized with IAM tenant suspension.
        // Lock order: IAM identity/account -> checkout stripe -> workspace -> storefront -> offer -> catalogue.
        // Exact idempotent replay above remains available for previously accepted orders.
        // Unlike seller commands, buyers never need membership of the seller tenant.
        if(manual==null)lockActiveCheckoutWorkspace(tenant);
        lockCurrencyMarket(tenant);
        String storefrontState=jdbc.query("""
            SELECT state FROM crm.store_front WHERE tenant_id=? AND slug=? FOR UPDATE
            """,rs->rs.next()?rs.getString(1):null,tenant,slug);
        if(!"PUBLISHED".equals(storefrontState))
            throw new IllegalArgumentException("Store not accepting orders");


        // Server-owned prices and availability; no trust in client-provided title, totals or tenant.
        List<Offer> offers=new ArrayList<>();
        for(var entry:basket.entrySet()) {
            Offer offer=jdbc.query("""
                SELECT o.title,o.unit_price,o.currency,o.catalog_item_id,o.row_version
                FROM crm.store_offer o
                JOIN crm.cat_item c ON c.tenant_id=o.tenant_id AND c.id=o.catalog_item_id
                WHERE o.tenant_id=? AND o.id=? AND o.state='PUBLISHED'
                  AND c.kind='PRODUCT' AND c.state='PUBLISHED'
                FOR UPDATE
                """,rs->{if(!rs.next())throw new IllegalArgumentException(
                        "Offer unavailable or SKU not a published PRODUCT");
                    if(manual!=null&&rs.getLong(5)!=manual.versions().get(entry.getKey()))
                        throw new CommercialConflictException(CommercialConflictException.Code.PRICE_RECONFIRM_REQUIRED);
                    return new Offer(entry.getKey(),rs.getString(1),rs.getBigDecimal(2),
                            rs.getString(3),rs.getObject(4,UUID.class),entry.getValue());
                },tenant,entry.getKey());
            offers.add(offer);
        }
        String currency=offers.getFirst().currency();
        if(offers.stream().anyMatch(o->!currency.equals(o.currency())))
            throw new IllegalArgumentException("Mixed currencies not supported");
        requireCurrency(currency);
        if(buyerProof!=null && !"KZT".equals(currency))
            throw new CommercialConflictException(CommercialConflictException.Code.PUBLIC_MARKET_CURRENCY_NOT_ALLOWED);
        if(acknowledged!=null) {
            // The storefront/offer rows are already locked. A QR revoke or a
            // seller price update MUST wait for this checkout, or commit before
            // this check and cause a fail-closed rejection.
            if(offers.size()!=1||!offers.getFirst().offerId().equals(acknowledged.offerId()))
                throw new IllegalArgumentException("QR_CHECKOUT_SINGLE_PRODUCT_ONLY");
            Long version=jdbc.queryForObject("""
                    SELECT row_version FROM crm.store_offer
                    WHERE tenant_id=? AND id=?
                    """,Long.class,tenant,acknowledged.offerId());
            if(version==null||version!=acknowledged.offerRowVersion()
                    ||offers.getFirst().unitPrice().compareTo(
                            acknowledged.acceptedUnitPrice())!=0
                    ||!offers.getFirst().currency().equals(acknowledged.currency()))
                throw new CommercialConflictException(CommercialConflictException.Code.PRICE_RECONFIRM_REQUIRED);
            Integer active=jdbc.queryForObject("""
                    SELECT count(*) FROM crm.store_offer_qr_ref
                    WHERE tenant_id=? AND offer_id=? AND public_ref=?
                      AND state='ACTIVE' AND active_offer_id=offer_id
                    """,Integer.class,tenant,acknowledged.offerId(),acknowledged.publicRef());
            if(active==null||active!=1)
                throw new CommercialConflictException(CommercialConflictException.Code.QR_UNAVAILABLE);
        }
        BigDecimal total=offers.stream().map(o->o.unitPrice().multiply(BigDecimal.valueOf(o.quantity())))
                .reduce(BigDecimal.ZERO,BigDecimal::add);
        if(buyer!=null)buyer.userId();
        if(manual!=null)manual.seller().userId();
        // IAM alone owns global email deduplication and pending account provisioning.
        UUID identityId=buyerProof==null?legacyIdentity:buyerProof.emailIdentityId();
        UUID buyerId=buyerProof==null?null:buyerProof.userId();
        UUID orderId=UUID.randomUUID();
        Timestamp now=orderTimestamp();
        jdbc.update("""
            INSERT INTO crm.sales_order(tenant_id,id,pending_email_identity_id,buyer_user_id,status,total_amount,currency,created_at,fulfillment_mode)
            VALUES (?,?,?,?,'PLACED',?,?,?,?)
            """,tenant,orderId,identityId,buyerId,total,currency,now,
            acknowledged==null?"STANDARD":"PICKUP_PROOF_REQUIRED");
        if(manual!=null)jdbc.update("""
            INSERT INTO crm.sales_manual_order_origin(tenant_id,order_id,seller_user_id,customer_id,contact_id,contact_version,created_at)
            VALUES (?,?,?,?,?,?,?)
            """,tenant,orderId,manual.seller().userId(),manual.customer(),manual.contact(),manual.contactVersion(),now);
        for(Offer o:offers) {
            jdbc.update("""
                INSERT INTO crm.sales_order_line
                  (tenant_id,id,order_id,offer_id,title_snapshot,quantity,
                   unit_price_snapshot,currency,catalog_item_id_snapshot)
                VALUES (?,?,?,?,?,?,?,?,?)
                """,tenant,UUID.randomUUID(),orderId,o.offerId(),o.title(),
                    o.quantity(),o.unitPrice(),currency,o.catalogItemId());
        }
        UUID placedEventId=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO crm.sales_order_status_event(tenant_id,id,order_id,event_type,occurred_at)
            VALUES (?,?,?,'PLACED',?)
            """,tenant,placedEventId,orderId,now);
        appendPlacedFact(tenant,placedEventId);
        jdbc.update("""
            INSERT INTO crm.sales_checkout_receipt(tenant_id,idempotency_key,request_sha256,order_id,created_at)
            VALUES (?,?,?,?,?)
            """,tenant,idempotencyKey,requestHash,orderId,now);
        // Fresh proof is always required; token stays encrypted in an internal durable outbox.
        if(buyerProof==null)emailIdentities.queueVerification(identityId);
        // QR-03B: create a NONSECRET stable locator while the newly created
        // order, immutable lines, status event, checkout receipt and IAM
        // verification outbox share ONE transaction. It is deliberately NOT
        // returned in this unverified email-first checkout response.
        orderQrReferences.issueAtPlaced(tenant,orderId);
        return new CheckoutResult(new OrderReceipt(orderId,"PLACED",tenant));
    }



    private void lockActiveCheckoutWorkspace(UUID tenant){
        String state=jdbc.query("""
            SELECT status FROM public.iam_workspace
            WHERE id=? AND kind='ORGANIZATION' FOR UPDATE
            """,rs->rs.next()?rs.getString(1):null,tenant);
        if(!"ACTIVE".equals(state))throw new IllegalArgumentException("Store not accepting orders");
    }

    private List<OrderReceipt> checkoutReceipts(UUID tenant,String idempotencyKey,byte[] requestHash,BuyerProof buyerProof) {
        return jdbc.query("""
            SELECT r.order_id,r.request_sha256,o.status,o.buyer_user_id FROM crm.sales_checkout_receipt r
            JOIN crm.sales_order o ON o.tenant_id=r.tenant_id AND o.id=r.order_id
            WHERE r.tenant_id=? AND r.idempotency_key=?
            """,(rs,n)->{
                if(!MessageDigest.isEqual(requestHash,rs.getBytes(2))
                        ||(buyerProof!=null && !buyerProof.userId().equals(rs.getObject(4,UUID.class))))
                    throw new IllegalArgumentException("Idempotency key reused with different request");
                return new OrderReceipt(rs.getObject(1,UUID.class),rs.getString(3),tenant);
            },tenant,idempotencyKey);
    }

    /**
     * QR-04B: agreed personalized price enters the SAME SALES checkout ledger,
     * checkout stripe, order line snapshot, email identity and QR issuer.
     * Never uses a typed customer email or creates a second order engine.
     *
     * Lock DAG: buyer account/current email -> checkout stripe -> seller workspace ->
     * storefront -> offer -> catalog -> accepted quote -> order writes.
     * Proposal mutations lock buyer/seller before workspace/offer/proposal.
     * No operation ever locks proposal after the quote in this method.
     */
    public record AcceptedQuoteAck(long agreedRevision,int quantity,
                                   BigDecimal agreedUnitPrice,String currency) {}
    private record Quote(UUID id,UUID proposalId,UUID offerId,UUID buyerId,
                         long agreedRevision,int quantity,BigDecimal price,
                         String currency,String state,Instant expiresAt) {}
    private record CurrentOffer(String title,BigDecimal listPrice,String currency,
                                UUID catalogItemId,String state) {}

    @PostConstruct
    void configureQuoteLocks() {
        String db=jdbc.execute((ConnectionCallback<String>) c->
                c.getMetaData().getDatabaseProductName());
        postgresOrderClock=db!=null&&db.toLowerCase(java.util.Locale.ROOT).contains("postgresql");
        String suffix=postgresOrderClock?"FOR SHARE":"FOR UPDATE";
        verifiedBuyerIdentityLockSql="SELECT status,external_subject "
                +"FROM public.iam_user_account WHERE id=? "+suffix;
    }

    private record BuyerAccount(String status,String externalSubject) {}
    private record BuyerProof(UUID userId,UUID emailIdentityId) {}

    /** Buyer account -> verified email -> checkout stripe -> seller workspace. */
    private BuyerProof lockVerifiedBuyer(VerifiedActor buyer) {
        UUID user=buyer.userId();
        List<BuyerAccount> accounts=jdbc.query(verifiedBuyerIdentityLockSql,
                (rs,n)->new BuyerAccount(rs.getString(1),rs.getString(2)),user);
        if(accounts.size()!=1 || !"ACTIVE".equals(accounts.getFirst().status()))
            throw new SecurityException("VERIFIED_BUYER_REQUIRED");
        // A native actor is valid only inside its session-admitted transaction.
        // NativeSessionService already holds the account fence and validates
        // the active credential, session version and verified current email.
        String subject=accounts.getFirst().externalSubject();
        if(buyer.isNativeSession()?subject!=null:subject==null||subject.isBlank())
            throw new SecurityException("VERIFIED_BUYER_REQUIRED");
        List<UUID> identities=jdbc.query("""
                SELECT id FROM public.iam_email_identity
                WHERE user_id=? AND lifecycle_state='CURRENT'
                  AND verified_at IS NOT NULL FOR UPDATE
                """,(rs,n)->rs.getObject(1,UUID.class),user);
        if(identities.size()!=1)
            throw new SecurityException("VERIFIED_EMAIL_REQUIRED");
        buyer.userId(); // fail closed if expiry elapsed while acquiring locks
        return new BuyerProof(user,identities.getFirst());
    }

    @Transactional
    public CheckoutResult checkoutAcceptedQuote(VerifiedActor buyer,UUID tenant,
                                                UUID quoteId,AcceptedQuoteAck accepted,
                                                String idempotencyKey) {
        if(buyer==null||tenant==null||quoteId==null||accepted==null
                ||accepted.agreedRevision()<1||accepted.quantity()<1
                ||accepted.quantity()>1000||accepted.agreedUnitPrice()==null
                ||accepted.agreedUnitPrice().signum()<=0
                ||accepted.agreedUnitPrice().scale()>4
                ||accepted.agreedUnitPrice().precision()
                        -accepted.agreedUnitPrice().scale()>15
                ||accepted.currency()==null||!accepted.currency().matches("[A-Z]{3}")
                ||idempotencyKey==null
                ||!idempotencyKey.matches("[A-Za-z0-9_-]{8,100}"))
            throw new IllegalArgumentException("QUOTE_CHECKOUT_INVALID");
        UUID user=buyer.userId(); // verified Native or OIDC identity, never client UUID
        BigDecimal acceptedPrice=accepted.agreedUnitPrice()
                .setScale(4,RoundingMode.UNNECESSARY);
        byte[] requestHash=digest("RM/QR-04B/V1|"+tenant+"|"+user+"|"
                +quoteId+"|"+accepted.agreedRevision()+"|"+accepted.quantity()
                +"|"+acceptedPrice.stripTrailingZeros().toPlainString()
                +"|"+accepted.currency());
        // Shared seller-wide checkout namespace from QR-03A and normal lists.
        BuyerProof buyerProof=lockVerifiedBuyer(buyer);
        lockStripe("crm.sales_checkout_lock",tenant+":"+idempotencyKey);

        List<OrderReceipt> replays=jdbc.query("""
                SELECT r.order_id,r.request_sha256,o.status,o.buyer_user_id
                FROM crm.sales_checkout_receipt r
                JOIN crm.sales_order o ON o.tenant_id=r.tenant_id AND o.id=r.order_id
                WHERE r.tenant_id=? AND r.idempotency_key=?
                """,(rs,n)->{
                    if(!MessageDigest.isEqual(requestHash,rs.getBytes(2))
                            ||!buyerProof.userId().equals(rs.getObject(4,UUID.class)))
                        throw new IllegalArgumentException(
                                "Idempotency key reused with different request");
                    return new OrderReceipt(rs.getObject(1,UUID.class),
                            rs.getString(3),tenant);
                },tenant,idempotencyKey);
        if(!replays.isEmpty()) {
            buyer.userId();
            return new CheckoutResult(replays.getFirst());
        }

        String workspace=jdbc.query("""
                SELECT status FROM public.iam_workspace
                WHERE id=? AND kind='ORGANIZATION' FOR UPDATE
                """,rs->rs.next()?rs.getString(1):null,tenant);
        if(!"ACTIVE".equals(workspace))
            throw new CommercialConflictException(CommercialConflictException.Code.SELLER_INACTIVE);
        lockCurrencyMarket(tenant);
        String storefront=jdbc.query("""
                SELECT state FROM crm.store_front WHERE tenant_id=? FOR UPDATE
                """,rs->rs.next()?rs.getString(1):null,tenant);
        if(!"PUBLISHED".equals(storefront))
            throw new CommercialConflictException(CommercialConflictException.Code.SELLER_STOREFRONT_PAUSED);

        // Preliminary lookup supplies lock target only, never sale terms.
        UUID offerId=jdbc.query("""
                SELECT offer_id FROM crm.sales_accepted_quote
                WHERE tenant_id=? AND id=?
                """,rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,quoteId);
        if(offerId==null)throw new SecurityException("QUOTE_NOT_ACCESSIBLE");
        CurrentOffer offer=jdbc.query("""
                SELECT title,unit_price,currency,catalog_item_id,state
                FROM crm.store_offer
                WHERE tenant_id=? AND id=? FOR UPDATE
                """,rs->rs.next()?new CurrentOffer(rs.getString(1),
                rs.getBigDecimal(2),rs.getString(3),
                rs.getObject(4,UUID.class),rs.getString(5)):null,
                tenant,offerId);
        if(offer==null||!"PUBLISHED".equals(offer.state())
                ||offer.catalogItemId()==null)
            throw new CommercialConflictException(CommercialConflictException.Code.QUOTE_OFFER_UNAVAILABLE);
        String product=jdbc.query("""
                SELECT kind || ':' || state FROM crm.cat_item
                WHERE tenant_id=? AND id=? FOR UPDATE
                """,rs->rs.next()?rs.getString(1):null,tenant,offer.catalogItemId());
        if(!"PRODUCT:PUBLISHED".equals(product))
            throw new CommercialConflictException(CommercialConflictException.Code.QUOTE_PRODUCT_UNAVAILABLE);
        Quote quote=jdbc.query("""
                SELECT id,proposal_id,offer_id,buyer_user_id,agreed_revision,
                       quantity,agreed_unit_price,currency,state,expires_at
                FROM crm.sales_accepted_quote
                WHERE tenant_id=? AND id=? FOR UPDATE
                """,rs->rs.next()?new Quote(rs.getObject(1,UUID.class),
                rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),
                rs.getObject(4,UUID.class),rs.getLong(5),rs.getInt(6),
                rs.getBigDecimal(7),rs.getString(8),rs.getString(9),
                rs.getTimestamp(10).toInstant()):null,tenant,quoteId);
        if(quote==null||!quote.buyerId().equals(user)||!quote.offerId().equals(offerId))
            throw new SecurityException("QUOTE_NOT_ACCESSIBLE");
        if(!"AVAILABLE".equals(quote.state()))
            throw new CommercialConflictException(CommercialConflictException.Code.QUOTE_ALREADY_CONSUMED_OR_INVALID);
        if(!Instant.now().isBefore(quote.expiresAt()))
            throw new CommercialConflictException(CommercialConflictException.Code.QUOTE_EXPIRED);
        if(quote.agreedRevision()!=accepted.agreedRevision()
                ||quote.quantity()!=accepted.quantity()
                ||quote.price().compareTo(acceptedPrice)!=0
                ||!quote.currency().equals(accepted.currency()))
            throw new CommercialConflictException(CommercialConflictException.Code.QUOTE_RECONFIRM_REQUIRED);
        // The public STOREFRONT list price may change AFTER acceptance.
        // A negotiated price is immutable in this quote, never a client override.
        if(!quote.currency().equals(offer.currency()))
            throw new CommercialConflictException(CommercialConflictException.Code.QUOTE_CURRENCY_CHANGED);
        requireCurrency(quote.currency());
        // W2 first invariant: NEW negotiated QR orders may never be foreign-currency,
        // even under a disabled staged market-policy flag. Existing receipts replay above.
        if(!"KZT".equals(quote.currency()))
            throw new CommercialConflictException(CommercialConflictException.Code.PUBLIC_MARKET_CURRENCY_NOT_ALLOWED);
        Integer agreed=jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_price_proposal
                WHERE tenant_id=? AND id=? AND state='AGREED' AND offer_id=?
                  AND buyer_user_id=? AND quantity=?
                """,Integer.class,tenant,quote.proposalId(),offerId,user,quote.quantity());
        if(agreed==null||agreed!=1)
            throw new IllegalStateException("QUOTE_PROPOSAL_INCONSISTENT");

        UUID orderId=UUID.randomUUID();
        Timestamp now=orderTimestamp();
        BigDecimal total=quote.price().multiply(BigDecimal.valueOf(quote.quantity()));
        buyer.userId();
        jdbc.update("""
                INSERT INTO crm.sales_order
                  (tenant_id,id,pending_email_identity_id,buyer_user_id,status,
                   total_amount,currency,created_at,fulfillment_mode)
                VALUES (?,?,?,?,'PLACED',?,?,?,'PICKUP_PROOF_REQUIRED')
                """,tenant,orderId,buyerProof.emailIdentityId(),user,total,
                quote.currency(),now);
        jdbc.update("""
                INSERT INTO crm.sales_order_line
                  (tenant_id,id,order_id,offer_id,title_snapshot,quantity,
                   unit_price_snapshot,currency,catalog_item_id_snapshot,
                   price_source,accepted_quote_id)
                VALUES (?,?,?,?,?,?,?,?,?,'NEGOTIATED',?)
                """,tenant,UUID.randomUUID(),orderId,offerId,offer.title(),
                quote.quantity(),quote.price(),quote.currency(),
                offer.catalogItemId(),quoteId);
        UUID placedEventId=UUID.randomUUID();
        jdbc.update("""
                INSERT INTO crm.sales_order_status_event
                  (tenant_id,id,order_id,event_type,occurred_at)
                VALUES (?,?,?,'PLACED',?)
                """,tenant,placedEventId,orderId,now);
        appendPlacedFact(tenant,placedEventId);
        jdbc.update("""
                INSERT INTO crm.sales_checkout_receipt
                  (tenant_id,idempotency_key,request_sha256,order_id,created_at)
                VALUES (?,?,?,?,?)
                """,tenant,idempotencyKey,requestHash,orderId,now);
        int consumed=jdbc.update("""
                UPDATE crm.sales_accepted_quote
                SET state='CONSUMED',consumed_order_id=?,consumed_at=?
                WHERE tenant_id=? AND id=? AND state='AVAILABLE'
                  AND consumed_order_id IS NULL
                """,orderId,now,tenant,quoteId);
        if(consumed!=1)throw new CommercialConflictException(CommercialConflictException.Code.QUOTE_CONSUME_RACE);
        orderQrReferences.issueAtPlaced(tenant,orderId);
        return new CheckoutResult(new OrderReceipt(orderId,"PLACED",tenant));
    }

    /**
     * Token MUST come from a challenge message delivered to the email address.
     * Do not call with an actor-supplied user ID.
     */
    @Transactional
    public UUID verifyEmail(UUID challengeId,String presentedToken) {
        UUID userId=emailIdentities.verifyEmail(challengeId,presentedToken);
        // SALES owns buyer order association; IAM verification grants no HTTP session.
        jdbc.update("""
            UPDATE crm.sales_order SET buyer_user_id=?
            WHERE pending_email_identity_id IN
              (SELECT id FROM iam_email_identity
                 WHERE user_id=? AND lifecycle_state='CURRENT'
                   AND verified_at IS NOT NULL)
              AND buyer_user_id IS NULL
            """,userId,userId);
        return userId;
    }

    /**
     * For trusted authenticated layer ONLY: must pass verified principal's stable UUID.
     * This method is not exposed through public API.
     */
    @Transactional(readOnly=true)
    List<OrderReceipt> buyerOrders(UUID authenticatedUserId) {
        if(authenticatedUserId==null)throw new SecurityException("Authentication required");
        Integer verified=jdbc.queryForObject("""
            SELECT count(*) FROM iam_email_identity e JOIN iam_user_account u ON u.id=e.user_id
            WHERE e.user_id=? AND e.lifecycle_state='CURRENT'
              AND e.verified_at IS NOT NULL AND u.status='ACTIVE'
            """,Integer.class,authenticatedUserId);
        if(verified==null||verified==0)throw new SecurityException("Verified email required");
        return jdbc.query("""
            SELECT id,status,tenant_id FROM crm.sales_order WHERE buyer_user_id=?
            ORDER BY created_at DESC,id DESC
            """,(rs,n)->new OrderReceipt(rs.getObject(1,UUID.class),rs.getString(2),rs.getObject(3,UUID.class)),
                authenticatedUserId);
    }

    /** Bounded history. Principal identity is taken only from AuthenticatedBuyerOrders. */
    @Transactional(readOnly=true)
    org.springframework.data.domain.Page<OrderReceipt> buyerOrdersPage(
            UUID authenticatedUserId,int page,int size) {
        if(page<0||size<1||size>100)
            throw new IllegalArgumentException("Page must be nonnegative, size 1..100");
        if(authenticatedUserId==null)throw new SecurityException("Authentication required");
        Integer verified=jdbc.queryForObject("""
            SELECT count(*) FROM iam_email_identity e JOIN iam_user_account u ON u.id=e.user_id
            WHERE e.user_id=? AND e.lifecycle_state='CURRENT'
              AND e.verified_at IS NOT NULL AND u.status='ACTIVE'
            """,Integer.class,authenticatedUserId);
        if(verified==null||verified==0)throw new SecurityException("Verified email required");
        Long count=jdbc.queryForObject("""
            SELECT count(*) FROM crm.sales_order WHERE buyer_user_id=?
            """,Long.class,authenticatedUserId);
        var orders=jdbc.query("""
            SELECT id,status,tenant_id FROM crm.sales_order WHERE buyer_user_id=?
            ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?
            """,(rs,n)->new OrderReceipt(rs.getObject(1,UUID.class),rs.getString(2),rs.getObject(3,UUID.class)),
                authenticatedUserId,size,(long)page*size);
        return new org.springframework.data.domain.PageImpl<>(orders,
                org.springframework.data.domain.PageRequest.of(page,size),
                count==null?0:count);
    }

    private record Offer(UUID offerId,String title,BigDecimal unitPrice,String currency,
                         UUID catalogItemId,int quantity){}
    /**
     * Database row locks are transaction-scoped and shared by pods.
     * Table names are fixed, never built from request data.
     * 256 stripes are an R1 correctness choice; throughput qualification is separate.
     */
    private void lockStripe(String table, String value) {
        if (!table.equals("crm.sales_checkout_lock"))
            throw new IllegalArgumentException("Unknown lock");
        int bucket=Math.floorMod(Arrays.hashCode(digest(value)),256);
        Integer acquired=jdbc.queryForObject("SELECT bucket FROM "+table+" WHERE bucket=? FOR UPDATE",
                Integer.class,bucket);
        if(acquired==null || acquired!=bucket)
            throw new IllegalStateException("Lock stripe missing");
    }

    private static byte[] digest(String text){
        try{return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
}
