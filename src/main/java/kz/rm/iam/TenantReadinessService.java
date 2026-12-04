package kz.rm.iam;

import kz.rm.security.kms.TenantKeyService;
import kz.rm.organization.TenantCurrencyPolicyService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Explicit owner-only readiness; no new grant and no raw key exposure. */
@Service
public class TenantReadinessService {
    private final TenantAuthorization authorization;
    private final TenantRoleService roles;
    private final TenantKeyService keys;
    private final TenantCurrencyPolicyService currency;
    public TenantReadinessService(TenantAuthorization authorization,TenantRoleService roles,TenantKeyService keys,
                                  TenantCurrencyPolicyService currency){
        this.authorization=authorization;this.roles=roles;this.keys=keys;this.currency=currency;
    }
    public record Readiness(boolean kmsReady){}
    @Transactional
    public Readiness prepare(VerifiedActor actor,java.util.UUID tenant){
        if(actor==null)throw new SecurityException("Verified owner required");
        roles.lockAndAuthorize(actor.userId(),tenant);
        keys.provisionForSetup(authorization.requireForCommand(actor.userId(),tenant,DomainPermission.TENANT_RBAC_MANAGE));
        // Same existing KZ-market default as explicit currency initialization.
        // Join the owner admission transaction; no second provisioning commit.
        currency.initialize(actor,tenant);
        actor.userId();
        return new Readiness(true);
    }
}
