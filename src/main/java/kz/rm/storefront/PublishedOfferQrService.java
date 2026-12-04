package kz.rm.storefront;

import kz.rm.iam.DomainPermission;
import kz.rm.organization.CommerceCurrencyAdmission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * QR-01: seller-owned stable references to existing published PRODUCT offers.
 *
 * A public reference is not an authentication credential. QR creation does not
 * create a catalog item, price, stock balance or order. Lock acquisition follows
 * existing seller commands: IAM -> storefront -> offer -> catalog item.
 */
@Service
public class PublishedOfferQrService {
    public enum State { ACTIVE, REVOKED }

    public record Reference(UUID offerId, String publicRef, int generation,
                            State state, long rowVersion, Instant issuedAt) {}

    private record OfferState(long version, String state, UUID catalogItemId, String currency) {}

    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final CommerceCurrencyAdmission currencyAdmission;

    public PublishedOfferQrService(JdbcTemplate jdbc, TenantAuthorization authorization) {
        this(jdbc,authorization,null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public PublishedOfferQrService(JdbcTemplate jdbc, TenantAuthorization authorization,
                                   CommerceCurrencyAdmission currencyAdmission) {
        this.jdbc = jdbc;
        this.authorization = authorization;
        this.currencyAdmission = currencyAdmission;
    }

    /**
     * Natural-key idempotency: concurrent issuance for one published offer
     * returns the same ACTIVE reference. Existing alias survives price updates;
     * stale expected offer version is rejected (use reprint to retrieve an alias).
     */
    @Transactional
    public Reference issueOrGet(VerifiedActor actor, UUID tenant, UUID offerId,
                                long expectedOfferVersion) {
        UUID user = admit(actor, tenant);
        lockCurrencyForIssue(tenant);
        String storeState = lockStore(tenant);
        OfferState offer = lockOffer(tenant, offerId);
        if (offer.version() != expectedOfferVersion)
            throw new StorefrontConflictException(StorefrontConflictException.Code.STALE_OFFER_VERSION);
        requirePublished(storeState, offer, tenant);
        Reference existing = active(tenant, offerId);
        if (existing != null) return existing;
        if(latest(tenant,offerId)!=null)
            throw new StorefrontConflictException(StorefrontConflictException.Code.QR_REISSUE_REQUIRED);
        return insert(tenant, offerId, user);
    }

    /** Reprints the same literal reference. This is a staff-only management read. */
    @Transactional
    public Reference reprint(VerifiedActor actor, UUID tenant, UUID offerId) {
        admit(actor, tenant);
        lockStore(tenant);
        lockOffer(tenant, offerId);
        Reference existing = active(tenant, offerId);
        if (existing == null) throw new StorefrontConflictException(StorefrontConflictException.Code.QR_NOT_ISSUED);
        return existing;
    }

    /** Legacy service callers can revoke generation one only; no version-only ABA bypass. */
    @Deprecated
    @Transactional
    public Reference revoke(VerifiedActor actor, UUID tenant, UUID offerId,
                            long expectedQrVersion) {
        return revoke(actor,tenant,offerId,1,expectedQrVersion);
    }

    @Transactional
    public Reference revoke(VerifiedActor actor, UUID tenant, UUID offerId,
                            int expectedGeneration,long expectedQrVersion) {
        UUID user = admit(actor, tenant);
        if(expectedGeneration<1||expectedQrVersion<0)
            throw new IllegalArgumentException("QR_REQUEST_INVALID");
        lockStore(tenant);
        lockOffer(tenant, offerId);
        Reference existing = active(tenant, offerId);
        if (existing == null) throw new StorefrontConflictException(StorefrontConflictException.Code.QR_NOT_ISSUED);
        if (existing.generation() != expectedGeneration)
            throw new StorefrontConflictException(StorefrontConflictException.Code.STALE_QR_GENERATION);
        if (existing.rowVersion() != expectedQrVersion)
            throw new StorefrontConflictException(StorefrontConflictException.Code.STALE_QR_VERSION);
        int changed = jdbc.update("""
                UPDATE crm.store_offer_qr_ref
                SET state='REVOKED',active_offer_id=NULL,revoked_at=?,
                    row_version=row_version+1
                WHERE tenant_id=? AND offer_id=? AND state='ACTIVE'
                  AND generation=? AND row_version=?
                """, Timestamp.from(Instant.now()), tenant, offerId, expectedGeneration, expectedQrVersion);
        if (changed != 1) throw new StorefrontConflictException(StorefrontConflictException.Code.STALE_QR_VERSION);
        audit(tenant, user, offerId, "PRODUCT_QR_REVOKED");
        return new Reference(offerId, existing.publicRef(), existing.generation(),
                State.REVOKED, existing.rowVersion() + 1, existing.issuedAt());
    }

    /** A fresh editor can recover the last generation, even after revocation. */
    @Transactional
    public List<Reference> status(VerifiedActor actor,UUID tenant,UUID offerId){
        admit(actor,tenant);
        lockStore(tenant);
        lockOffer(tenant,offerId);
        Reference last=latest(tenant,offerId);
        return last==null?List.of():List.of(last);
    }

    /** Legacy callers may reissue after generation one only. */
    @Deprecated
    @Transactional
    public Reference reissue(VerifiedActor actor, UUID tenant, UUID offerId,
                             long expectedOfferVersion) {
        return reissue(actor,tenant,offerId,1,expectedOfferVersion);
    }

    /** A new alias is authorized only by the specified last revoked generation. */
    @Transactional
    public Reference reissue(VerifiedActor actor, UUID tenant, UUID offerId,
                             int expectedGeneration,long expectedOfferVersion) {
        UUID user = admit(actor, tenant);
        if(expectedGeneration<1||expectedOfferVersion<0)
            throw new IllegalArgumentException("QR_REQUEST_INVALID");
        lockCurrencyForIssue(tenant);
        String storeState = lockStore(tenant);
        OfferState offer = lockOffer(tenant, offerId);
        if (offer.version() != expectedOfferVersion)
            throw new StorefrontConflictException(StorefrontConflictException.Code.STALE_OFFER_VERSION);
        requirePublished(storeState, offer, tenant);
        if (active(tenant, offerId) != null)
            throw new StorefrontConflictException(StorefrontConflictException.Code.QR_ALREADY_ACTIVE);
        Reference last=latest(tenant,offerId);
        if(last==null)throw new StorefrontConflictException(StorefrontConflictException.Code.QR_NOT_ISSUED);
        if(last.generation()!=expectedGeneration)
            throw new StorefrontConflictException(StorefrontConflictException.Code.STALE_QR_GENERATION);
        if(last.state()!=State.REVOKED)throw new IllegalStateException("QR_GENERATION_STATE_INCONSISTENT");
        return insert(tenant, offerId, user);
    }


    /** Explicit durable request-key API. The legacy no-key methods remain
     * for internal compatibility, but future adapters MUST use these variants.
     * A successful retry returns the original command-time result snapshot even
     * when the associated public reference has since been revoked. */
    @Transactional
    public Reference issueOrGet(VerifiedActor actor, UUID tenant, UUID offerId,
                                long expectedOfferVersion, String requestKey) {
        return executeRecorded(actor, tenant, offerId, "ISSUE",
                expectedOfferVersion, null, requestKey,
                () -> issueOrGet(actor, tenant, offerId, expectedOfferVersion));
    }

    @Deprecated
    @Transactional
    public Reference revoke(VerifiedActor actor, UUID tenant, UUID offerId,
                            long expectedQrVersion, String requestKey) {
        return revoke(actor,tenant,offerId,1,expectedQrVersion,requestKey);
    }

    @Transactional
    public Reference revoke(VerifiedActor actor, UUID tenant, UUID offerId,
                            int expectedGeneration,long expectedQrVersion,String requestKey) {
        if(expectedGeneration<1)throw new IllegalArgumentException("QR_REQUEST_INVALID");
        return executeRecorded(actor,tenant,offerId,"REVOKE",expectedQrVersion,expectedGeneration,requestKey,
            ()->revoke(actor,tenant,offerId,expectedGeneration,expectedQrVersion));
    }

    @Deprecated
    @Transactional
    public Reference reissue(VerifiedActor actor, UUID tenant, UUID offerId,
                             long expectedOfferVersion, String requestKey) {
        return reissue(actor,tenant,offerId,1,expectedOfferVersion,requestKey);
    }

    @Transactional
    public Reference reissue(VerifiedActor actor,UUID tenant,UUID offerId,
                             int expectedGeneration,long expectedOfferVersion,String requestKey){
        if(expectedGeneration<1)throw new IllegalArgumentException("QR_REQUEST_INVALID");
        return executeRecorded(actor,tenant,offerId,"REISSUE",expectedOfferVersion,expectedGeneration,requestKey,
            ()->reissue(actor,tenant,offerId,expectedGeneration,expectedOfferVersion));
    }

    private record Recorded(String hash, UUID offerId, UUID actorId,
                            String action, Reference reference) {}

    private Reference executeRecorded(VerifiedActor actor, UUID tenant, UUID offerId,
                                      String action, long expectedVersion,
                                      Integer expectedGeneration,String requestKey,
                                      java.util.function.Supplier<Reference> execute) {
        if (requestKey == null || !requestKey.matches("[A-Za-z0-9_-]{8,100}"))
            throw new IllegalArgumentException("QR_REQUEST_KEY_INVALID");
        if (offerId == null || expectedVersion < 0)
            throw new IllegalArgumentException("QR_REQUEST_INVALID");
        UUID user = admit(actor, tenant);
        String legacyFingerprint = fingerprint(tenant,user,offerId,action,expectedVersion,null);
        String fingerprint = fingerprint(tenant,user,offerId,action,expectedVersion,expectedGeneration);
        // An immutable receipt is safe to replay even when policy is on HOLD.
        // A new ISSUE/REISSUE must lock currency BEFORE storefront/offer.
        Recorded earlier = recorded(tenant, requestKey);
        if (earlier != null) {
            boolean sameFingerprint=fingerprint.equals(earlier.hash())
                || (legacyGenerationMatches(action,expectedGeneration,earlier.reference())
                    && legacyFingerprint.equals(earlier.hash()));
            if (!sameFingerprint
                    || !offerId.equals(earlier.offerId())
                    || !user.equals(earlier.actorId())
                    || !action.equals(earlier.action()))
                throw new StorefrontConflictException(StorefrontConflictException.Code.QR_IDEMPOTENCY_CONFLICT);
            return earlier.reference();
        }
        if ("ISSUE".equals(action) || "REISSUE".equals(action))
            lockCurrencyForIssue(tenant);
        lockStore(tenant);
        // Recheck after the seller-wide serialization lock, since a concurrent
        // issuer could have committed a receipt between the two reads.
        Recorded receipt = recorded(tenant, requestKey);
        if (receipt != null) {
            boolean sameFingerprint=fingerprint.equals(receipt.hash())
                || (legacyGenerationMatches(action,expectedGeneration,receipt.reference())
                    && legacyFingerprint.equals(receipt.hash()));
            if (!sameFingerprint
                    || !offerId.equals(receipt.offerId())
                    || !user.equals(receipt.actorId())
                    || !action.equals(receipt.action()))
                throw new StorefrontConflictException(StorefrontConflictException.Code.QR_IDEMPOTENCY_CONFLICT);
            return receipt.reference();
        }
        Reference result = execute.get();
        UUID refId = jdbc.queryForObject("""
                SELECT id FROM crm.store_offer_qr_ref
                WHERE tenant_id=? AND public_ref=?
                """, UUID.class, tenant, result.publicRef());
        if (refId == null) throw new IllegalStateException("QR_RECEIPT_SOURCE_MISSING");
        jdbc.update("""
                INSERT INTO crm.store_offer_qr_receipt
                  (tenant_id,request_key,offer_id,actor_id,action_code,request_sha256,
                   qr_ref_id,result_state,result_row_version,created_at)
                VALUES (?,?,?,?,?,?,?,?,?,?)
                """, tenant, requestKey, offerId, user, action, fingerprint, refId,
                result.state().name(), result.rowVersion(), Timestamp.from(Instant.now()));
        return result;
    }

    // A legacy reissue result identifies the successor of the expected generation.
    private static boolean legacyGenerationMatches(String action,Integer expected,Reference result){
        if(expected==null)return false;
        return ("REVOKE".equals(action)&&result.state()==State.REVOKED&&result.generation()==expected)
            ||("REISSUE".equals(action)&&result.state()==State.ACTIVE&&result.generation()==(long)expected+1);
    }

    private Recorded recorded(UUID tenant, String requestKey) {
        List<Recorded> matches = jdbc.query("""
                SELECT r.request_sha256,r.offer_id,r.actor_id,r.action_code,
                       q.public_ref,q.generation,r.result_state,
                       r.result_row_version,q.issued_at
                FROM crm.store_offer_qr_receipt r
                JOIN crm.store_offer_qr_ref q
                  ON q.tenant_id=r.tenant_id AND q.id=r.qr_ref_id
                WHERE r.tenant_id=? AND r.request_key=?
                """, (rs,n) -> new Recorded(rs.getString(1),
                rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
                rs.getString(4), new Reference(rs.getObject(2, UUID.class),
                rs.getString(5), rs.getInt(6), State.valueOf(rs.getString(7)),
                rs.getLong(8), rs.getTimestamp(9).toInstant())), tenant, requestKey);
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private static String fingerprint(UUID tenant, UUID actor, UUID offer,
                                      String action, long version,Integer generation) {
        String canonical = (generation==null?"RM/PRODUCT_OFFER/QR-R1B|":"RM/PRODUCT_OFFER/QR-R1C|")
                + tenant + "|" + actor + "|" + offer + "|" + action + "|" + version
                + (generation==null?"":"|"+generation);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private Reference insert(UUID tenant, UUID offerId, UUID actor) {
        Integer last = jdbc.queryForObject("""
                SELECT COALESCE(MAX(generation),0)
                FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=?
                """, Integer.class, tenant, offerId);
        int generation = Math.incrementExact(last == null ? 0 : last);
        byte[] bytes = new byte[24]; // 192 bits of unpredictable public reference.
        RANDOM.nextBytes(bytes);
        String ref = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        // PostgreSQL TIMESTAMPTZ stores microseconds; the first result must be
        // byte-for-byte identical to an idempotent DB-backed replay.
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        jdbc.update("""
                INSERT INTO crm.store_offer_qr_ref
                  (tenant_id,id,offer_id,active_offer_id,public_ref,generation,
                   state,row_version,issued_at,issued_by)
                VALUES (?,?,?,?,?,?,'ACTIVE',0,?,?)
                """, tenant, UUID.randomUUID(), offerId, offerId, ref, generation,
                Timestamp.from(now), actor);
        audit(tenant, actor, offerId, "PRODUCT_QR_ISSUED");
        return new Reference(offerId, ref, generation, State.ACTIVE, 0L, now);
    }

    private UUID admit(VerifiedActor actor, UUID tenant) {
        if (actor == null || tenant == null)
            throw new SecurityException("Verified seller and tenant required");
        authorization.requireForCommand(actor.userId(), tenant,
                DomainPermission.STOREFRONT_OFFER_MANAGE);
        return actor.userId();
    }

    private void lockCurrencyForIssue(UUID tenant) {
        if (currencyAdmission != null) currencyAdmission.lockKzMarket(tenant);
    }

    private String lockStore(UUID tenant) {
        String state = jdbc.query("""
                SELECT state FROM crm.store_front WHERE tenant_id=? FOR UPDATE
                """, rs -> rs.next() ? rs.getString(1) : null, tenant);
        if (state == null) throw new StorefrontNotFoundException(StorefrontNotFoundException.Code.RESOURCE_NOT_FOUND,"Storefront not found");
        return state;
    }

    private OfferState lockOffer(UUID tenant, UUID offer) {
        if (offer == null) throw new IllegalArgumentException("Offer required");
        OfferState row = jdbc.query("""
                SELECT row_version,state,catalog_item_id,currency
                FROM crm.store_offer WHERE tenant_id=? AND id=? FOR UPDATE
                """, rs -> rs.next()
                ? new OfferState(rs.getLong(1), rs.getString(2),
                        rs.getObject(3, UUID.class),rs.getString(4)) : null, tenant, offer);
        if (row == null) throw new StorefrontNotFoundException(StorefrontNotFoundException.Code.RESOURCE_NOT_FOUND,"Offer not found in tenant");
        return row;
    }

    private void requirePublished(String storeState, OfferState offer, UUID tenant) {
        if (currencyAdmission != null) currencyAdmission.assertKzt(offer.currency());
        if (!"PUBLISHED".equals(storeState) || !"PUBLISHED".equals(offer.state())
                || offer.catalogItemId() == null)
            throw new StorefrontConflictException(StorefrontConflictException.Code.QR_OFFER_NOT_PUBLISHED);
        String product = jdbc.query("""
                SELECT kind || ':' || state FROM crm.cat_item
                WHERE tenant_id=? AND id=? FOR UPDATE
                """, rs -> rs.next() ? rs.getString(1) : null,
                tenant, offer.catalogItemId());
        if (!"PRODUCT:PUBLISHED".equals(product)&&!"SERVICE:PUBLISHED".equals(product))
            throw new StorefrontConflictException(StorefrontConflictException.Code.QR_PRODUCT_NOT_PUBLISHED);
    }

    private Reference latest(UUID tenant,UUID offerId){
        return jdbc.query("""
            SELECT public_ref,generation,state,row_version,issued_at
            FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=?
            ORDER BY generation DESC LIMIT 1
            """,rs->rs.next()?new Reference(offerId,rs.getString(1),rs.getInt(2),
                State.valueOf(rs.getString(3)),rs.getLong(4),rs.getTimestamp(5).toInstant()):null,tenant,offerId);
    }

    private Reference active(UUID tenant, UUID offerId) {
        List<Reference> refs = jdbc.query("""
                SELECT public_ref,generation,state,row_version,issued_at
                FROM crm.store_offer_qr_ref
                WHERE tenant_id=? AND active_offer_id=? AND state='ACTIVE'
                """, (rs,n) -> new Reference(offerId,rs.getString(1),rs.getInt(2),
                State.valueOf(rs.getString(3)),rs.getLong(4),
                rs.getTimestamp(5).toInstant()), tenant, offerId);
        return refs.isEmpty() ? null : refs.getFirst();
    }

    private void audit(UUID tenant, UUID actor, UUID offerId, String action) {
        jdbc.update("""
                INSERT INTO crm.audit_event
                  (tenant_id,id,actor_user_id,entity_id,action_code,occurred_at)
                VALUES (?,?,?,?,?,?)
                """, tenant, UUID.randomUUID(), actor, offerId, action,
                Timestamp.from(Instant.now()));
    }
}
