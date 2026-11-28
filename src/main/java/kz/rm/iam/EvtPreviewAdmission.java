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
            if (!preview.tenantId().equals(tenant) || !recipientRead.actorId().equals(recipient)
                    || !preview.actorId().equals(actor.userId())
                    || !preview.validForCurrentTransaction() || !operatorRead.validForCurrentTransaction()
                    || !recipientRead.validForCurrentTransaction())
                throw new SecurityException("EVT_PREVIEW_DENIED");
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Permit require(VerifiedActor actor, UUID tenant, UUID recipient) {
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
        var operatorRead = authorization.requireForCommand(operator, tenant, DomainPermission.SALES_ORDER_READ);
        var recipientRead = authorization.requireForCommand(recipient, tenant, DomainPermission.SALES_ORDER_READ);
        // Fresh account kind/status under the account locks, independent of JPA caches.
        for (UUID user : new UUID[]{operator, recipient}) {
            Boolean active = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM public.iam_user_account
                              WHERE id=? AND status='ACTIVE' AND principal_kind='HUMAN')
                """, Boolean.class, user);
            if (!Boolean.TRUE.equals(active)) throw new SecurityException("EVT_PREVIEW_DENIED");
        }
        var permit = new Permit(actor, preview, operatorRead, recipientRead);
        permit.assertCurrent(tenant, recipient);
        return permit;
    }
}
