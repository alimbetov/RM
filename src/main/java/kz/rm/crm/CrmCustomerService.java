package kz.rm.crm;

import kz.rm.validation.RmValidationRules;

import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.DomainPermission;
import kz.rm.security.kms.CryptoContext;
import kz.rm.security.kms.EncryptedValueCodec;
import kz.rm.security.kms.TenantCryptoPort;
import kz.rm.security.kms.TenantKeyService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * CRM-R1A application boundary. Do not expose a controller accepting arbitrary actor IDs:
 * a future REST adapter MUST derive userId from an authenticated and verified principal.
 */
@Service
public class CrmCustomerService {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final TenantCryptoPort crypto;
    private final TenantKeyService keys;
    private final CrmHistoryService history;

    public CrmCustomerService(JdbcTemplate jdbc, TenantAuthorization authorization,
                              TenantCryptoPort crypto, TenantKeyService keys, CrmHistoryService history) {
        this.jdbc=jdbc; this.authorization=authorization;
        this.crypto=crypto; this.keys=keys; this.history=history;
    }

    public record Customer(UUID tenantId, UUID id, String type, String name, String regionZoneId,
                           String katoCode, String status, long rowVersion, UUID primaryCategoryId) {}
    public record Contact(UUID tenantId, UUID id, UUID customerId, String name,
                          String email, String phone, String status, long rowVersion, boolean primary) {}

    @Transactional
    Customer createPerson(UUID actorId, UUID tenantId, String fullName, String katoCode) {
        requireOrganizationMember(actorId, tenantId, true);
        RmValidationRules.requireName(fullName);
        String zone = zone(katoCode);
        UUID id=UUID.randomUUID();
        // Keys are provisioned separately; never auto-generate a new unrelated DEK here.
        keys.active(tenantId);
        byte[] secret=EncryptedValueCodec.encode(crypto.encrypt(
                new CryptoContext(tenantId,"crm_customer",id,"name"),fullName));
        jdbc.update("""
            INSERT INTO crm.customer(tenant_id,id,customer_type,organization_label,region_zone_id,kato_code,status,created_at)
            VALUES (?,?,'PERSON',NULL,?,?,'ACTIVE',?)
            """,tenantId,id,zone,katoCode,Timestamp.from(Instant.now()));
        jdbc.update("INSERT INTO crm_pii.customer_secret(tenant_id,customer_id,name_envelope) VALUES (?,?,?)",
                tenantId,id,secret);
        return new Customer(tenantId,id,"PERSON",fullName,zone,katoCode,"ACTIVE",0,null);
    }

