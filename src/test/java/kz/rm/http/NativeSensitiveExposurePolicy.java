package kz.rm.http;

import java.util.*;

/** Exact route + declaring DTO + serialized path. No wildcard or secret-field override. */
final class NativeSensitiveExposurePolicy {
    private NativeSensitiveExposurePolicy(){}
    record Key(String route,String dto,String path){}
    private static final Map<Key,String> RULES=Map.ofEntries(
        rule("GET /api/v1/iam/auth/csrf","kz.rm.iam.IamAuthController$CsrfResponse","$.token","CSRF issuance"),
        rule("POST /api/v1/iam/me/invitation-code","kz.rm.iam.TenantInvitationCodeService$ShareCode","$.token","Authenticated invitation issuance"),
        rule("POST /api/v1/buyer/orders/by-qr/{publicRef}/pickup-proof","kz.rm.sales.SalesPickupHandoverService$Issued","$.rawProof","Buyer pickup proof issuance"),
        rule("POST /api/v1/buyer/tenants/{tenantId}/returns/{returnId}/reception-proof","kz.rm.sales.SalesReturnReceptionProofService$Issued","$.rawProof","Buyer return proof issuance"),
        rule("GET /api/v1/iam/me/profile","kz.rm.iam.GlobalUserProfileService$Profile","$.phoneE164","Own profile"),
        rule("PUT /api/v1/iam/me/profile","kz.rm.iam.GlobalUserProfileService$Profile","$.phoneE164","Own profile"),
        rule("GET /api/v1/tenants/{tenantId}/fx/auto/policy-revisions","kz.rm.fx.auto.FxAutoGovernanceQueries$Draft","$[].payloadSha256","Own draft integrity digest"),
        rule("GET /api/v1/tenants/{tenantId}/fx/auto/policy-revisions","kz.rm.fx.auto.FxAutoGovernanceQueries$Draft","$[].scopeSha256","Own draft scope integrity digest"),
        rule("POST /api/v1/tenants/{tenantId}/fx/auto/policy-revisions","kz.rm.fx.auto.FxAutoPolicyEnrollmentService$Receipt","$.payloadSha256","Policy integrity digest"),
        rule("POST /api/v1/tenants/{tenantId}/fx/auto/approvals","kz.rm.fx.auto.FxAutoDraftApprovalService$Receipt","$.payloadSha256","Approval integrity digest"),
        rule("POST /api/v1/tenants/{tenantId}/fx/auto/approvals","kz.rm.fx.auto.FxAutoDraftApprovalService$Receipt","$.scopeSha256","Approval scope integrity digest")
    );
    private static Map.Entry<Key,String> rule(String route,String dto,String path,String purpose){
        return Map.entry(new Key(route,dto,path),purpose);
    }
    static String purpose(String route,Class<?> dto,String path){
        return RULES.get(new Key(route,dto.getName(),path));
    }
}
