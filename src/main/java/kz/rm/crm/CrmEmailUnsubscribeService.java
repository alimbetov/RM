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
        String mailbox=mailbox(scope.tenant(),scope.contact());
        if(mailbox==null || !MessageDigest.isEqual(
                scope.mailboxMac().getBytes(StandardCharsets.US_ASCII),
                mailboxMac(secret,mailbox).getBytes(StandardCharsets.US_ASCII)))return false;
        Boolean latest=jdbc.query("""
            SELECT granted FROM crm.email_consent_event
            WHERE tenant_id=? AND contact_id=? AND purpose=?
            ORDER BY occurred_at DESC,id DESC LIMIT 1
            """,rs->rs.next()?rs.getBoolean(1):null,scope.tenant(),scope.contact(),scope.purpose());
        if(Boolean.FALSE.equals(latest))return true;
        jdbc.update("""
            INSERT INTO crm.email_consent_event
            (tenant_id,id,contact_id,granted,purpose,policy_version,source,occurred_at)
            VALUES (?,?,?,FALSE,?,'RM-UNSUBSCRIBE-V1','RECIPIENT_UNSUBSCRIBE',?)
            """,scope.tenant(),UUID.randomUUID(),scope.contact(),scope.purpose(),
            customers.nextConsentTime(scope.tenant(),scope.contact(),scope.purpose()));
        return true;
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
