package kz.rm.evt;

import kz.rm.iam.*;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class AuthorizedPlacedPreviewQualificationTest {
    @Autowired EvtPreviewAdmission admission;
    @Autowired AuthorizedPlacedPreviewService previews;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired UserAccountRepository users;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    @Autowired DataSource dataSource;

    record Fixture(UUID tenant, VerifiedActor owner, VerifiedActor operator, UUID recipient,
                   UUID recipientRole, UUID operatorRole) {}
    private UUID user(UUID org, OrganizationMembershipEntity.Role role) {
        UUID id = users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "evt-"+UUID.randomUUID(), "EVT test")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(), org, id, role));
        return id;
    }
    private Fixture setup() throws Exception {
        UUID org = organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),
                "EVT test LLP", "EVT test", "KZ")).getId();
        UUID tenant = workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(), org)).getId();
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?", tenant);
        UUID ownerId = user(org, OrganizationMembershipEntity.Role.OWNER);
        UUID operatorId = user(org, OrganizationMembershipEntity.Role.MEMBER);
        UUID recipient = user(org, OrganizationMembershipEntity.Role.MEMBER);
        try (var issuer = new JourneySignedActorFixture()) {
            var owner = issuer.resolve(jdbc, users, ownerId);
            var operator = issuer.resolve(jdbc, users, operatorId);
            UUID opRole = roles.createRole(owner, tenant, "EVT_OPERATOR", "EVT operator").id();
            UUID recipientRole = roles.createRole(owner, tenant, "EVT_RECIPIENT", "EVT recipient").id();
            roles.grant(owner, tenant, opRole, DomainPermission.EVT_PREVIEW);
            roles.grant(owner, tenant, opRole, DomainPermission.SALES_ORDER_READ);
            roles.grant(owner, tenant, recipientRole, DomainPermission.SALES_ORDER_READ);
            roles.assign(owner, tenant, operatorId, opRole);
            roles.assign(owner, tenant, recipient, recipientRole);
            var tx = new TransactionTemplate(manager);
            assertThrows(SecurityException.class, () -> tx.execute(s ->
                    admission.require(operator, tenant, recipient))); // no legacy fallback
            roles.enable(owner, tenant);
            return new Fixture(tenant, owner, operator, recipient, recipientRole, opRole);
        }
    }
    private PlacedNotificationPolicy policy(Fixture f) {
        return new PlacedNotificationPolicy(new PlacedNotificationRule.Draft(f.tenant(), UUID.randomUUID(),
                1, new PlacedNotificationRule.AllPlaced(), Set.of(f.recipient())),
                PlacedNotificationPolicy.TemplateRevision.compile(f.tenant(), UUID.randomUUID(), 1, "{{order.id}}"));
    }
    @Test void explicitGrantsAndTransactionBoundPermit() throws Exception {
        Fixture f=setup();
        var tx=new TransactionTemplate(manager);
        var permit=tx.execute(s -> {
            var p=admission.require(f.operator(),f.tenant(),f.recipient());
            p.assertCurrent(f.tenant(),f.recipient());
            assertThrows(SecurityException.class,()->p.assertCurrent(f.tenant(),UUID.randomUUID()));
            return p;
        });
        assertNotNull(permit);
        assertThrows(SecurityException.class,()->permit.assertCurrent(f.tenant(),f.recipient()));
        assertThrows(SecurityException.class,()->tx.execute(s->admission.require(f.owner(),f.tenant(),f.recipient())));
        assertThrows(SecurityException.class,()->tx.execute(s->admission.require(f.operator(),UUID.randomUUID(),f.recipient())));
        assertThrows(SecurityException.class,()->tx.execute(s->admission.require(f.operator(),f.tenant(),UUID.randomUUID())));
        assertThrows(SecurityException.class,()->previews.preview(f.operator(),f.tenant(),policy(f),UUID.randomUUID(),f.recipient()));
        roles.revoke(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_PREVIEW);
        assertThrows(SecurityException.class,()->tx.execute(s->admission.require(f.operator(),f.tenant(),f.recipient())));
    }

    private static void await(CountDownLatch latch) {
        try { if(!latch.await(15,TimeUnit.SECONDS)) throw new AssertionError("latch timeout"); }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
    }
    private void pgOnly() throws Exception {
        try(var c=dataSource.getConnection()) {
            Assumptions.assumeTrue(c.getMetaData().getDatabaseProductName().toLowerCase(java.util.Locale.ROOT)
                    .contains("postgresql"), "EVT_POSTGRESQL_REQUIRED");
        }
    }
    private void race(boolean revokeFirst, boolean suspend) throws Exception {
        Fixture f=setup();
        var tx=new TransactionTemplate(manager);
        var held=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var started=new CountDownLatch(1);
        Runnable change=()->{
            if(suspend) jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",f.recipient());
            else roles.revoke(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        };
        try(var pool=Executors.newFixedThreadPool(2)) {
            Future<Boolean> first=pool.submit(()->tx.execute(s->{
                if(revokeFirst) change.run();
                else admission.require(f.operator(),f.tenant(),f.recipient());
                held.countDown(); await(release); return true;
            }));
            await(held);
            Future<Boolean> second=pool.submit(()->{
                started.countDown();
                try { return tx.execute(s->{
                    if(revokeFirst) admission.require(f.operator(),f.tenant(),f.recipient());
                    else change.run();
                    return true;
                }); } catch(SecurityException denied) { return false; }
            });
            try {
                await(started);
                assertThrows(TimeoutException.class,()->second.get(250,TimeUnit.MILLISECONDS));
            } finally { release.countDown(); }
            assertTrue(first.get(20,TimeUnit.SECONDS));
            assertEquals(!revokeFirst,second.get(20,TimeUnit.SECONDS));
        }
        assertThrows(SecurityException.class,()->tx.execute(s->admission.require(f.operator(),f.tenant(),f.recipient())));
    }
    @Test void recipientGrantRevocationAfterAdmissionPg() throws Exception { pgOnly(); race(false,false); }
    @Test void recipientGrantRevocationBeforeAdmissionPg() throws Exception { pgOnly(); race(true,false); }
    @Test void recipientSuspensionAfterAdmissionPg() throws Exception { pgOnly(); race(false,true); }
    @Test void recipientSuspensionBeforeAdmissionPg() throws Exception { pgOnly(); race(true,true); }
}
