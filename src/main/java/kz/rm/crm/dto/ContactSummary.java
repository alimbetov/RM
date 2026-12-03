package kz.rm.crm.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** PII: may be returned only after CRM_PII_READ admission. */
public record ContactSummary(UUID id,UUID customerId,boolean primary,String status,
                             String name,String email,String phone,Instant createdAt,
                             long rowVersion,boolean hasEmailUnsubscriptions,
                             List<String> emailUnsubscribedCategories, kz.rm.files.AvatarReference avatar) {
    public ContactSummary {
        emailUnsubscribedCategories=List.copyOf(emailUnsubscribedCategories);
        hasEmailUnsubscriptions=!emailUnsubscribedCategories.isEmpty();
    }
    public ContactSummary(UUID id,UUID customerId,boolean primary,String status,
                          String name,String email,String phone,Instant createdAt,long rowVersion){
        this(id,customerId,primary,status,name,email,phone,createdAt,rowVersion,false,List.of(),null);
    }
}
