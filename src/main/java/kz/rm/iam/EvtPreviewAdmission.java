package kz.rm.iam;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

/** Single-recipient, transaction-bound IE-06 admission. No recipient impersonation:
 * the operator is authenticated; the recipient is only a subject of a permission check.
 */
@Service
public class EvtPreviewAdmission {
    private final TenantAuthorization authorization;
    private final JdbcTemplate jdbc;

    public EvtPreviewAdmission(TenantAuthorization authorization, JdbcTemplate jdbc) {
        this.authorization = authorization;
        this.jdbc = jdbc;
    }

    public static final class Permit {
        private final VerifiedActor actor;
        private final TenantAuthorization.Decision preview, operatorRead, recipientRead;
        private Permit(VerifiedActor actor, TenantAuthorization.Decision preview,
                       TenantAuthorization.Decision operatorRead, TenantAuthorization.Decision recipientRead) {
            this.actor = actor;
            this.preview = preview;
            this.operatorRead = operatorRead;
            this.recipientRead = recipientRead;
        }
        public void assertCurrent(UUID tenant, UUID recipient) {
            assertFor(tenant,recipient,DomainPermission.SALES_ORDER_READ);
        }
        private void assertFor(UUID tenant,UUID recipient,DomainPermission read){
            if (operatorRead.permission()!=read || recipientRead.permission()!=read || !preview.tenantId().equals(tenant) || !recipientRead.actorId().equals(recipient)
                    || !preview.actorId().equals(actor.userId())
                    || !preview.validForCurrentTransaction() || !operatorRead.validForCurrentTransaction()
                    || !recipientRead.validForCurrentTransaction())
                throw new SecurityException("EVT_PREVIEW_DENIED");
        }
    }

    public static final class InventoryPermit {
        private final Permit delegate;
        private InventoryPermit(Permit delegate){this.delegate=delegate;}
        public UUID operator(UUID tenant,UUID recipient){
            assertCurrent(tenant,recipient);return delegate.actor.userId();
        }
        public void assertCurrent(UUID tenant,UUID recipient){delegate.assertFor(tenant,recipient,DomainPermission.INVENTORY_STOCK_READ);}
    }
    @Transactional(propagation = Propagation.MANDATORY)
    public InventoryPermit requireInventory(VerifiedActor actor,UUID tenant,UUID recipient){
        return new InventoryPermit(requireDomain(actor,tenant,recipient,DomainPermission.INVENTORY_STOCK_READ));
    }
    @Transactional(propagation = Propagation.MANDATORY)
    public Permit require(VerifiedActor actor, UUID tenant, UUID recipient) {
        return requireDomain(actor,tenant,recipient,DomainPermission.SALES_ORDER_READ);
    }
    /** Simulation only: acquire both account locks before the workspace fence.
     * A false recipient decision is a terminal business outcome, not an exception
     * that would roll back the intent retirement. No legacy RBAC fallback. */
    @Transactional(propagation=Propagation.MANDATORY)
    public boolean simulationRecipientCurrent(VerifiedActor actor,UUID tenant,UUID recipient,Long membershipVersion,Long accountVersion){
        if(actor==null||tenant==null||recipient==null)throw new SecurityException("EVT_SIMULATION_DENIED");
        UUID operator=actor.userId();
        authorization.require(operator,tenant,DomainPermission.EVT_SIMULATE);
        authorization.lockAccountsForWrite(operator,recipient);
        authorization.requireForCommand(operator,tenant,DomainPermission.EVT_SIMULATE);
        if(membershipVersion==null||accountVersion==null)return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM public.iam_workspace w
              JOIN public.iam_org_membership m ON m.organization_id=w.organization_id
              JOIN public.iam_user_account u ON u.id=m.user_id
              JOIN public.iam_tenant_rbac_config c ON c.tenant_id=w.id AND c.enforced=TRUE
              JOIN public.iam_tenant_user_role a ON a.tenant_id=w.id AND a.user_id=u.id
              JOIN public.iam_tenant_role r ON r.tenant_id=a.tenant_id AND r.id=a.role_id AND r.active=TRUE
              JOIN public.iam_tenant_role_permission p ON p.tenant_id=r.tenant_id AND p.role_id=r.id
              WHERE w.id=? AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
                AND u.id=? AND u.status='ACTIVE' AND u.principal_kind='HUMAN'
                AND m.status='ACTIVE' AND m.row_version=? AND u.row_version=?
                AND p.permission_code='SALES_ORDER_READ')
            """,Boolean.class,tenant,recipient,membershipVersion,accountVersion));
    }
    private Permit requireDomain(VerifiedActor actor,UUID tenant,UUID recipient,DomainPermission read){
        if (actor == null || tenant == null || recipient == null)
            throw new SecurityException("EVT_PREVIEW_DENIED");
        UUID operator = actor.userId();
        // Cheap preliminary check only; never authorizes output. Avoid locking arbitrary
        // target accounts for callers without the explicit preview grant.
        authorization.require(operator, tenant, DomainPermission.EVT_PREVIEW);
        // Existing IAM account-first UUID order. The exclusive locks are conservative:
        // one recipient per preview, no bulk resolver or external I/O under these locks.
        authorization.lockAccountsForWrite(operator, recipient);
        var preview = authorization.requireForCommand(operator, tenant, DomainPermission.EVT_PREVIEW);
        var operatorRead = authorization.requireForCommand(operator, tenant, read);
        var recipientRead = authorization.requireForCommand(recipient, tenant, read);
        // Fresh account kind/status under the account locks, independent of JPA caches.
        for (UUID user : new UUID[]{operator, recipient}) {
            Boolean active = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM public.iam_user_account
                              WHERE id=? AND status='ACTIVE' AND principal_kind='HUMAN')
                """, Boolean.class, user);
            if (!Boolean.TRUE.equals(active)) throw new SecurityException("EVT_PREVIEW_DENIED");
        }
        var permit = new Permit(actor, preview, operatorRead, recipientRead);
        permit.assertFor(tenant,recipient,read);
        return permit;
    }
}
