package kz.rm.crm;

import kz.rm.crm.dto.*;
import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.security.kms.CryptoContext;
import kz.rm.security.kms.EncryptedValueCodec;
import kz.rm.security.kms.TenantCryptoPort;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Internal bounded and tenant-scoped CRM read model. No transport controllers. */
@Service
class CrmSearchService {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final TenantCryptoPort crypto;
    private final kz.rm.files.AvatarProjection avatars;

    CrmSearchService(JdbcTemplate jdbc,TenantAuthorization authorization,TenantCryptoPort crypto,kz.rm.files.AvatarProjection avatars) {
        this.jdbc=jdbc;this.authorization=authorization;this.crypto=crypto;this.avatars=avatars;
    }

    @Transactional
    Page<CustomerSummary> customers(UUID actor,UUID tenant,CustomerSearch filter,int page,int size) {
        var admission=authorization.requireForCommand(actor,tenant,DomainPermission.CRM_READ);
        validatePage(page,size);
        CustomerSearch f=filter==null?new CustomerSearch(null,null,null,null):filter;
        var predicate=new StringBuilder(" WHERE c.tenant_id=?");
        List<Object> args=new ArrayList<>(List.of(tenant));
        if(f.type()!=null){predicate.append(" AND c.customer_type=?");args.add(f.type());}
        if(f.status()!=null){predicate.append(" AND c.status=?");args.add(f.status());}
        if(f.regionZoneId()!=null){predicate.append(" AND c.region_zone_id=?");args.add(f.regionZoneId());}
        if(f.companyNameContains()!=null){
            // Only public company names are searchable, never encrypted person names.
            predicate.append(" AND c.customer_type='COMPANY' AND LOWER(c.organization_label) LIKE ?");
            String escaped=f.companyNameContains().toLowerCase(java.util.Locale.ROOT)
                    .replace("\\","\\\\").replace("%","\\%").replace("_","\\_");
            predicate.append(" ESCAPE '\\'");
            args.add("%"+escaped+"%");
        }
        if (f.categoryCode() != null) {
            // EXISTS avoids duplicating customers and keeps count/page scopes identical.
            predicate.append(" ").append("""
                    AND EXISTS (SELECT 1 FROM crm.customer_category cat
                                WHERE cat.tenant_id=c.tenant_id
                                  AND cat.id=c.primary_category_id
                                  AND cat.code=?)
                    """);
            args.add(f.categoryCode());
        }
        if (f.createdFrom() != null) {
            predicate.append(" AND c.created_at>=?");
            args.add(java.sql.Timestamp.from(f.createdFrom()));
        }
        if (f.createdTo() != null) {
            predicate.append(" AND c.created_at<?");
            args.add(java.sql.Timestamp.from(f.createdTo()));
        }
        if (f.expiresWithinDays() != null) {
            // The earliest valid ACTIVE fixed-term contract determines "expires within".
            // A future/expired, DRAFT, CLOSED or open-ended contract cannot satisfy this.
            // The correlated tenant FK blocks foreign contracts even with a known customer ID.
            predicate.append(" ").append("""
                    AND EXISTS (SELECT 1 FROM crm.customer_contract ct
                                WHERE ct.tenant_id=c.tenant_id
                                  AND ct.customer_id=c.id
                                  AND ct.status='ACTIVE'
                                  AND ct.starts_on<=?
                                  AND ct.ends_on>=?
                                  AND ct.ends_on<=?)
                    """);
            args.add(java.sql.Date.valueOf(f.asOfDate()));
            args.add(java.sql.Date.valueOf(f.asOfDate()));
            args.add(java.sql.Date.valueOf(f.asOfDate().plusDays(f.expiresWithinDays())));
        }
        Long count=jdbc.queryForObject("SELECT count(*) FROM crm.customer c"+predicate,
                Long.class,args.toArray());
        var pageArgs=new ArrayList<>(args);
        pageArgs.add(size);pageArgs.add((long)page*size);
        var rows=jdbc.query("""
                SELECT c.id,c.customer_type,c.organization_label,c.region_zone_id,
                       c.status,c.created_at,c.row_version,cat.code
                FROM crm.customer c
                LEFT JOIN crm.customer_category cat
                  ON cat.tenant_id=c.tenant_id AND cat.id=c.primary_category_id
                """+predicate+"""
                 ORDER BY c.created_at DESC,c.id DESC LIMIT ? OFFSET ?
                """,(rs,n)->new CustomerSummary(rs.getObject(1,UUID.class),
                    rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),
                    rs.getTimestamp(6).toInstant(),rs.getLong(7),rs.getString(8),null),pageArgs.toArray());
        List<CustomerSummary> projected = f.asOfDate()==null || rows.isEmpty()
                ? rows : enrichContractExpiry(tenant, f.asOfDate(), rows);
        var ids=projected.stream().map(CustomerSummary::id).toList();
        var optOuts=latestOptOuts(tenant,ids,true);
        var pictures=avatars.read(admission,kz.rm.files.AvatarOwner.CUSTOMER,ids);
        var enriched=projected.stream().map(row->new CustomerSummary(row.id(),row.type(),
                row.companyLabel(),row.regionZoneId(),row.status(),row.createdAt(),row.rowVersion(),
                row.categoryCode(),row.contractExpiry(),false,optOuts.getOrDefault(row.id(),List.of()),pictures.get(row.id()))).toList();
        return new PageImpl<>(enriched,PageRequest.of(page,size),count==null?0:count);
    }


    /**
     * One bounded database round trip for all customers on the requested page.
     * The rank represents the contract shown on the customer card, not an arbitrary
     * expired agreement when a valid active contract also exists.
     *
     * No N+1 reads, plaintext person-name projection, or cross-tenant references.
     * Contract events remain immutable; this is a calculated as-of view.
     */
    private List<CustomerSummary> enrichContractExpiry(UUID tenant, LocalDate asOf,
                                                       List<CustomerSummary> rows) {
        String placeholders=String.join(",", Collections.nCopies(rows.size(), "?"));
        var args=new ArrayList<Object>();
        args.add(java.sql.Date.valueOf(asOf));
        args.add(tenant);
        rows.forEach(row->args.add(row.id()));

        String sql="""
                WITH ranked AS (
                    SELECT ct.customer_id,ct.id,ct.starts_on,ct.ends_on,ct.status,
                           ROW_NUMBER() OVER (
                               PARTITION BY ct.customer_id
                               ORDER BY
                                 CASE
                                   WHEN ct.status='ACTIVE' AND ct.starts_on<=d.as_of
                                        AND ct.ends_on>=d.as_of THEN 0
                                   WHEN ct.status='ACTIVE' AND ct.starts_on<=d.as_of
                                        AND ct.ends_on IS NULL THEN 1
                                   WHEN ct.status='ACTIVE' AND ct.starts_on<=d.as_of
                                        AND ct.ends_on<d.as_of THEN 2
                                   WHEN ct.status='ACTIVE' AND ct.starts_on>d.as_of THEN 3
                                   ELSE 4 END,
                                 CASE WHEN ct.status='ACTIVE' AND ct.starts_on<=d.as_of
                                        AND ct.ends_on>=d.as_of THEN ct.ends_on END ASC NULLS LAST,
                                 CASE WHEN ct.status='ACTIVE' AND ct.starts_on<=d.as_of
                                        AND ct.ends_on<d.as_of THEN ct.ends_on END DESC NULLS LAST,
                                 CASE WHEN ct.status='ACTIVE' AND ct.starts_on>d.as_of
                                        THEN ct.starts_on END ASC NULLS LAST,
                                 ct.id ASC
                           ) AS rank_no,
                           SUM(CASE WHEN ct.status='ACTIVE' AND ct.starts_on<=d.as_of
                                  AND (ct.ends_on IS NULL OR ct.ends_on>=d.as_of)
                                   THEN 1 ELSE 0 END) OVER (
                                   PARTITION BY ct.customer_id) AS active_count,
                           SUM(CASE WHEN ct.status='ACTIVE' AND ct.starts_on<=d.as_of
                                  AND ct.ends_on<d.as_of
                                   THEN 1 ELSE 0 END) OVER (
                                   PARTITION BY ct.customer_id) AS expired_count
                    FROM crm.customer_contract ct
                    CROSS JOIN (SELECT CAST(? AS DATE) AS as_of) d
                    WHERE ct.tenant_id=? AND ct.customer_id IN (
                """+placeholders+"""
                    )
                )
                SELECT customer_id,id,starts_on,ends_on,status,active_count,expired_count
                FROM ranked WHERE rank_no=1
                """;
        Map<UUID,CustomerContractExpiry> byCustomer=new HashMap<>();
        jdbc.query(sql,rs->{
            UUID customer=rs.getObject("customer_id",UUID.class);
            UUID contract=rs.getObject("id",UUID.class);
            LocalDate start=rs.getDate("starts_on").toLocalDate();
            var endValue=rs.getDate("ends_on");
            LocalDate end=endValue==null?null:endValue.toLocalDate();
            String status=rs.getString("status");
            Long days=end==null?null:ChronoUnit.DAYS.between(asOf,end);
            var indicator=expiryIndicator(status,start,end,asOf,days);
            byCustomer.put(customer,new CustomerContractExpiry(contract,end,days,indicator,
                    rs.getLong("active_count"),rs.getLong("expired_count"),asOf));
        },args.toArray());
        var enriched=new ArrayList<CustomerSummary>(rows.size());
        for(CustomerSummary row:rows){
            var projection=byCustomer.getOrDefault(row.id(),
                    new CustomerContractExpiry(null,null,null,
                            CustomerContractExpiry.Indicator.NO_CONTRACT,0,0,asOf));
            enriched.add(new CustomerSummary(row.id(),row.type(),row.companyLabel(),
                    row.regionZoneId(),row.status(),row.createdAt(),row.rowVersion(),
                    row.categoryCode(),projection));
        }
        return enriched;
    }

    private static CustomerContractExpiry.Indicator expiryIndicator(
            String status, LocalDate starts, LocalDate ends, LocalDate asOf, Long days) {
        if(!"ACTIVE".equals(status))
            return CustomerContractExpiry.Indicator.NO_ACTIVE_CONTRACT;
        if(starts.isAfter(asOf))
            return CustomerContractExpiry.Indicator.NOT_STARTED;
        if(ends==null)
            return CustomerContractExpiry.Indicator.OPEN_ENDED;
        if(ends.isBefore(asOf))
            return CustomerContractExpiry.Indicator.EXPIRED;
        if(days<=7)
            return CustomerContractExpiry.Indicator.CRITICAL;
        if(days<=30)
            return CustomerContractExpiry.Indicator.EXPIRING_SOON;
        return CustomerContractExpiry.Indicator.ACTIVE;
    }

    @Transactional
    Page<ContactSummary> contacts(UUID actor,UUID tenant,ContactSearch filter,int page,int size) {
        var admission=authorization.requireForCommand(actor,tenant,DomainPermission.CRM_PII_READ);
        validatePage(page,size);
        ContactSearch f=filter==null?new ContactSearch(null,null,null):filter;
        var predicate=new StringBuilder(" WHERE c.tenant_id=?");
        List<Object> args=new ArrayList<>(List.of(tenant));
        if(f.customerId()!=null){predicate.append(" AND c.customer_id=?");args.add(f.customerId());}
        if(f.status()!=null){predicate.append(" AND c.status=?");args.add(f.status());}
        if(Boolean.TRUE.equals(f.primaryOnly())) predicate.append(" AND c.is_primary=TRUE");
        Long count=jdbc.queryForObject("SELECT count(*) FROM crm.contact c"+predicate,
                Long.class,args.toArray());
        var pageArgs=new ArrayList<>(args);
        pageArgs.add(size);pageArgs.add((long)page*size);
        record StoredContact(UUID id,UUID customer,boolean primary,String status,
                             java.time.Instant created,long version,byte[] name,byte[] email,byte[] phone){}
        var stored=jdbc.query("""
                SELECT c.id,c.customer_id,c.is_primary,c.status,c.created_at,c.row_version,
                       s.name_envelope,s.email_envelope,s.phone_envelope
                FROM crm.contact c
                JOIN crm_pii.contact_secret s ON s.tenant_id=c.tenant_id AND s.contact_id=c.id
                """+predicate+"""
                 ORDER BY c.created_at DESC,c.id DESC LIMIT ? OFFSET ?
                """,(rs,n)->new StoredContact(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                    rs.getBoolean(3),rs.getString(4),rs.getTimestamp(5).toInstant(),rs.getLong(6),
                    rs.getBytes(7),rs.getBytes(8),rs.getBytes(9)),pageArgs.toArray());
        var reads=new ArrayList<TenantCryptoPort.Read>();
        for(var r:stored){
            addRead(reads,tenant,r.id(),"name",r.name());
            addRead(reads,tenant,r.id(),"email",r.email());
            addRead(reads,tenant,r.id(),"phone",r.phone());
        }
        var plaintext=crypto.decryptBatch(tenant,reads).iterator();
        var rows=stored.stream().map(r->new ContactSummary(r.id(),r.customer(),r.primary(),r.status(),
                r.name()==null?null:plaintext.next(),r.email()==null?null:plaintext.next(),
                r.phone()==null?null:plaintext.next(),r.created(),r.version())).toList();
        var ids=rows.stream().map(ContactSummary::id).toList();
        var optOuts=latestOptOuts(tenant,ids,false);
        var pictures=avatars.read(admission,kz.rm.files.AvatarOwner.CONTACT,ids);
        var enriched=rows.stream().map(row->new ContactSummary(row.id(),row.customerId(),row.primary(),
                row.status(),row.name(),row.email(),row.phone(),row.createdAt(),row.rowVersion(),
                false,optOuts.getOrDefault(row.id(),List.of()),pictures.get(row.id()))).toList();
        return new PageImpl<>(enriched,PageRequest.of(page,size),count==null?0:count);
    }

    /** One page-bounded projection; no N+1 and no PII lookup.
     * Latest explicit negative consent wins. No evidence and mailbox-change
     * invalidation are not recipient opt-outs. Never use this indicator as
     * positive dispatch authorization. Archived contacts retain their opt-outs.
     */
    private Map<UUID,List<String>> latestOptOuts(UUID tenant,List<UUID> ids,boolean byCustomer){
        if(ids.isEmpty())return Map.of();
        String owner=byCustomer?"c.customer_id":"c.id";
        String placeholders=String.join(",",Collections.nCopies(ids.size(),"?"));
        var categories=CrmEmailUnsubscribeService.Category.values();
        String categorySlots=String.join(",",Collections.nCopies(categories.length,"?"));
        var args=new ArrayList<Object>();
        args.add(tenant);
        args.addAll(ids);
        for(var category:categories)args.add(category.name());
        // owner is selected from two fixed server-side column names only.
        String sql="""
                SELECT DISTINCT owner_id,purpose FROM (
                    SELECT
                """+owner+"""
                 AS owner_id,e.purpose,e.granted,e.source,
                        ROW_NUMBER() OVER (
                            PARTITION BY e.tenant_id,e.contact_id,e.purpose
                            ORDER BY e.occurred_at DESC,e.id DESC
                        ) AS rn
                    FROM crm.email_consent_event e
                    JOIN crm.contact c ON c.tenant_id=e.tenant_id AND c.id=e.contact_id
                    WHERE e.tenant_id=? AND
                """+owner+" IN ("+placeholders+") AND e.purpose IN ("+categorySlots+"""
                )
                ) ranked WHERE rn=1 AND granted=FALSE AND source<>'CONTACT_EMAIL_CHANGED'
                ORDER BY owner_id,purpose
                """;
        Map<UUID,List<String>> result=new HashMap<>();
        jdbc.query(sql,rs->{
            result.computeIfAbsent(rs.getObject("owner_id",UUID.class),ignored->new ArrayList<>())
                    .add(rs.getString("purpose"));
        },args.toArray());
        return result;
    }

    private static void addRead(List<TenantCryptoPort.Read> reads,UUID tenant,UUID contact,String field,byte[] bytes){
        if(bytes!=null)reads.add(new TenantCryptoPort.Read(new CryptoContext(tenant,"crm_contact",contact,field),
                EncryptedValueCodec.decode(bytes)));
    }

    private static void validatePage(int page,int size) {
        if(page<0 || size<1 || size>100) throw new IllegalArgumentException("Page must be nonnegative, size 1..100");
    }
}
