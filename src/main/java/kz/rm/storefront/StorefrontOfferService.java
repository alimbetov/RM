package kz.rm.storefront;

import kz.rm.iam.DomainPermission;
import kz.rm.organization.CommerceCurrencyAdmission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The seller-owned commercial offer is not a CATALOG price revision.
 * One storefront exists per tenant (uk_store_tenant); offers are tenant-bound.
 *
 * Every mutation locks IAM admission, store_front and then store_offer.
 * Publication additionally locks cat_item, matching AutoOrderService checkout
 * (store_front -> store_offer -> cat_item). No remapping of an existing SKU.
 */
@Service
public class StorefrontOfferService {
    public enum State { DRAFT, PUBLISHED, PAUSED, HIDDEN }

    public record Offer(UUID tenantId, UUID id, UUID catalogItemId, String title,
                        BigDecimal unitPrice, String currency, State state,
                        long rowVersion) {}

    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final CommerceCurrencyAdmission currencyAdmission;
    private kz.rm.fx.auto.FxAutoExecutionPreparationService autoPreparation;

    @org.springframework.beans.factory.annotation.Autowired
    void configureFxAutoPreparation(kz.rm.fx.auto.FxAutoExecutionPreparationService preparation){
        this.autoPreparation=preparation;
    }

    public StorefrontOfferService(JdbcTemplate jdbc, TenantAuthorization authorization) {
        this(jdbc, authorization, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public StorefrontOfferService(JdbcTemplate jdbc, TenantAuthorization authorization,
                                 CommerceCurrencyAdmission currencyAdmission) {
        this.jdbc = jdbc;
        this.authorization = authorization;
        this.currencyAdmission = currencyAdmission;
    }

    private void lockCurrency(UUID tenant) {
        if (currencyAdmission != null) currencyAdmission.lockKzMarket(tenant);
    }

    private void requirePublicCurrency(String currency) {
        if (currencyAdmission != null) currencyAdmission.assertKzt(currency);
    }

    @Transactional
    public Offer createDraft(VerifiedActor actor, UUID tenant, UUID catalogItemId,
                             String title, BigDecimal amount, String currency) {
        return createDraftInternal(actor,tenant,catalogItemId,title,amount,currency,false);
    }

    /** Native display offer: services are informational, not stock/checkout SKUs. */
    @Transactional
    public Offer createDisplayDraft(VerifiedActor actor,UUID tenant,UUID catalogItemId,
                                    String title,BigDecimal amount,String currency){
        return createDraftInternal(actor,tenant,catalogItemId,title,amount,currency,true);
    }
    private Offer createDraftInternal(VerifiedActor actor,UUID tenant,UUID catalogItemId,
                                      String title,BigDecimal amount,String currency,boolean display){
        UUID user = admit(actor, tenant, DomainPermission.STOREFRONT_OFFER_MANAGE);
        lockCurrency(tenant);
        lockStorefront(tenant);
        validatePrice(title, amount, currency);
        if (currencyAdmission != null) currencyAdmission.assertDraftCurrency(tenant,currency);
        validateCatalogItem(tenant,catalogItemId,false,display);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO crm.store_offer(tenant_id,id,title,unit_price,currency,
                                            state,catalog_item_id,row_version)
                VALUES (?,?,?,?,?,'DRAFT',?,0)
                """, tenant, id, title.trim(), amount, currency, catalogItemId);
        recordPriceRevision(tenant,id,0,null,amount,null,currency,user);
        audit(tenant, user, id, "STOREFRONT_OFFER_CREATED");
        return new Offer(tenant, id, catalogItemId, title.trim(), amount,
                currency, State.DRAFT, 0);
    }

    @Transactional
    public Offer updatePrice(VerifiedActor actor, UUID tenant, UUID offerId,
                             String title, BigDecimal amount, String currency,
                             long expectedVersion) {
        UUID user = admit(actor, tenant, DomainPermission.STOREFRONT_OFFER_MANAGE);
        lockCurrency(tenant);
        lockStorefront(tenant);
        validatePrice(title, amount, currency);
        Offer current = locked(tenant, offerId, expectedVersion);
        if (current.state() == State.PUBLISHED) requirePublicCurrency(currency);
        else if (currencyAdmission != null) currencyAdmission.assertDraftCurrency(tenant,currency);
        if (current.state() != State.DRAFT && current.state() != State.PAUSED
                && current.state() != State.HIDDEN && current.state() != State.PUBLISHED)
            throw new IllegalStateException("Invalid offer state");
        String normalized = title.trim();
        if (current.title().equals(normalized)
                && current.unitPrice().compareTo(amount) == 0
                && current.currency().equals(currency)) return current;
        int changed = jdbc.update("""
                UPDATE crm.store_offer
                SET title=?,unit_price=?,currency=?,row_version=row_version+1
                WHERE tenant_id=? AND id=? AND row_version=? AND state=?
                """, normalized, amount, currency, tenant, offerId, expectedVersion,
                current.state().name());
        if (changed != 1) throw new IllegalStateException("Concurrent offer modification");
        if(current.unitPrice().compareTo(amount)!=0 || !current.currency().equals(currency))
            recordPriceRevision(tenant,offerId,expectedVersion+1,
                    current.unitPrice(),amount,current.currency(),currency,user);
        audit(tenant, user, offerId, "STOREFRONT_OFFER_PRICE_UPDATED");
        return new Offer(tenant, offerId, current.catalogItemId(), normalized,
                amount, currency, current.state(), expectedVersion + 1);
    }

    /**
     * Explicit seller decision: delegates to the canonical offer CAS and
     * immutable price revision. Never uses an FX rate during checkout.
     */
    @Transactional
    public Offer approveSuggestedKzt(VerifiedActor actor, UUID tenant, UUID offerId,
                                     BigDecimal approvedKzt, long expectedVersion) {
        Offer current=get(actor,tenant,offerId);
        if(current.state()!=State.PUBLISHED)
            throw new StorefrontConflictException(StorefrontConflictException.Code.FX_SELLER_APPROVAL_PUBLISHED_ONLY);
        if(current.rowVersion()!=expectedVersion)
            throw new StorefrontConflictException(StorefrontConflictException.Code.STALE_OFFER_VERSION);
        if(!"KZT".equals(current.currency()))
            throw new StorefrontConflictException(StorefrontConflictException.Code.FX_SELLER_APPROVAL_KZT_ONLY);
        return updatePrice(actor,tenant,offerId,current.title(),
                approvedKzt,"KZT",expectedVersion);
    }

    @Transactional
    public Offer publish(VerifiedActor actor, UUID tenant, UUID offerId, long expectedVersion) {
        return transition(actor, tenant, offerId, expectedVersion, State.PUBLISHED);
    }

    @Transactional
    public Offer pause(VerifiedActor actor, UUID tenant, UUID offerId, long expectedVersion) {
        return transition(actor, tenant, offerId, expectedVersion, State.PAUSED);
    }

    @Transactional
    public Offer hide(VerifiedActor actor, UUID tenant, UUID offerId, long expectedVersion) {
        return transition(actor, tenant, offerId, expectedVersion, State.HIDDEN);
    }

    @Transactional
    public Offer get(VerifiedActor actor, UUID tenant, UUID offerId) {
        if (actor == null || tenant == null)
            throw new SecurityException("Verified actor and selected tenant required");
        authorization.requireForCommand(actor.userId(), tenant, DomainPermission.STOREFRONT_OFFER_MANAGE);
        return fetch(tenant, offerId, false);
    }

    /** Authorized management collection, including non-public offer states. */
    @Transactional
    public org.springframework.data.domain.Page<Offer> search(VerifiedActor actor,UUID tenant,
            State state,UUID catalogItemId,int page,int size) {
        admit(actor,tenant,DomainPermission.STOREFRONT_OFFER_MANAGE);
        if(page<0||size<1||size>100)throw new IllegalArgumentException("Invalid offer page");
        var where=new StringBuilder(" WHERE tenant_id=?");
        var args=new java.util.ArrayList<Object>(List.of(tenant));
        if(state!=null){where.append(" AND state=?");args.add(state.name());}
        if(catalogItemId!=null){where.append(" AND catalog_item_id=?");args.add(catalogItemId);}
        // One statement snapshot for count and rows, including an empty page.
        // Do not use count(*) over the paged rows: an out-of-range page loses its total.
        args.add(size);args.add((long)page*size);
        record Counted(long total,Offer offer){}
        var result=jdbc.query("""
            WITH matching AS (
                SELECT tenant_id,id,catalog_item_id,title,unit_price,currency,state,row_version
                FROM crm.store_offer
            """+where+"""
            ), page_rows AS (
                SELECT * FROM matching ORDER BY id LIMIT ? OFFSET ?
            )
            SELECT totals.total,p.tenant_id,p.id,p.catalog_item_id,p.title,p.unit_price,
                   p.currency,p.state,p.row_version
            FROM (SELECT count(*) AS total FROM matching) totals
            LEFT JOIN page_rows p ON TRUE ORDER BY p.id
            """,(rs,n)->new Counted(rs.getLong(1),rs.getObject(3,UUID.class)==null?null:
                new Offer(rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),
                    rs.getObject(4,UUID.class),rs.getString(5),rs.getBigDecimal(6),
                    rs.getString(7),State.valueOf(rs.getString(8)),rs.getLong(9))),args.toArray());
        var rows=result.stream().map(Counted::offer).filter(java.util.Objects::nonNull).toList();
        return new org.springframework.data.domain.PageImpl<>(rows,
            org.springframework.data.domain.PageRequest.of(page,size),result.getFirst().total());
    }

    /**
     * Closed owner port for R2C qualification. Recomputes inside the same
     * transaction; never accepts a caller-supplied candidate or assessment.
     * The database SYSTEM_AUTO fence remains closed in deployed schemas.
     */
    @Transactional
    public UUID executeFxAuto(VerifiedActor actor, UUID tenant,
            kz.rm.fx.auto.FxAutoExecutionPreparationService.Command command) {
        if (autoPreparation == null)
            throw new IllegalStateException("FX_AUTO_EXECUTION_DISABLED");
        var assessment=autoPreparation.assess(actor,tenant,command);
        if (!"WOULD_UPDATE".equals(assessment.decision()))
            throw new IllegalStateException(assessment.decision());
        Offer current=locked(tenant,command.offerId(),command.expectedOfferVersion());
        if(current.state()!=State.PUBLISHED || !"KZT".equals(current.currency())
                || current.unitPrice().compareTo(assessment.oldKzt())!=0)
            throw new IllegalStateException("FX_AUTO_TARGET_BINDING_INVALID");
        BigDecimal candidate=assessment.candidateKzt();
        validatePrice(current.title(),candidate,"KZT");
        BigDecimal delta=candidate.subtract(current.unitPrice()).abs();
        if(delta.signum()==0 || delta.compareTo(assessment.actualDeltaKzt())!=0
                || delta.compareTo(assessment.remainingKzt())>0)
            throw new IllegalStateException("FX_AUTO_BUDGET_ASSESSMENT_INVALID");
        UUID context=jdbc.queryForObject("""
            SELECT CAST(t->>'commercialContextId' AS uuid)
            FROM crm.fx_auto_policy_revision p
            CROSS JOIN LATERAL jsonb_array_elements(CAST(p.payload AS jsonb)->'targets') t
            WHERE p.tenant_id=? AND p.id=? AND CAST(t->>'offer' AS uuid)=?
            """,UUID.class,tenant,assessment.policyRevision(),current.id());
        if(context==null)throw new IllegalStateException("FX_AUTO_COMMERCIAL_CONTEXT_STALE");
        // Server-derived economic identity, not a run ID or caller key.
        String event=jdbc.queryForObject("""
            SELECT crm.fx_auto_sha_v1(jsonb_build_object(
                'schema','PRODUCT_AUTO_V1','tenant',CAST(? AS text),'offer',CAST(? AS text),
                'source',CAST(? AS text),'policyRevision',CAST(? AS text),'context',CAST(? AS text)))
            """,String.class,tenant,current.id(),command.sourceSnapshotId(),assessment.policyRevision(),context);
        UUID existing=jdbc.query("""
            SELECT id FROM crm.fx_auto_execution_receipt
            WHERE tenant_id=? AND semantic_event_key=?
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,event);
        if(existing!=null)return existing;
        actor.userId();
        if(jdbc.update("""
            UPDATE crm.store_offer SET unit_price=?,row_version=row_version+1
            WHERE tenant_id=? AND id=? AND row_version=? AND state='PUBLISHED'
              AND currency='KZT' AND unit_price=?
            """,candidate,tenant,current.id(),current.rowVersion(),current.unitPrice())!=1)
            throw new StorefrontConflictException(StorefrontConflictException.Code.STALE_OFFER_VERSION);
        UUID revision=UUID.randomUUID(),consumption=UUID.randomUUID(),receipt=UUID.randomUUID();
        // In the current release this insert fails closed in PostgreSQL.
        // The exception propagates and rolls back the preceding offer CAS.
        jdbc.update("""
            INSERT INTO crm.store_offer_price_revision
            (tenant_id,id,offer_id,offer_row_version,old_price,new_price,old_currency,new_currency,
             actor_user_id,recorded_at,provenance)
            VALUES (?,?,?,?,?,?,'KZT','KZT',NULL,clock_timestamp(),'SYSTEM_AUTO')
            """,tenant,revision,current.id(),current.rowVersion()+1,current.unitPrice(),candidate);
        jdbc.update("""
            INSERT INTO crm.fx_auto_budget_consumption
            (tenant_id,id,offer_id,price_revision_id,policy_revision_id,approval_id,delta_kzt,recorded_at)
            VALUES (?,?,?,?,?,?,?,clock_timestamp())
            """,tenant,consumption,current.id(),revision,assessment.policyRevision(),command.approvalId(),delta);
        jdbc.update("""
            INSERT INTO crm.fx_auto_execution_receipt
            (tenant_id,id,semantic_event_key,consumption_id,offer_id,price_revision_id,policy_revision_id,
             approval_id,commercial_context_id,source_snapshot_id,execution_epoch,recorded_at)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,clock_timestamp())
            """,tenant,receipt,event,consumption,current.id(),revision,assessment.policyRevision(),
            command.approvalId(),context,command.sourceSnapshotId(),command.expectedEpoch());
        actor.userId();
        return receipt;
    }

    public enum TaxBasis { TAX_INCLUDED, TAX_EXCLUDED, NONE }
    public record CommercialContext(UUID id,UUID offerId,long revision,String unitCode,
                                    TaxBasis taxBasis,UUID approvedBy,Instant approvedAt) {}

    /**
     * Owner-reviewed metadata, not price publication or tax calculation.
     * A context revision is deliberately separate from the legacy price history.
     * AUTO remains disabled until consent binds this exact context and history is qualified.
     */
    @Transactional
    public CommercialContext confirmCommercialContext(VerifiedActor actor,UUID tenant,UUID offerId,
                                                       long expectedOfferVersion,long expectedContextRevision,
                                                       String unitCode,TaxBasis taxBasis) {
        UUID user=admit(actor,tenant,DomainPermission.TENANT_RBAC_MANAGE);
        admit(actor,tenant,DomainPermission.STOREFRONT_OFFER_MANAGE);
        if(unitCode==null || !unitCode.matches("[A-Z0-9_]{1,64}") || taxBasis==null ||
                expectedContextRevision<0 || expectedContextRevision==Long.MAX_VALUE)
            throw new IllegalArgumentException("INVALID_COMMERCIAL_CONTEXT");
        lockCurrency(tenant);
        lockStorefront(tenant);
        Offer current=locked(tenant,offerId,expectedOfferVersion);
        requirePublicCurrency(current.currency());
        if(!"KZT".equals(current.currency()) || current.unitPrice().signum()<=0)
            throw new StorefrontConflictException(StorefrontConflictException.Code.COMMERCIAL_CONTEXT_KZT_REQUIRED);
        validateCatalogProduct(tenant,current.catalogItemId(),true);
        CommercialContext existing=readCommercialContext(tenant,offerId);
        long revision=existing==null?0:existing.revision();
        if(revision!=expectedContextRevision)throw new StorefrontConflictException(StorefrontConflictException.Code.STALE_COMMERCIAL_CONTEXT);
        if(existing!=null && existing.unitCode().equals(unitCode) && existing.taxBasis()==taxBasis)
            return existing;
        UUID id=UUID.randomUUID();
        Instant now=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        actor.userId();
        jdbc.update("""
            INSERT INTO crm.store_offer_commercial_context
            (tenant_id,id,offer_id,revision,unit_code,tax_basis,price_basis,approved_by,approved_at)
            VALUES (?,?,?,?,?,?,'FIXED_SINGLE_UNIT',?,?)
            """,tenant,id,offerId,revision+1,unitCode,taxBasis.name(),user,Timestamp.from(now));
        audit(tenant,user,offerId,"STOREFRONT_COMMERCIAL_CONTEXT_CONFIRMED");
        actor.userId();
        return new CommercialContext(id,offerId,revision+1,unitCode,taxBasis,user,now);
    }

    @Transactional
    public CommercialContext commercialContext(VerifiedActor actor,UUID tenant,UUID offerId) {
        admit(actor,tenant,DomainPermission.STOREFRONT_OFFER_MANAGE);
        fetch(tenant,offerId,false);
        return readCommercialContext(tenant,offerId);
    }

    /** HTTP-facing read: absence is an explicit onboarding state, not empty JSON. */
    @Transactional
    public CommercialContext requireCommercialContext(VerifiedActor actor,UUID tenant,UUID offerId){
        CommercialContext current=commercialContext(actor,tenant,offerId);
        if(current==null)throw new StorefrontNotFoundException(
            StorefrontNotFoundException.Code.COMMERCIAL_CONTEXT_NOT_CONFIGURED,"Commercial context not configured");
        return current;
    }

    private CommercialContext readCommercialContext(UUID tenant,UUID offerId) {
        return jdbc.query("""
            SELECT id,offer_id,revision,unit_code,tax_basis,approved_by,approved_at
            FROM crm.store_offer_commercial_context WHERE tenant_id=? AND offer_id=?
            ORDER BY revision DESC LIMIT 1
            """,rs->rs.next()?new CommercialContext(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                rs.getLong(3),rs.getString(4),TaxBasis.valueOf(rs.getString(5)),rs.getObject(6,UUID.class),
                rs.getTimestamp(7).toInstant()):null,tenant,offerId);
    }

    private Offer transition(VerifiedActor actor, UUID tenant, UUID offerId,
                             long expectedVersion, State target) {
        UUID user = admit(actor, tenant, target == State.PUBLISHED
                ? DomainPermission.STOREFRONT_OFFER_PUBLISH
                : DomainPermission.STOREFRONT_OFFER_MANAGE);
        lockCurrency(tenant);
        lockStorefront(tenant);
        Offer current = locked(tenant, offerId, expectedVersion);
        if (current.state() == target)
            throw new StorefrontConflictException(StorefrontConflictException.Code.OFFER_INVALID_STATE);
        boolean legal = switch (target) {
            case PUBLISHED -> current.state() == State.DRAFT
                    || current.state() == State.PAUSED || current.state() == State.HIDDEN;
            case PAUSED, HIDDEN -> current.state() == State.PUBLISHED
                    || current.state() == State.PAUSED || current.state() == State.HIDDEN;
            case DRAFT -> false;
        };
        if (!legal) throw new StorefrontConflictException(StorefrontConflictException.Code.OFFER_INVALID_STATE,"Invalid offer transition");
        if (target == State.PUBLISHED) {
            String storeState=jdbc.query("""
                    SELECT state FROM crm.store_front WHERE tenant_id=?
                    """, rs -> rs.next() ? rs.getString(1) : null, tenant);
            if (!"PUBLISHED".equals(storeState))
                throw new StorefrontConflictException(StorefrontConflictException.Code.STOREFRONT_UNAVAILABLE);
            requirePublicCurrency(current.currency());
            validateCatalogItem(tenant, current.catalogItemId(), true,true);
        }
        int changed = jdbc.update("""
                UPDATE crm.store_offer SET state=?,row_version=row_version+1
                WHERE tenant_id=? AND id=? AND row_version=? AND state=?
                """, target.name(), tenant, offerId, expectedVersion, current.state().name());
        if (changed != 1) throw new IllegalStateException("Concurrent offer transition");
        audit(tenant, user, offerId, switch (target) {
            case PUBLISHED -> "STOREFRONT_OFFER_PUBLISHED";
            case PAUSED -> "STOREFRONT_OFFER_PAUSED";
            case HIDDEN -> "STOREFRONT_OFFER_HIDDEN";
            case DRAFT -> throw new IllegalStateException("Unexpected draft transition");
        });
        return new Offer(tenant, offerId, current.catalogItemId(), current.title(),
                current.unitPrice(), current.currency(), target, expectedVersion + 1);
    }

    private Offer locked(UUID tenant, UUID id, long expectedVersion) {
        if (expectedVersion < 0)
            throw new IllegalArgumentException("Expected offer version required");
        Offer current = fetch(tenant, id, true);
        if (current.rowVersion() != expectedVersion)
            throw new StorefrontConflictException(StorefrontConflictException.Code.STALE_OFFER_VERSION);
        return current;
    }

    private Offer fetch(UUID tenant, UUID id, boolean lock) {
        if (tenant == null || id == null)
            throw new IllegalArgumentException("Offer identity required");
        String sql = """
                SELECT tenant_id,id,catalog_item_id,title,unit_price,currency,state,row_version
                FROM crm.store_offer WHERE tenant_id=? AND id=?
                """ + (lock ? " FOR UPDATE" : "");
        List<Offer> rows = jdbc.query(sql, (rs, n) -> new Offer(
                rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                rs.getObject(3, UUID.class), rs.getString(4), rs.getBigDecimal(5),
                rs.getString(6), State.valueOf(rs.getString(7)), rs.getLong(8)),
                tenant, id);
        if (rows.isEmpty()) throw new StorefrontNotFoundException(StorefrontNotFoundException.Code.RESOURCE_NOT_FOUND,"Offer not found in tenant");
        return rows.getFirst();
    }

    /** The offer CAS update and its immutable history commit atomically. */
    private void recordPriceRevision(UUID tenant,UUID offerId,long version,
                                     BigDecimal oldPrice,BigDecimal newPrice,
                                     String oldCurrency,String newCurrency,UUID actor) {
        jdbc.update("""
                INSERT INTO crm.store_offer_price_revision
                  (tenant_id,id,offer_id,offer_row_version,old_price,new_price,
                   old_currency,new_currency,actor_user_id,recorded_at)
                VALUES (?,?,?,?,?,?,?,?,?,?)
                """,tenant,UUID.randomUUID(),offerId,version,oldPrice,newPrice,
                oldCurrency,newCurrency,actor,Timestamp.from(Instant.now()));
    }

    public enum PriceProvenance { USER, SYSTEM_AUTO }

    public record PriceRevision(UUID id,long offerRowVersion,
                                BigDecimal oldPrice,BigDecimal newPrice,
                                String oldCurrency,String newCurrency,
                                UUID actorUserId,Instant recordedAt,PriceProvenance provenance) {
        public PriceRevision(UUID id,long offerRowVersion,BigDecimal oldPrice,BigDecimal newPrice,
                             String oldCurrency,String newCurrency,UUID actorUserId,Instant recordedAt){
            this(id,offerRowVersion,oldPrice,newPrice,oldCurrency,newCurrency,actorUserId,recordedAt,PriceProvenance.USER);
        }
    }

    @Transactional
    public List<PriceRevision> priceHistory(VerifiedActor actor,UUID tenant,
                                             UUID offerId,int page,int size) {
        admit(actor,tenant,DomainPermission.STOREFRONT_OFFER_MANAGE);
        if(offerId==null||page<0||size<1||size>100)
            throw new IllegalArgumentException("Invalid price history page");
        fetch(tenant,offerId,false); // do not leak foreign-tenant records
        return jdbc.query("""
                SELECT id,offer_row_version,old_price,new_price,old_currency,
                       new_currency,actor_user_id,recorded_at,provenance
                FROM crm.store_offer_price_revision
                WHERE tenant_id=? AND offer_id=?
                ORDER BY offer_row_version DESC,id DESC LIMIT ? OFFSET ?
                """,(rs,n)->new PriceRevision(rs.getObject(1,UUID.class),rs.getLong(2),
                        rs.getBigDecimal(3),rs.getBigDecimal(4),rs.getString(5),
                        rs.getString(6),rs.getObject(7,UUID.class),
                        rs.getTimestamp(8).toInstant(),PriceProvenance.valueOf(rs.getString(9))),
                tenant,offerId,size,(long)page*size);
    }

    private void lockStorefront(UUID tenant) {
        UUID id = jdbc.query("""
                SELECT id FROM crm.store_front WHERE tenant_id=? FOR UPDATE
                """, rs -> rs.next() ? rs.getObject(1, UUID.class) : null, tenant);
        if (id == null) throw new StorefrontConflictException(StorefrontConflictException.Code.STOREFRONT_UNAVAILABLE,"Tenant storefront required");
    }

    private void validateCatalogProduct(UUID tenant, UUID catalogItemId,
                                        boolean requirePublished) {
        validateCatalogItem(tenant,catalogItemId,requirePublished,false);
    }

    private void validateCatalogItem(UUID tenant,UUID catalogItemId,boolean requirePublished,boolean allowService){
        if (catalogItemId == null)
            throw new IllegalArgumentException("Catalog item required");
        record Product(String kind, String state) {}
        Product product = jdbc.query("""
                SELECT kind,state FROM crm.cat_item
                WHERE tenant_id=? AND id=? FOR UPDATE
                """, rs -> rs.next() ? new Product(rs.getString(1), rs.getString(2)) : null,
                tenant, catalogItemId);
        if (product == null || !("PRODUCT".equals(product.kind())||(allowService&&"SERVICE".equals(product.kind())))
                || "ARCHIVED".equals(product.state())
                || (requirePublished && !"PUBLISHED".equals(product.state())))
            throw new StorefrontConflictException(StorefrontConflictException.Code.CATALOG_ITEM_NOT_ELIGIBLE,"Offer requires eligible catalog PRODUCT");
    }

    private static void validatePrice(String title, BigDecimal amount, String currency) {
        if (title == null || title.isBlank() || title.trim().length() > 240
                || amount == null || amount.signum() <= 0 || amount.scale() > 4
                || amount.precision() - amount.scale() > 15
                || currency == null || !currency.matches("[A-Z]{3}"))
            throw new IllegalArgumentException("Invalid seller offer title/price/currency");
        try {
            java.util.Currency.getInstance(currency);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("Invalid ISO 4217 currency", invalid);
        }
    }

    private UUID admit(VerifiedActor actor, UUID tenant, DomainPermission permission) {
        if (actor == null || tenant == null)
            throw new SecurityException("Verified actor and selected tenant required");
        authorization.requireForCommand(actor.userId(), tenant, permission);
        return actor.userId();
    }

    private void audit(UUID tenant, UUID actor, UUID entity, String action) {
        jdbc.update("""
                INSERT INTO crm.audit_event
                  (tenant_id,id,actor_user_id,entity_id,action_code,occurred_at)
                VALUES (?,?,?,?,?,?)
                """, tenant, UUID.randomUUID(), actor, entity, action,
                Timestamp.from(Instant.now()));
    }
}
