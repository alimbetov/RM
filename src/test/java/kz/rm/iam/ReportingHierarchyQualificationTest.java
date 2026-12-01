package kz.rm.iam;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@TestPropertySource(properties={"RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
class ReportingHierarchyQualificationTest {
    @Autowired ReportingHierarchyService hierarchy;
    @Autowired TenantRoleService roles;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired UserAccountRepository users;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tx;
    record Tenant(UUID id,UUID org,UUID owner){}
    UUID member(UUID org,OrganizationMembershipEntity.Role role){
        UUID user=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),"report-"+UUID.randomUUID(),"Report user")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org,user,role));
        return user;
    }
    Tenant tenant(){
        UUID org=organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),"Reporting LLP","Reporting","KZ")).getId();
        UUID id=workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(),org)).getId();
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?",id);
        return new Tenant(id,org,member(org,OrganizationMembershipEntity.Role.OWNER));
    }
    void grantManager(Tenant t,UUID user){
        var role=roles.createRole(t.owner(),t.id(),"REPORT_"+UUID.randomUUID().toString().replace("-","").substring(0,12),"Reporting");
        roles.grant(t.owner(),t.id(),role.id(),DomainPermission.TASK_MANAGE);
        roles.grant(t.owner(),t.id(),role.id(),DomainPermission.TASK_READ);
        roles.assign(t.owner(),t.id(),user,role.id());
        roles.enable(t.owner(),t.id());
    }
    VerifiedActor actor(UUID id){return new VerifiedActor(id,Instant.now().plusSeconds(300));}
    boolean visible(UUID manager,UUID tenant,UUID employee){
        return Boolean.TRUE.equals(new TransactionTemplate(tx).execute(s->hierarchy.isDirectReport(actor(manager),tenant,employee)));
    }
    @Test void ownerControlsDirectScopeAndVersionedTransfer(){
        var t=tenant();var owner=actor(t.owner());
        UUID a=member(t.org(),OrganizationMembershipEntity.Role.MANAGER);
        UUID b=member(t.org(),OrganizationMembershipEntity.Role.MANAGER);
        UUID e=member(t.org(),OrganizationMembershipEntity.Role.MEMBER);
        grantManager(t,a);grantManager(t,b);
        assertThat(hierarchy.setManager(owner,t.id(),e,a,0).rowVersion()).isEqualTo(1);
        assertThat(visible(a,t.id(),e)).isTrue();
        assertThat(visible(b,t.id(),e)).isFalse();
        assertThatThrownBy(()->hierarchy.setManager(owner,t.id(),e,b,0)).isInstanceOf(IllegalStateException.class);
        hierarchy.setManager(owner,t.id(),e,b,1);
        assertThat(visible(a,t.id(),e)).isFalse();
        assertThat(visible(b,t.id(),e)).isTrue();
        hierarchy.setManager(owner,t.id(),e,null,2);
        assertThat(visible(b,t.id(),e)).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_reporting_event WHERE tenant_id=? AND employee_id=?",Long.class,t.id(),e)).isEqualTo(3L);
    }
    @Test void rejectsCycleForeignManagerAndNonOwner(){
        var t=tenant();var other=tenant();var owner=actor(t.owner());
        UUID a=member(t.org(),OrganizationMembershipEntity.Role.MANAGER);
        UUID b=member(t.org(),OrganizationMembershipEntity.Role.MANAGER);
        hierarchy.setManager(owner,t.id(),a,b,0);
        assertThatThrownBy(()->hierarchy.setManager(owner,t.id(),b,a,0)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->hierarchy.setManager(owner,t.id(),b,other.owner(),0)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->hierarchy.setManager(actor(a),t.id(),b,null,0)).isInstanceOf(SecurityException.class);
    }
    @Test void membershipGenerationChangeDoesNotResurrectScope(){
        var t=tenant();var owner=actor(t.owner());
        UUID a=member(t.org(),OrganizationMembershipEntity.Role.MANAGER);
        UUID e=member(t.org(),OrganizationMembershipEntity.Role.MEMBER);
        grantManager(t,a);
        hierarchy.setManager(owner,t.id(),e,a,0);
        jdbc.update("UPDATE public.iam_org_membership SET status='SUSPENDED',row_version=row_version+1 WHERE organization_id=? AND user_id=?",t.org(),e);
        assertThat(visible(a,t.id(),e)).isFalse();
        jdbc.update("UPDATE public.iam_org_membership SET status='ACTIVE',row_version=row_version+1 WHERE organization_id=? AND user_id=?",t.org(),e);
        assertThat(visible(a,t.id(),e)).isFalse();
        hierarchy.setManager(owner,t.id(),e,a,1);
        assertThat(visible(a,t.id(),e)).isTrue();
    }
}