    @Transactional
    Customer createCompany(UUID actorId, UUID tenantId, String name, String katoCode) {
        requireOrganizationMember(actorId, tenantId, true);
        RmValidationRules.requireName(name);
        String zone=zone(katoCode);
        UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO crm.customer(tenant_id,id,customer_type,organization_label,region_zone_id,kato_code,status,created_at)
            VALUES (?,?,'COMPANY',?, ?,?,'ACTIVE',?)
            """,tenantId,id,name,zone,katoCode,Timestamp.from(Instant.now()));
        return new Customer(tenantId,id,"COMPANY",name,zone,katoCode,"ACTIVE",0,null);
    }

    @Transactional
    Customer getCustomer(UUID actorId, UUID tenantId, UUID id) {
        requireOrganizationMember(actorId,tenantId,false);
        return jdbc.query("""
            SELECT c.customer_type,c.organization_label,c.region_zone_id,c.kato_code,
                   c.status,c.row_version,c.primary_category_id,s.name_envelope
            FROM crm.customer c LEFT JOIN crm_pii.customer_secret s
              ON s.tenant_id=c.tenant_id AND s.customer_id=c.id
            WHERE c.tenant_id=? AND c.id=? AND c.status='ACTIVE'
            """,rs->{
                if (!rs.next()) throw new CrmNotFoundException(CrmNotFoundException.Code.CUSTOMER_NOT_FOUND,"Customer not found in tenant");
                String type=rs.getString(1);
                String name=rs.getString(2);
                String zone=rs.getString(3);
                if ("PERSON".equals(type)) {
                    authorization.requireForCommand(actorId,tenantId,DomainPermission.CRM_PII_READ);
                    byte[] envelope=rs.getBytes(8);
                    if(envelope==null)throw new IllegalStateException("Customer secret missing");
                    name=crypto.decrypt(new CryptoContext(tenantId,"crm_customer",id,"name"),
                            EncryptedValueCodec.decode(envelope));
                }
                return new Customer(tenantId,id,type,name,zone,rs.getString(4),rs.getString(5),rs.getLong(6),rs.getObject(7,UUID.class));
            },tenantId,id);
    }

    @Transactional
    Contact addContact(UUID actorId, UUID tenantId, UUID customerId,
                              String name, String email, String phone) {
        requireOrganizationMember(actorId,tenantId,true);
        RmValidationRules.requireContactFields(name,email,phone);
        // Ensures same-tenant and existing active customer before inserting a contact.
        // Consistent lock order: customer before contact; archive takes the same customer lock.
        var statuses=jdbc.query("""
            SELECT status FROM crm.customer WHERE tenant_id=? AND id=? FOR UPDATE
            """,(rs,n)->rs.getString(1),tenantId,customerId);
        if(statuses.isEmpty() || !"ACTIVE".equals(statuses.getFirst()))
            throw new CrmNotFoundException(CrmNotFoundException.Code.CUSTOMER_NOT_FOUND,"Customer not found in tenant");
        keys.active(tenantId);
        UUID id=UUID.randomUUID();
        byte[] nameCipher=seal(tenantId,id,"name",name);
        byte[] emailCipher=email==null?null:seal(tenantId,id,"email",email);
        byte[] phoneCipher=phone==null?null:seal(tenantId,id,"phone",phone);
        jdbc.update("""
            INSERT INTO crm.contact(tenant_id,id,customer_id,is_primary,status,created_at)
            VALUES (?,?,?,FALSE,'ACTIVE',?)
            """,tenantId,id,customerId,Timestamp.from(Instant.now()));
        jdbc.update("""
            INSERT INTO crm_pii.contact_secret(tenant_id,contact_id,name_envelope,email_envelope,phone_envelope)
            VALUES (?,?,?,?,?)
            """,tenantId,id,nameCipher,emailCipher,phoneCipher);
        history.contact(tenantId,id,customerId,actorId,"CREATED",null,0);
        return new Contact(tenantId,id,customerId,name,email,phone,"ACTIVE",0,false);
    }

    @Transactional
    Contact getContact(UUID actorId, UUID tenantId, UUID contactId) {
        authorization.requireForCommand(actorId,tenantId,DomainPermission.CRM_PII_READ);
        return jdbc.query("""
            SELECT c.customer_id,s.name_envelope,s.email_envelope,s.phone_envelope,c.status,c.row_version,c.is_primary
              FROM crm.contact c JOIN crm_pii.contact_secret s
                ON c.tenant_id=s.tenant_id AND c.id=s.contact_id
                JOIN crm.customer u ON u.tenant_id=c.tenant_id AND u.id=c.customer_id
             WHERE c.tenant_id=? AND c.id=? AND c.status='ACTIVE' AND u.status='ACTIVE'
            """,rs->{
                if(!rs.next()) throw new CrmNotFoundException(CrmNotFoundException.Code.CONTACT_NOT_FOUND,"Contact not found in tenant");
                UUID customerId=rs.getObject(1,UUID.class);
                return new Contact(tenantId,contactId,customerId,
                        open(tenantId,contactId,"name",rs.getBytes(2)),
                        open(tenantId,contactId,"email",rs.getBytes(3)),
                        open(tenantId,contactId,"phone",rs.getBytes(4)),rs.getString(5),rs.getLong(6),rs.getBoolean(7));
            },tenantId,contactId);
    }

    /**
     * Internal seller order contact admission. No IAM identity is asserted by a
     * CRM contact or address. For an independent preflight, release this
     * transaction before acquiring IAM email stripes and checkout locks.
     * A future checkout must repeat this admission after its exclusive
     * workspace fence; never upgrade this method's workspace SHARE lock.
     */
    @Transactional
    Contact manualOrderContact(UUID actorId,UUID tenantId,UUID customerId,UUID contactId) {
        authorization.requireForCommand(actorId,tenantId,DomainPermission.SALES_ORDER_CREATE);
        authorization.requireForCommand(actorId,tenantId,DomainPermission.CRM_PII_READ);
        if(customerId==null||contactId==null)throw new IllegalArgumentException("Customer and contact required");
        String customerState=jdbc.query("""
            SELECT status FROM crm.customer WHERE tenant_id=? AND id=? FOR UPDATE
            """,rs->rs.next()?rs.getString(1):null,tenantId,customerId);
        if(!"ACTIVE".equals(customerState))
            throw new CrmNotFoundException(CrmNotFoundException.Code.CUSTOMER_NOT_FOUND,"Customer not found in tenant");
        String contactState=jdbc.query("""
            SELECT status FROM crm.contact WHERE tenant_id=? AND customer_id=? AND id=? FOR UPDATE
            """,rs->rs.next()?rs.getString(1):null,tenantId,customerId,contactId);
        if(!"ACTIVE".equals(contactState))
            throw new CrmNotFoundException(CrmNotFoundException.Code.CONTACT_NOT_FOUND,"Contact not found in tenant");
        Contact contact=getContact(actorId,tenantId,contactId);
        if(!customerId.equals(contact.customerId())||contact.email()==null||contact.email().isBlank())
            throw new IllegalArgumentException("Active customer email contact required");
        return contact;
    }

    /**
     * Append-only consent evidence. Never assume creating a contact implies marketing consent.
     * Campaign dispatch still needs a fresh, locked eligibility check and an outbox.
     */
    @Transactional
    UUID recordEmailConsent(UUID actorId, UUID tenantId, UUID contactId,
                                   boolean granted, String purpose,String policyVersion,String source) {
        requireOrganizationMember(actorId,tenantId,true);
        if(purpose==null||purpose.isBlank()||policyVersion==null||policyVersion.isBlank()
                ||source==null||source.isBlank()) throw new IllegalArgumentException("Consent evidence required");
        lockConsentContact(tenantId,contactId);
        UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO crm.email_consent_event
            (tenant_id,id,contact_id,granted,purpose,policy_version,source,occurred_at)
            VALUES (?,?,?,?,?,?,?,?)
            """,tenantId,id,contactId,granted,purpose,policyVersion,source,nextConsentTime(tenantId,contactId,purpose));
        return id;
    }

    /**
     * Keyed consent command. Authorization happens before replay evaluation;
     * the original immutable event ID is returned only for an identical request.
     * Stripe locks serialize the unique tenant/request key across transactions.
     */
    @Transactional
    UUID recordEmailConsentOnce(UUID actorId, UUID tenantId, UUID contactId,
                                boolean granted, String purpose, String policyVersion,
                                String source, String requestKey) {
        requireOrganizationMember(actorId,tenantId,true);
        if(tenantId==null || contactId==null || requestKey==null
                || !requestKey.matches(RmValidationRules.REQUEST_KEY)
                || purpose==null || purpose.isBlank() || purpose.length()>RmValidationRules.CONSENT_PURPOSE_MAX
                || policyVersion==null || policyVersion.isBlank() || policyVersion.length()>RmValidationRules.CONSENT_POLICY_MAX
                || source==null || source.isBlank() || source.length()>RmValidationRules.CONSENT_SOURCE_MAX)
            throw new IllegalArgumentException("Consent request fields required");
        final int stripe;
        try {
            byte[] hash=MessageDigest.getInstance("SHA-256")
                    .digest((tenantId+":"+requestKey).getBytes(StandardCharsets.UTF_8));
            stripe=Math.floorMod(Arrays.hashCode(hash),64);
        } catch(Exception ex) {
            throw new IllegalStateException("Cannot hash consent request key",ex);
        }
        jdbc.queryForObject("SELECT bucket FROM crm.consent_request_lock WHERE bucket=? FOR UPDATE",
                Integer.class,stripe);
        var existing=jdbc.query("""
                SELECT id,contact_id,granted,purpose,policy_version,source
                FROM crm.email_consent_event
                WHERE tenant_id=? AND request_key=?
                """,(rs,n)->new ConsentReplay(rs.getObject(1,UUID.class),
                    rs.getObject(2,UUID.class),rs.getBoolean(3),rs.getString(4),
                    rs.getString(5),rs.getString(6)),tenantId,requestKey);
        if(!existing.isEmpty()) {
            var previous=existing.getFirst();
            if(!previous.contactId().equals(contactId) || previous.granted()!=granted
                    || !previous.purpose().equals(purpose)
                    || !previous.policyVersion().equals(policyVersion)
                    || !previous.source().equals(source))
                throw new IllegalArgumentException("Consent idempotency key reused with different payload");
            return previous.id();
        }
        lockConsentContact(tenantId,contactId);
        UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO crm.email_consent_event
            (tenant_id,id,contact_id,granted,purpose,policy_version,source,occurred_at,request_key)
            VALUES (?,?,?,?,?,?,?,?,?)
            """,tenantId,id,contactId,granted,purpose,policyVersion,source,
                nextConsentTime(tenantId,contactId,purpose),requestKey);
        return id;
    }

    /** Same parent -> contact row fence as archive/restore/update.
     * A keyed command holds its request stripe before these locks; a prior
     * exact replay is historical evidence, not a new consent or eligibility.
     */
    private void lockConsentContact(UUID tenant,UUID contact) {
        lockConsentContact(tenant,contact,true);
    }

    // Package-private capability boundary. Caller owns a writable transaction.
    // A recipient may revoke even while the parent/contact is archived.
    void lockConsentContact(UUID tenant,UUID contact,boolean requireActive) {
        UUID customer=jdbc.query("""
            SELECT customer_id FROM crm.contact WHERE tenant_id=? AND id=?
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,contact);
        if(customer==null) throw consentContactNotFound();
        String parent=jdbc.query("""
            SELECT status FROM crm.customer WHERE tenant_id=? AND id=? FOR UPDATE
            """,rs->rs.next()?rs.getString(1):null,tenant,customer);
        if(parent==null || (requireActive && !"ACTIVE".equals(parent))) throw consentContactNotFound();
        String state=jdbc.query("""
            SELECT status FROM crm.contact
            WHERE tenant_id=? AND id=? AND customer_id=? FOR UPDATE
            """,rs->rs.next()?rs.getString(1):null,tenant,contact,customer);
        if(state==null || (requireActive && !"ACTIVE".equals(state))) throw consentContactNotFound();
    }

    private static CrmNotFoundException consentContactNotFound(){
        return new CrmNotFoundException(CrmNotFoundException.Code.CONTACT_NOT_FOUND,
                "Contact not found in tenant");
    }

    // Row locks serialize consent writes. Ensure deterministic event order even
    // across nodes with clock skew or timestamps rounded to database precision.
    Timestamp nextConsentTime(UUID tenant,UUID contact,String purpose) {
        Timestamp prior=jdbc.queryForObject("""
            SELECT MAX(occurred_at) FROM crm.email_consent_event
            WHERE tenant_id=? AND contact_id=? AND purpose=?
            """,Timestamp.class,tenant,contact,purpose);
        Instant now=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if(prior!=null && !now.isAfter(prior.toInstant()))
            now=prior.toInstant().plusNanos(1000);
        return Timestamp.from(now);
    }

    private record ConsentReplay(UUID id,UUID contactId,boolean granted,String purpose,
                                 String policyVersion,String source) {}

    @Transactional
    boolean hasEmailConsent(UUID actorId, UUID tenantId, UUID contactId, String purpose) {
        requireOrganizationMember(actorId,tenantId,false);
        // A historical consent event does not authorize communication to an
        // archived contact or customer. Read eligibility under tenant-scoped
        // active-parent and active-contact constraints, not from event alone.
        return Boolean.TRUE.equals(jdbc.query("""
            SELECT e.granted FROM crm.email_consent_event e
            JOIN crm.contact c
              ON c.tenant_id=e.tenant_id AND c.id=e.contact_id
            JOIN crm.customer u
              ON u.tenant_id=c.tenant_id AND u.id=c.customer_id
            WHERE e.tenant_id=? AND e.contact_id=? AND e.purpose=?
              AND c.status='ACTIVE' AND u.status='ACTIVE'
            ORDER BY e.occurred_at DESC,e.id DESC LIMIT 1
            """,rs->rs.next() && rs.getBoolean(1),tenantId,contactId,purpose));
    }


    /** Versioned company metadata change; validates the KATO dictionary and never edits PERSON secrets. */
    @Transactional
    Customer updateCompany(UUID actorId, UUID tenantId, UUID customerId, String newName,
                           String katoCode, long expectedVersion) {
        requireOrganizationMember(actorId,tenantId,true);
        RmValidationRules.requireName(newName);
        String zone=zone(katoCode);
        int n=jdbc.update("""
          UPDATE crm.customer SET organization_label=?, kato_code=?,region_zone_id=?,
              row_version=row_version+1
          WHERE tenant_id=? AND id=? AND customer_type='COMPANY' AND status='ACTIVE'
             AND row_version=?
          """,newName.strip(),katoCode,zone,tenantId,customerId,expectedVersion);
        if(n!=1) throw new CrmConflictException(CrmConflictException.Code.CUSTOMER_STATE_OR_VERSION_CONFLICT,"Customer not found, archived or stale");
        history.customer(tenantId,customerId,actorId,"METADATA_UPDATED",expectedVersion,expectedVersion+1);
        return changedCustomer(tenantId,customerId,"COMPANY",newName.strip(),zone,katoCode,expectedVersion+1);
    }

    /** Re-encrypt same stable AAD identity and change metadata atomically. No plaintext audit payloads. */
    @Transactional
    Customer updatePerson(UUID actorId, UUID tenantId, UUID customerId, String fullName,
                          String katoCode, long expectedVersion) {
        requireOrganizationMember(actorId,tenantId,true);
        RmValidationRules.requireName(fullName);
        String zone=zone(katoCode);
        keys.active(tenantId);
        byte[] envelope=EncryptedValueCodec.encode(crypto.encrypt(
            new CryptoContext(tenantId,"crm_customer",customerId,"name"),fullName.strip()));
        int n=jdbc.update("""
          UPDATE crm.customer SET kato_code=?,region_zone_id=?,row_version=row_version+1
          WHERE tenant_id=? AND id=? AND customer_type='PERSON' AND status='ACTIVE'
            AND row_version=?
          """,katoCode,zone,tenantId,customerId,expectedVersion);
        if(n!=1) throw new CrmConflictException(CrmConflictException.Code.CUSTOMER_STATE_OR_VERSION_CONFLICT,"Customer not found, archived or stale");
        int changed=jdbc.update("""
          UPDATE crm_pii.customer_secret SET name_envelope=?,row_version=row_version+1
          WHERE tenant_id=? AND customer_id=?
          """,envelope,tenantId,customerId);
        if(changed!=1) throw new IllegalStateException("Customer secret missing");
        history.customer(tenantId,customerId,actorId,"NAME_UPDATED",expectedVersion,expectedVersion+1);
        return changedCustomer(tenantId,customerId,"PERSON",fullName.strip(),zone,katoCode,expectedVersion+1);
    }

    /** Called only after successful CAS, while the customer row is locked. */
    private Customer changedCustomer(UUID tenant,UUID id,String type,String name,String zone,
                                     String kato,long version){
        UUID category=jdbc.queryForObject("""
            SELECT primary_category_id FROM crm.customer WHERE tenant_id=? AND id=?
            """,UUID.class,tenant,id);
        return new Customer(tenant,id,type,name,zone,kato,"ACTIVE",version,category);
    }

    /** Soft archive retains contacts, consent, contracts and historic evidence. */
    @Transactional
    void archiveCustomer(UUID actorId, UUID tenantId, UUID customerId, long expectedVersion) {
        requireOrganizationMember(actorId,tenantId,true);
        // Serialize archiving with contract creation on the same customer row.
        Integer locked=jdbc.query("""
          SELECT 1 FROM crm.customer WHERE tenant_id=? AND id=? FOR UPDATE
          """,rs->rs.next()?rs.getInt(1):null,tenantId,customerId);
        if(locked==null) throw new CrmNotFoundException(CrmNotFoundException.Code.CUSTOMER_NOT_FOUND,"Customer not found");
        Integer activeContracts=jdbc.queryForObject("""
          SELECT count(*) FROM crm.customer_contract
          WHERE tenant_id=? AND customer_id=? AND status='ACTIVE'
          """,Integer.class,tenantId,customerId);
        if(activeContracts!=null && activeContracts>0)
            throw new CrmConflictException(CrmConflictException.Code.CUSTOMER_ACTIVE_CONTRACTS,"Customer has active contracts");
        int n=jdbc.update("""
          UPDATE crm.customer SET status='ARCHIVED',row_version=row_version+1
          WHERE tenant_id=? AND id=? AND status='ACTIVE' AND row_version=?
          """,tenantId,customerId,expectedVersion);
        if(n!=1) throw new CrmConflictException(CrmConflictException.Code.CUSTOMER_STATE_OR_VERSION_CONFLICT,"Customer not found, archived or stale");
        history.customer(tenantId,customerId,actorId,"ARCHIVED",expectedVersion,expectedVersion+1);
    }


    /** Complete contact PII replacement, keeping original stable per-contact AAD. */
    @Transactional
    Contact updateContact(UUID actor, UUID tenant, UUID id, String name, String email,
                          String phone, long expectedVersion) {
        requireOrganizationMember(actor,tenant,true);
        RmValidationRules.requireContactFields(name,email,phone);
        keys.active(tenant);
        var trimmedName=name.strip();
        var nameCipher=seal(tenant,id,"name",trimmedName);
        var emailCipher=email==null?null:seal(tenant,id,"email",email);
        var phoneCipher=phone==null?null:seal(tenant,id,"phone",phone);
        UUID customer=lockActiveContact(tenant,id,"ACTIVE",expectedVersion);
        // Compare the actual mailbox, not randomized ciphertext. This read
        // and all consent writers are fenced by the same parent/contact locks.
        byte[] previousEnvelope=jdbc.queryForObject("""
            SELECT email_envelope FROM crm_pii.contact_secret
            WHERE tenant_id=? AND contact_id=?
            """,byte[].class,tenant,id);
        String previousEmail=open(tenant,id,"email",previousEnvelope);
        boolean mailboxChanged=!java.util.Objects.equals(previousEmail,email);
        int changed=jdbc.update("""
            UPDATE crm.contact SET row_version=row_version+1
            WHERE tenant_id=? AND id=? AND row_version=? AND status='ACTIVE'
            """,tenant,id,expectedVersion);
        if(changed!=1) throw new CrmConflictException(CrmConflictException.Code.STALE_CONTACT_VERSION,"Stale contact revision");
        int secrets=jdbc.update("""
            UPDATE crm_pii.contact_secret
            SET name_envelope=?,email_envelope=?,phone_envelope=?,row_version=row_version+1
            WHERE tenant_id=? AND contact_id=?
            """,nameCipher,emailCipher,phoneCipher,tenant,id);
        if(secrets!=1) throw new IllegalStateException("Contact secret missing");
        if(mailboxChanged)invalidateEmailConsents(tenant,id);
        history.contact(tenant,id,customer,actor,"UPDATED",expectedVersion,expectedVersion+1);
        Boolean primary=jdbc.queryForObject("""
            SELECT is_primary FROM crm.contact WHERE tenant_id=? AND id=?
            """,Boolean.class,tenant,id);
        return new Contact(tenant,id,customer,trimmedName,email,phone,"ACTIVE",expectedVersion+1,Boolean.TRUE.equals(primary));
    }

    /** Invalidate existing grants for the old mailbox without erasing evidence.
     * All purposes are email consents, including legacy free-form purposes.
     * Independent transactional-notification admission is not decided here.
     * Caller holds parent/contact locks; failure rolls back the profile too.
     */
    private void invalidateEmailConsents(UUID tenant,UUID contact){
        var purposes=jdbc.query("""
            SELECT purpose FROM (
                SELECT purpose,granted,ROW_NUMBER() OVER (
                    PARTITION BY purpose ORDER BY occurred_at DESC,id DESC
                ) AS rn
                FROM crm.email_consent_event
                WHERE tenant_id=? AND contact_id=?
            ) ranked WHERE rn=1 AND granted=TRUE ORDER BY purpose
            """,(rs,n)->rs.getString(1),tenant,contact);
        for(String purpose:purposes){
            jdbc.update("""
                INSERT INTO crm.email_consent_event
                (tenant_id,id,contact_id,granted,purpose,policy_version,source,occurred_at)
                VALUES (?,?,?,FALSE,?,'RM-MAILBOX-CHANGE-V1','CONTACT_EMAIL_CHANGED',?)
                """,tenant,UUID.randomUUID(),contact,purpose,nextConsentTime(tenant,contact,purpose));
        }
    }

    @Transactional
    void archiveContact(UUID actor, UUID tenant, UUID id, long expectedVersion) {
        changeContactStatus(actor,tenant,id,expectedVersion,"ACTIVE","ARCHIVED","ARCHIVED");
    }

    @Transactional
    void restoreContact(UUID actor, UUID tenant, UUID id, long expectedVersion) {
        changeContactStatus(actor,tenant,id,expectedVersion,"ARCHIVED","ACTIVE","RESTORED");
    }

    private void changeContactStatus(UUID actor, UUID tenant, UUID id, long version,
                                     String expected, String target, String action) {
        requireOrganizationMember(actor,tenant,true);
        UUID customer=lockActiveContact(tenant,id,expected,version);
        int changed=jdbc.update("""
            UPDATE crm.contact SET status=?,row_version=row_version+1
            WHERE tenant_id=? AND id=? AND status=? AND row_version=?
            """,target,tenant,id,expected,version);
        if(changed!=1) throw new CrmConflictException(CrmConflictException.Code.STALE_CONTACT_VERSION,"Stale contact revision");
        history.contact(tenant,id,customer,actor,action,version,version+1);
    }


    /** Restore customer metadata without resurrecting contacts, consents or contracts. */
    @Transactional
    void restoreCustomer(UUID actor, UUID tenant, UUID customer, long expectedVersion) {
        requireOrganizationMember(actor,tenant,true);
        Integer present=jdbc.query("""
            SELECT 1 FROM crm.customer WHERE tenant_id=? AND id=? FOR UPDATE
            """,rs->rs.next()?rs.getInt(1):null,tenant,customer);
        if(present==null)throw new CrmNotFoundException(CrmNotFoundException.Code.CUSTOMER_NOT_FOUND,"Customer not found in tenant");
        int changed=jdbc.update("""
            UPDATE crm.customer SET status='ACTIVE', row_version=row_version+1
            WHERE tenant_id=? AND id=? AND status='ARCHIVED' AND row_version=?
            """,tenant,customer,expectedVersion);
        if(changed!=1) throw new CrmConflictException(CrmConflictException.Code.CUSTOMER_STATE_OR_VERSION_CONFLICT,"Customer not found, active or stale");
        history.customer(tenant,customer,actor,"RESTORED",expectedVersion,expectedVersion+1);
    }

    /** Status-aware metadata only; no decryption or plaintext PERSON names. */
    @Transactional
    CrmCustomerEntity.Status customerStatus(UUID actor, UUID tenant, UUID customer) {
        requireOrganizationMember(actor,tenant,false);
        var matches=jdbc.query("""
            SELECT status FROM crm.customer WHERE tenant_id=? AND id=?
            """,(rs,n)->CrmCustomerEntity.Status.valueOf(rs.getString(1)),tenant,customer);
        if(matches.isEmpty()) throw new CrmNotFoundException(CrmNotFoundException.Code.CUSTOMER_NOT_FOUND,"Customer not found in tenant");
        return matches.getFirst();
    }


    /**
     * Lock parent before contact to serialize archive/create/update/restore with customer lifecycle.
     * The first contact lookup is only a locator; identity/status/version are rechecked under lock.
     */
    private UUID lockActiveContact(UUID tenant, UUID id, String status, long version) {
        var parents=jdbc.query("""
            SELECT customer_id FROM crm.contact WHERE tenant_id=? AND id=?
            """,(rs,n)->rs.getObject(1,UUID.class),tenant,id);
        if(parents.isEmpty()) throw new CrmNotFoundException(CrmNotFoundException.Code.CONTACT_NOT_FOUND,"Contact not found in tenant");
        UUID customer=parents.getFirst();
        var state=jdbc.query("""
            SELECT status FROM crm.customer WHERE tenant_id=? AND id=? FOR UPDATE
            """,(rs,n)->rs.getString(1),tenant,customer);
        if(state.isEmpty() || !"ACTIVE".equals(state.getFirst()))
            throw new CrmConflictException(CrmConflictException.Code.CONTACT_PARENT_STATE_CONFLICT,"Contact parent is archived or missing");
        var locked=jdbc.query("""
            SELECT customer_id FROM crm.contact
            WHERE tenant_id=? AND id=? AND customer_id=? AND status=? AND row_version=? FOR UPDATE
            """,(rs,n)->rs.getObject(1,UUID.class),tenant,id,customer,status,version);
        if(locked.isEmpty()) throw new CrmConflictException(CrmConflictException.Code.CONTACT_STATE_OR_VERSION_CONFLICT,"Contact archived or stale");
        return customer;
    }


    @Transactional
    CrmContactEntity.Status contactStatus(UUID actor, UUID tenant, UUID contact) {
        requireOrganizationMember(actor,tenant,false);
        var matches=jdbc.query("""
            SELECT status FROM crm.contact WHERE tenant_id=? AND id=?
            """,(rs,n)->CrmContactEntity.Status.valueOf(rs.getString(1)),tenant,contact);
        if(matches.isEmpty()) throw new CrmNotFoundException(CrmNotFoundException.Code.CONTACT_NOT_FOUND,"Contact not found in tenant");
        return matches.getFirst();
    }

    private String zone(String katoCode) {
        if(katoCode==null) return null;
        if(katoCode.length()<2) throw new IllegalArgumentException("Invalid KATO code");
        Integer valid=jdbc.queryForObject("""
            SELECT count(*) FROM ref_kato_territory
            WHERE code=? AND is_deleted=FALSE AND level_no<=3
            """,Integer.class,katoCode);
        if(valid==null||valid!=1) throw new IllegalArgumentException("Unknown, deleted or too detailed KATO");
        return katoCode.substring(0,2);
    }

    private byte[] seal(UUID tenant,UUID id,String field,String value) {
        return EncryptedValueCodec.encode(crypto.encrypt(
                new CryptoContext(tenant,"crm_contact",id,field),value));
    }
    private String open(UUID tenant,UUID id,String field,byte[] bytes) {
        return bytes==null?null:crypto.decrypt(new CryptoContext(tenant,"crm_contact",id,field),
                EncryptedValueCodec.decode(bytes));
    }

    private void requireOrganizationMember(UUID actor, UUID tenant, boolean write) {
        if(write) authorization.requireForCommand(actor,tenant,DomainPermission.CRM_WRITE);
        else authorization.requireForCommand(actor,tenant,DomainPermission.CRM_READ);
    }
}
