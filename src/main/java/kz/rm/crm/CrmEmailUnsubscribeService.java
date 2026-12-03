package kz.rm.crm;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import kz.rm.security.kms.CryptoContext;
import kz.rm.security.kms.EncryptedValueCodec;
import kz.rm.security.kms.TenantCryptoPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/** Recipient capability, never a general CRM principal. Only negative consent. */
@Service
public class CrmEmailUnsubscribeService {
    public enum Category { MARKETING, COMMERCIAL_OFFER, COMPANY_NEWS, PRODUCT_UPDATES }
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final TenantCryptoPort crypto;
    private final CrmCustomerService customers;
    private final SecureRandom random=new SecureRandom();

    public CrmEmailUnsubscribeService(JdbcTemplate jdbc,TenantAuthorization authorization,
            TenantCryptoPort crypto,CrmCustomerService customers){
        this.jdbc=jdbc;this.authorization=authorization;this.crypto=crypto;this.customers=customers;
    }

    /** Internal issuance only. Never expose a public token-mint endpoint.
     * A token is valid for the exact mailbox, contact, tenant and category.
     */
    @Transactional
    public String issue(VerifiedActor actor,UUID tenant,UUID contact,Category category){
        if(actor==null || tenant==null || contact==null || category==null)
            throw new IllegalArgumentException("Unsubscribe scope required");
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.CRM_WRITE);
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.CRM_PII_READ);
        customers.lockConsentContact(tenant,contact,true);
        String mailbox=mailbox(tenant,contact);
        if(mailbox==null || mailbox.isBlank())throw new IllegalArgumentException("Contact email required");
        byte[] secret=new byte[32];random.nextBytes(secret);
        String token=Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        jdbc.update("""
            INSERT INTO crm.email_unsubscribe_token
            (token_hash,tenant_id,contact_id,purpose,mailbox_mac,created_at)
            VALUES (?,?,?,?,?,?)
            """,digest(secret),tenant,contact,category.name(),mailboxMac(secret,mailbox),
            Timestamp.from(Instant.now()));
        return token;
    }

    /** Separate link for the preference centre, never issued through a public API. */
    @Transactional
    public String issuePreferences(VerifiedActor actor,UUID tenant,UUID contact){
        if(actor==null || tenant==null || contact==null)
            throw new IllegalArgumentException("Preference scope required");
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.CRM_WRITE);
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.CRM_PII_READ);
        customers.lockConsentContact(tenant,contact,true);
        String mailbox=mailbox(tenant,contact);
        if(mailbox==null || mailbox.isBlank())throw new IllegalArgumentException("Contact email required");
        byte[] secret=new byte[32];random.nextBytes(secret);
        jdbc.update("""
            INSERT INTO crm.email_preference_token
            (token_hash,tenant_id,contact_id,mailbox_mac,created_at)
            VALUES (?,?,?,?,?)
            """,digest(secret),tenant,contact,mailboxMac(secret,mailbox),Timestamp.from(Instant.now()));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
    }

    public record Preference(Category category,boolean granted) {}

    /** Historical consent state only, not authorization to dispatch a message.
     * Null denotes an invalid capability. No personal or tenant identifiers.
     */
    @Transactional
    public java.util.List<Preference> preferences(String token){
        Scope scope=preferenceScope(token);
        if(scope==null)return null;
        var result=new java.util.ArrayList<Preference>();
        for(Category category:Category.values()){
            result.add(new Preference(category,Boolean.TRUE.equals(latest(scope.tenant(),scope.contact(),category.name()))));
        }
        return java.util.List.copyOf(result);
    }

    @Transactional
    public boolean revokePreferences(String token,java.util.Set<Category> categories){
        if(categories==null || categories.isEmpty() || categories.size()>Category.values().length)
            throw new IllegalArgumentException("Categories required");
        var selected=java.util.EnumSet.copyOf(categories);
        Scope scope=preferenceScope(token);
        if(scope==null)return false;
        for(Category category:selected)revoke(scope.tenant(),scope.contact(),category.name());
        return true;
    }

    @Transactional
    public boolean unsubscribeAll(String token){
        return revokePreferences(token,java.util.EnumSet.allOf(Category.class));
    }

    /** Admission probe, not a delivery guarantee. Caller must recheck at handoff.
     * Actor may not use this API to read the mailbox. No grant is inferred.
     */
    @Transactional
    public boolean isEligible(VerifiedActor actor,UUID tenant,UUID contact,Category category,String expectedMailbox){
        if(actor==null || tenant==null || contact==null || category==null
                || expectedMailbox==null || expectedMailbox.isBlank())return false;
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.CRM_READ);
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.CRM_PII_READ);
        customers.lockConsentContact(tenant,contact,false);
        Boolean active=jdbc.query("""
            SELECT c.status,u.status FROM crm.contact c
            JOIN crm.customer u ON u.tenant_id=c.tenant_id AND u.id=c.customer_id
            WHERE c.tenant_id=? AND c.id=?
            """,rs->rs.next() && "ACTIVE".equals(rs.getString(1)) && "ACTIVE".equals(rs.getString(2)),tenant,contact);
        return Boolean.TRUE.equals(active) && expectedMailbox.equals(mailbox(tenant,contact))
                && Boolean.TRUE.equals(latest(tenant,contact,category.name()));
    }

    private Scope preferenceScope(String token){
        byte[] secret=decode(token);
        if(secret==null)return null;
        Scope scope=jdbc.query("""
            SELECT tenant_id,contact_id,mailbox_mac
            FROM crm.email_preference_token WHERE token_hash=?
            """,rs->rs.next()?new Scope(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),null,
                    rs.getString(3)):null,digest(secret));
        if(scope==null)return null;
        customers.lockConsentContact(scope.tenant(),scope.contact(),false);
        return matchesMailbox(scope,secret)?scope:null;
    }

    private boolean matchesMailbox(Scope scope,byte[] secret){
        String mailbox=mailbox(scope.tenant(),scope.contact());
        return mailbox!=null && MessageDigest.isEqual(
                scope.mailboxMac().getBytes(StandardCharsets.US_ASCII),
                mailboxMac(secret,mailbox).getBytes(StandardCharsets.US_ASCII));
    }

    private record Scope(UUID tenant,UUID contact,String purpose,String mailboxMac) {}

    /** Repeated requests are no-ops if already revoked. An old link can
     * revoke again after a separately authorized new grant for the same mailbox.
     * No client-supplied tenant, contact, purpose or granted flag is accepted.
     */
    @Transactional
    public boolean unsubscribe(String token){
        byte[] secret=decode(token);
        if(secret==null)return false;
        Scope scope=jdbc.query("""
            SELECT tenant_id,contact_id,purpose,mailbox_mac
            FROM crm.email_unsubscribe_token WHERE token_hash=?
            """,rs->rs.next()?new Scope(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                rs.getString(3),rs.getString(4)):null,digest(secret));
        if(scope==null)return false;
        customers.lockConsentContact(scope.tenant(),scope.contact(),false);
        if(!matchesMailbox(scope,secret))return false;
        revoke(scope.tenant(),scope.contact(),scope.purpose());
        return true;
    }

    private Boolean latest(UUID tenant,UUID contact,String purpose){
        return jdbc.query("""
            SELECT granted FROM crm.email_consent_event
            WHERE tenant_id=? AND contact_id=? AND purpose=?
            ORDER BY occurred_at DESC,id DESC LIMIT 1
            """,rs->rs.next()?rs.getBoolean(1):null,tenant,contact,purpose);
    }

    private void revoke(UUID tenant,UUID contact,String purpose){
        if(Boolean.FALSE.equals(latest(tenant,contact,purpose)))return;
        jdbc.update("""
            INSERT INTO crm.email_consent_event
            (tenant_id,id,contact_id,granted,purpose,policy_version,source,occurred_at)
            VALUES (?,?,?,FALSE,?,'RM-UNSUBSCRIBE-V1','RECIPIENT_UNSUBSCRIBE',?)
            """,tenant,UUID.randomUUID(),contact,purpose,
            customers.nextConsentTime(tenant,contact,purpose));
    }

    private String mailbox(UUID tenant,UUID contact){
        byte[] envelope=jdbc.query("""
            SELECT email_envelope FROM crm_pii.contact_secret WHERE tenant_id=? AND contact_id=?
            """,rs->rs.next()?rs.getBytes(1):null,tenant,contact);
        return envelope==null?null:crypto.decrypt(new CryptoContext(tenant,"crm_contact",contact,"email"),
                EncryptedValueCodec.decode(envelope));
    }
    private static byte[] decode(String token){
        if(token==null || !token.matches("[A-Za-z0-9_-]{43}"))return null;
        try{
            byte[] bytes=Base64.getUrlDecoder().decode(token);
            return bytes.length==32 && Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(token)
                ?bytes:null;
        }catch(IllegalArgumentException invalid){return null;}
    }
    private static String digest(byte[] secret){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(secret));}
        catch(GeneralSecurityException ex){throw new IllegalStateException("Unsubscribe digest unavailable",ex);}
    }
    private static String mailboxMac(byte[] secret,String mailbox){
        try{
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret,"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(("rm:unsubscribe:mailbox:v1:"+mailbox)
                    .getBytes(StandardCharsets.UTF_8)));
        }catch(GeneralSecurityException ex){throw new IllegalStateException("Unsubscribe mailbox verification unavailable",ex);}
    }
}
