package kz.rm.fx.auto;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.OrganizationMembershipEntity;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Recovery read model, not consent issuance or execution admission. */
@Service
public class FxAutoGovernanceQueries {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    public FxAutoGovernanceQueries(JdbcTemplate jdbc,TenantAuthorization authorization){
        this.jdbc=jdbc;this.authorization=authorization;
    }
    public record Draft(UUID policyId,UUID revisionId,long revision,String payloadSha256,
                        String scopeSha256,int targetCount,Instant createdAt){}
    public record Activation(UUID policyId,UUID revisionId,UUID approvalId,String state,
                             long executionEpoch,Instant expiresAt){}
    private UUID owner(VerifiedActor actor,UUID tenant,int page,int size){
        if(actor==null)throw new SecurityException("Verified actor required");
        if(page<0||size<1||size>100)throw new IllegalArgumentException("Invalid FX governance page");
        UUID user=actor.userId();
        if(authorization.requireForCommand(user,tenant,DomainPermission.TENANT_RBAC_MANAGE).role()
                !=OrganizationMembershipEntity.Role.OWNER)
            throw new SecurityException("FX_AUTO_OWNER_REQUIRED");
        return user;
    }

    /** Only own authored PRODUCT drafts; hashes are integrity metadata, not consent. */
    @Transactional
    public List<Draft> drafts(VerifiedActor actor,UUID tenant,int page,int size){
        UUID user=owner(actor,tenant,page,size);
        authorization.requireForCommand(user,tenant,DomainPermission.STOREFRONT_OFFER_MANAGE);
        if(!"PostgreSQL".equals(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>)
                c->c.getMetaData().getDatabaseProductName())))
            throw new IllegalStateException("FX_AUTO_POSTGRES_REQUIRED");
        var rows=jdbc.query("""
            SELECT r.policy_id,r.id,r.revision,trim(r.payload_sha256),
                crm.fx_auto_scope_sha_v1(r.tenant_id,r.id),
                (SELECT count(*) FROM crm.fx_auto_target_enrollment e
                  WHERE e.tenant_id=r.tenant_id AND e.policy_revision_id=r.id),r.created_at
            FROM crm.fx_auto_policy_revision r
            WHERE r.tenant_id=? AND CAST(r.payload AS jsonb)->>'schema'='PRODUCT_DRAFT_V1'
              AND CAST(CAST(r.payload AS jsonb)->>'author' AS uuid)=?
            ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?
            """,(rs,n)->new Draft(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getLong(3),
                rs.getString(4),rs.getString(5),rs.getInt(6),rs.getTimestamp(7).toInstant()),
            tenant,user,size,(long)page*size);
        actor.userId();
        return rows;
    }

    /** Current owner can discover and stop even after currency grants are removed. */
    @Transactional
    public List<Activation> activations(VerifiedActor actor,UUID tenant,int page,int size){
        owner(actor,tenant,page,size);
        var rows=jdbc.query("""
            SELECT a.policy_id,a.policy_revision_id,a.approval_id,a.state,a.execution_epoch,e.expires_at
            FROM crm.fx_auto_policy_activation a
            JOIN crm.fx_auto_approval_evidence e ON e.tenant_id=a.tenant_id AND e.id=a.approval_id
              AND e.policy_revision_id=a.policy_revision_id
            WHERE a.tenant_id=? ORDER BY a.policy_id LIMIT ? OFFSET ?
            """,(rs,n)->new Activation(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                rs.getObject(3,UUID.class),rs.getString(4),rs.getLong(5),rs.getTimestamp(6).toInstant()),
            tenant,size,(long)page*size);
        actor.userId();
        return rows;
    }
}
