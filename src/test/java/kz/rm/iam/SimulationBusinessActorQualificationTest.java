package kz.rm.iam;

import kz.rm.simulation.actor.*;
import kz.rm.simulation.adapter.iam.RealIamAdapter;
import kz.rm.simulation.engine.SimulationEngine;
import kz.rm.simulation.evidence.ActorActionJournal;
import kz.rm.simulation.evidence.ActorActionJournal.Outcome;
import kz.rm.storefront.StorefrontManagementService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class SimulationBusinessActorQualificationTest {
    @Autowired TenantAuthorization authorization;
    @Autowired TenantAccessStatusService access;
    @Autowired TenantRoleService roles;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired UserAccountRepository users;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired StorefrontManagementService storefront;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private static final DomainPermission WRITE = DomainPermission.STOREFRONT_OFFER_MANAGE;

    private record Tenant(UUID tenant, UUID org, UUID owner, UUID staff, UUID role) {}
    private UUID user(String label) {
        return users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "sim-"+label+"-"+UUID.randomUUID(), label)).getId();
    }
    private Tenant tenant() {
        var org = organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),"Simulation LLP","Simulation","KZ"));
        var w = workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(),org.getId()));
        UUID owner = user("owner"), staff = user("staff");
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org.getId(),owner,OrganizationMembershipEntity.Role.OWNER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org.getId(),staff,OrganizationMembershipEntity.Role.MEMBER));
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?",w.getId());
        var role = roles.createRole(owner,w.getId(),"SIM_WORKER","Simulation staff");
        roles.grant(owner,w.getId(),role.id(),WRITE);
        roles.assign(owner,w.getId(),staff,role.id());
        roles.enable(owner,w.getId());
        return new Tenant(w.getId(),org.getId(),owner,staff,role.id());
    }
    // Package-local synthetic credential fixture; does not qualify JWT/OIDC.
    private VerifiedActor credential(UUID id) { return new VerifiedActor(id,Instant.now().plusSeconds(300)); }
    private record Harness(SimulationEngine engine, ActorRegistry registry, RealIamAdapter iam, ActorActionJournal journal) {}
    private Harness harness(Tenant t, UUID... extraScopes) {
        var engine = new SimulationEngine(START,ZoneOffset.UTC,42);
        var registry = new ActorRegistry();
        var journal = new ActorActionJournal();
        var scopes = new HashSet<UUID>(Arrays.asList(extraScopes)); scopes.add(t.tenant());
        registry.register(new BusinessActor("staff",t.staff(),BusinessActor.Kind.SELLER,scopes),()->credential(t.staff()));
        registry.register(new BusinessActor("owner",t.owner(),BusinessActor.Kind.OWNER,Set.of(t.tenant())),()->credential(t.owner()));
        return new Harness(engine,registry,new RealIamAdapter(registry,authorization,manager,engine.clock(),journal),journal);
    }
    private String slug() { return "sim-"+UUID.randomUUID(); }
    private void create(Harness h, UUID tenant) {
        h.iam().command("staff",tenant,WRITE,"create",c->storefront.createDraft(c.credential(),c.tenant(),slug()));
    }
    private long count(UUID tenant) {
        return jdbc.queryForObject("SELECT count(*) FROM crm.store_front WHERE tenant_id=?",Long.class,tenant);
    }
    private long audit(UUID tenant) {
        return jdbc.queryForObject("SELECT count(*) FROM crm.audit_event WHERE tenant_id=? AND action_code='STOREFRONT_CREATED'",Long.class,tenant);
    }
    @Test void realPermissionCommitsAndAudits() {
        var t=tenant(); var h=harness(t);
        h.engine().schedule(START.plusSeconds(3600),"sale-setup",()->create(h,t.tenant()));
        h.engine().runUntil(START.plusSeconds(3600),1);
        assertEquals(1,count(t.tenant())); assertEquals(1,audit(t.tenant()));
        var entry=h.journal().entries().getFirst();
        assertEquals(Outcome.COMMITTED,entry.outcome()); assertEquals(START.plusSeconds(3600),entry.at());
        assertEquals(t.staff(),jdbc.queryForObject("SELECT actor_user_id FROM crm.audit_event WHERE tenant_id=? AND action_code='STOREFRONT_CREATED'",UUID.class,t.tenant()));
    }
    @Test void foreignTenantDeniedByRealIamEvenWhenScenarioDeclaresScope() {
        var a=tenant(); var b=tenant(); var h=harness(a,b.tenant());
        assertThrows(SecurityException.class,()->create(h,b.tenant()));
        assertEquals(0,count(b.tenant())); assertEquals(0,audit(b.tenant()));
        assertEquals(Outcome.DENIED,h.journal().entries().getFirst().outcome());
        create(h,a.tenant()); assertEquals(1,count(a.tenant()));
    }
    @Test void revokedGrantDeniesNextVirtualEvent() {
        var t=tenant(); var h=harness(t);
        h.engine().schedule(START,"revoke",()->h.iam().lifecycle("owner",t.tenant(),"revoke",
                c->roles.revoke(c.credential().userId(),c.tenant(),t.role(),WRITE)));
        h.engine().schedule(START.plusSeconds(1),"denied",()->assertThrows(SecurityException.class,()->create(h,t.tenant())));
        h.engine().runUntil(START.plusSeconds(1),2);
        assertEquals(0,count(t.tenant())); assertEquals(0,audit(t.tenant()));
        assertEquals(List.of(Outcome.COMMITTED,Outcome.DENIED),h.journal().entries().stream().map(ActorActionJournal.Entry::outcome).toList());
    }
    @Test void suspensionThenRestoreUsesRealLifecycleService() {
        var t=tenant(); var h=harness(t);
        h.iam().lifecycle("owner",t.tenant(),"suspend",c->access.suspendMember(c.credential(),c.tenant(),t.staff()));
        assertThrows(SecurityException.class,()->create(h,t.tenant()));
        assertEquals(0,count(t.tenant())); assertEquals(0,audit(t.tenant()));
        h.iam().lifecycle("owner",t.tenant(),"restore",c->access.restoreMember(c.credential(),c.tenant(),t.staff()));
        create(h,t.tenant());
        assertEquals(1,count(t.tenant())); assertEquals(1,audit(t.tenant()));
        assertEquals(List.of(Outcome.COMMITTED,Outcome.DENIED,Outcome.COMMITTED,Outcome.COMMITTED),
                h.journal().entries().stream().map(ActorActionJournal.Entry::outcome).toList());
    }
    @Test void injectedFailureRollsBackBusinessAndAudit() {
        var t=tenant(); var h=harness(t);
        assertThrows(IllegalStateException.class,()->h.iam().command("staff",t.tenant(),WRITE,"rollback",c->{
            storefront.createDraft(c.credential(),c.tenant(),slug()); throw new IllegalStateException("injected");
        }));
        assertEquals(0,count(t.tenant())); assertEquals(0,audit(t.tenant()));
        assertEquals(Outcome.FAILED,h.journal().entries().getFirst().outcome());
        create(h,t.tenant()); assertEquals(1,count(t.tenant()));
    }
    @Test void credentialSubstitutionAndUnknownAliasDenied() {
        var t=tenant(); var h=harness(t);
        h.registry().register(new BusinessActor("wrong",t.staff(),BusinessActor.Kind.SELLER,Set.of(t.tenant())),()->credential(t.owner()));
        assertThrows(SecurityException.class,()->h.registry().resolve("wrong",t.tenant()));
        assertThrows(SecurityException.class,()->h.registry().resolve("unknown",t.tenant()));
        assertThrows(SecurityException.class,()->h.registry().resolve("staff",UUID.randomUUID()));
        assertThrows(IllegalArgumentException.class,()->h.registry().register(new BusinessActor("staff",t.staff(),BusinessActor.Kind.SELLER,Set.of(t.tenant())),()->credential(t.staff())));
    }
    @Test void unsupportedPrincipalKindsCannotUseHumanAdapter() {
        var t=tenant(); var h=harness(t);
        for(var kind:List.of(BusinessActor.Kind.BUYER,BusinessActor.Kind.SYSTEM))
            assertThrows(IllegalArgumentException.class,()->h.registry().register(new BusinessActor(kind.name(),t.staff(),kind,Set.of(t.tenant())),()->credential(t.staff())));
    }
    @Test void ambientTransactionCannotProduceFalseCommitEvidence() {
        var t=tenant(); var h=harness(t);
        new TransactionTemplate(manager).executeWithoutResult(tx->assertThrows(IllegalStateException.class,()->create(h,t.tenant())));
        assertTrue(h.journal().entries().isEmpty()); assertEquals(0,count(t.tenant()));
    }
}
