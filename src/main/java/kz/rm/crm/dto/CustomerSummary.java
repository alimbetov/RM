package kz.rm.crm.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Public list metadata: PERSON name and contact PII are never decrypted or exposed.
 * Email opt-outs are a union over the customer's contacts, not a customer-wide send ban.
 */
public record CustomerSummary(UUID id, String type, String companyLabel,
                              String regionZoneId, String status, Instant createdAt,
                              long rowVersion, String categoryCode,
                              CustomerContractExpiry contractExpiry,
                              boolean hasEmailUnsubscriptions,
                              List<String> emailUnsubscribedCategories, kz.rm.files.AvatarReference avatar) {
    public CustomerSummary {
        emailUnsubscribedCategories=List.copyOf(emailUnsubscribedCategories);
        hasEmailUnsubscriptions=!emailUnsubscribedCategories.isEmpty();
    }
    public CustomerSummary(UUID id, String type, String companyLabel,
                           String regionZoneId, String status, Instant createdAt, long rowVersion,
                           String categoryCode, CustomerContractExpiry contractExpiry) {
        this(id,type,companyLabel,regionZoneId,status,createdAt,rowVersion,categoryCode,
                contractExpiry,false,List.of(),null);
    }
    public CustomerSummary(UUID id, String type, String companyLabel,
                           String regionZoneId, String status, Instant createdAt, long rowVersion) {
        this(id, type, companyLabel, regionZoneId, status, createdAt, rowVersion, null, null);
    }
}
