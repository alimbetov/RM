package kz.rm.files;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** Bounded metadata projection, never a binary capability. Existing domain
 * admission fences the actor and workspace; target status is read in the
 * projection snapshot. Binary reads independently fence target accounts.
 */
@Service
public class AvatarProjection {
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    public AvatarProjection(JdbcTemplate jdbc,TenantAuthorization authorization){
        this.jdbc=jdbc;this.authorization=authorization;
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public Map<UUID,AvatarReference> employees(VerifiedActor actor,UUID tenant,List<UUID> ids){
        if(actor==null)throw new SecurityException("Verified actor required");
        return read(authorization.requireForCommand(actor.userId(),tenant,DomainPermission.TENANT_RBAC_MANAGE),
                AvatarOwner.EMPLOYEE,ids);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public Map<UUID,AvatarReference> read(TenantAuthorization.Decision admission,AvatarOwner type,List<UUID> ids){
        if(admission==null || !admission.validForCurrentTransaction())
            throw new SecurityException("Current domain admission required");
        if(type==null || ids==null || ids.size()>100 || ids.stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("Bounded avatar projection required");
        if(ids.isEmpty())return Map.of();
        UUID actor=admission.actorId(),tenant=admission.tenantId();
        // require() is a non-transactional permission check, not a new fence.
        // The existing admitted actor/workspace locks prevent RBAC changes.
        // Optional grants must not turn an otherwise legal list into a denial.
        try{
            authorization.require(actor,tenant,DomainPermission.FILES_READ);
            if(type!=AvatarOwner.EMPLOYEE){
                authorization.require(actor,tenant,DomainPermission.CRM_READ);
                authorization.require(actor,tenant,DomainPermission.CRM_PII_READ);
            }
        }catch(SecurityException denied){return Map.of();}

        String owners=switch(type){
            case CUSTOMER -> """
                JOIN crm.customer c ON c.tenant_id=a.tenant_id AND c.id=a.owner_id AND c.status='ACTIVE'
                """;
            case CONTACT -> """
                JOIN crm.contact c ON c.tenant_id=a.tenant_id AND c.id=a.owner_id AND c.status='ACTIVE'
                JOIN crm.customer p ON p.tenant_id=c.tenant_id AND p.id=c.customer_id AND p.status='ACTIVE'
                """;
            case EMPLOYEE -> """
                JOIN public.iam_workspace w ON w.id=a.tenant_id AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
                JOIN public.iam_org_membership m ON m.organization_id=w.organization_id
                    AND m.user_id=a.owner_id AND m.status='ACTIVE'
                JOIN public.iam_user_account u ON u.id=m.user_id AND u.status='ACTIVE' AND u.principal_kind='HUMAN'
                """;
        };
        String slots=String.join(",",Collections.nCopies(ids.size(),"?"));
        var args=new ArrayList<Object>();args.add(tenant);args.add(type.storageType());args.addAll(ids);
        String sql="""
            WITH history AS (
                SELECT tenant_id,owner_type,owner_id,COUNT(*)+COUNT(detached_at) AS revision
                FROM crm.file_attachment
                WHERE tenant_id=? AND owner_type=? AND purpose='AVATAR' AND owner_id IN (
            """+slots+"""
                ) GROUP BY tenant_id,owner_type,owner_id
            )
            SELECT a.owner_id,a.id,a.file_id,f.mime_type,h.revision,f.request_key
            FROM history h JOIN crm.file_attachment a
                ON a.tenant_id=h.tenant_id AND a.owner_type=h.owner_type AND a.owner_id=h.owner_id
                AND a.purpose='AVATAR' AND a.detached_at IS NULL
            JOIN crm.file_object f ON f.tenant_id=a.tenant_id AND f.id=a.file_id
            JOIN crm.file_storage s ON s.tenant_id=f.tenant_id AND s.file_id=f.id
            """+owners+"""
            WHERE f.content_class='INTERNAL' AND f.state='AVAILABLE' AND f.scan_status='CLEAN'
                AND f.sha256 IS NOT NULL AND f.size_bytes BETWEEN 1 AND 5242880
                AND f.mime_type IN ('image/png','image/jpeg','image/webp')
                AND s.state='ACTIVE' AND s.encrypted_format_version=0
            """;
        Map<UUID,AvatarReference> result=new HashMap<>();
        jdbc.query(sql,rs->{
            if(FileMetadataService.derivativeKey(rs.getString(6)))return;
            UUID id=rs.getObject(1,UUID.class);
            if(result.putIfAbsent(id,new AvatarReference(rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),
                    rs.getString(4),rs.getLong(5)))!=null)
                throw new IllegalStateException("Multiple active avatars");
        },args.toArray());
        return Map.copyOf(result);
    }
}
