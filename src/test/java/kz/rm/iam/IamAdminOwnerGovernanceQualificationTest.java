package kz.rm.iam;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
class IamAdminOwnerGovernanceQualificationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountRepository users;
    @Autowired PlatformAdminGovernanceService governance;
    @Autowired PlatformTenantBootstrapService provisioning;
    @Autowired TenantMemberEnrollmentService enrollment;
    @Autowired TenantOwnershipTransferService transfers;
    @Autowired PlatformTenantRecoveryService recovery;
    @Autowired TenantRoleService roles;
    @Autowired TenantAccessStatusService access;
    @Autowired TenantAuthorization authorization;
    @Autowired DataSource source;
    @Autowired PlatformTransactionManager transactionManager;

    private UUID user() {
        return users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "admin-owner-"+UUID.randomUUID(),"Verified actor")).getId();
    }

    private VerifiedActor actor(UUID id) {
        return new VerifiedActor(id,Instant.now().plusSeconds(300));
    }

    private UUID admin() {
        UUID id=user();
        jdbc.update("""
                INSERT INTO public.iam_global_role_assignment(id,user_id,role,granted_at)
                VALUES (?,?,'PLATFORM_ADMIN',?)
                """,UUID.randomUUID(),id,Timestamp.from(Instant.now()));
        return id;
    }

    private record Fixture(UUID admin,UUID owner,UUID staff,UUID tenant) {}
    private Fixture fixture() {
        UUID admin=admin(),owner=user(),staff=user(),tenant=UUID.randomUUID();
        provisioning.provision(actor(admin),tenant,owner,
                "Ownership LLP","Ownership","KZ");
        enrollment.invite(actor(owner),tenant,staff);
        enrollment.accept(actor(staff),tenant);
        return new Fixture(admin,owner,staff,tenant);
    }

    @Test @Transactional
    void firstAdminRequiresOfflineOneTimeSecretAndLocksBootstrapForever() throws Exception {
        // The bootstrap is tested in an isolated, rollback-only transaction. This
        // temporarily deactivates other synthetic admin fixtures, not actual data.
        jdbc.update("""
                DELETE FROM public.iam_global_role_assignment WHERE role='PLATFORM_ADMIN'
                """);
        UUID candidate=user();
        String secret="test-offline-setup-secret-"+UUID.randomUUID()+"-"+UUID.randomUUID();
        String digest=HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(secret.getBytes(StandardCharsets.UTF_8)));
        var enabled=new PlatformAdminGovernanceService(jdbc,true,digest);
        var disabled=new PlatformAdminGovernanceService(jdbc,false,digest);
        assertThatThrownBy(()->disabled.bootstrapFirstAdmin(actor(candidate),secret))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->enabled.bootstrapFirstAdmin(actor(candidate),"invalid"))
                .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_global_role_assignment
                WHERE user_id=? AND role='PLATFORM_ADMIN'
                """,Integer.class,candidate)).isZero();

        enabled.bootstrapFirstAdmin(actor(candidate),secret);
        assertThat(jdbc.queryForObject("""
                SELECT bootstrapped FROM public.iam_global_admin_guard WHERE id=1
                """,Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_global_role_event
                WHERE target_user_id=? AND action_code='ADMIN_BOOTSTRAPPED'
                """,Integer.class,candidate)).isEqualTo(1);
        assertThatThrownBy(()->enabled.bootstrapFirstAdmin(actor(candidate),secret))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->enabled.bootstrapFirstAdmin(actor(user()),secret))
                .isInstanceOf(SecurityException.class);
    }

    @Test void globalAdminCanGrantRevokeAndRestoreOtherAdminWithoutTenantAccess() {
        UUID admin=admin(),other=user();
        governance.grantAdmin(actor(admin),other);
        governance.grantAdmin(actor(admin),other);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_global_role_event
                WHERE actor_user_id=? AND target_user_id=? AND action_code='ADMIN_GRANTED'
                """,Integer.class,admin,other)).isEqualTo(1);
        assertThatThrownBy(()->governance.revokeAdmin(actor(other),other))
                .isInstanceOf(SecurityException.class);
        governance.revokeAdmin(actor(admin),other);
        governance.revokeAdmin(actor(admin),other);
        assertThatThrownBy(()->governance.grantAdmin(actor(other),user()))
                .isInstanceOf(SecurityException.class);
        governance.grantAdmin(actor(admin),other);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_global_role_event
                WHERE target_user_id=? AND action_code='ADMIN_GRANTED'
                """,Integer.class,other)).isEqualTo(2);
        assertThatThrownBy(()->governance.revokeAdmin(actor(admin),admin))
                .isInstanceOf(SecurityException.class);
    }

    @Test void ownerTransferRequiresActiveTargetAcceptanceAndIsAtomic() {
        Fixture f=fixture();
        assertThatThrownBy(()->transfers.requestTransfer(actor(f.staff()),f.tenant(),f.owner()))
                .isInstanceOf(SecurityException.class);
        var pending=transfers.requestTransfer(actor(f.owner()),f.tenant(),f.staff());
        assertThat(pending.state()).isEqualTo("PENDING");
        assertThat(transfers.requestTransfer(actor(f.owner()),f.tenant(),f.staff()).id())
                .isEqualTo(pending.id());
        assertThatThrownBy(()->transfers.acceptTransfer(actor(f.owner()),f.tenant(),pending.id()))
                .isInstanceOf(SecurityException.class);
        authorization.require(f.owner(),f.tenant(),DomainPermission.TENANT_RBAC_MANAGE);
        assertThatThrownBy(()->authorization.require(f.staff(),f.tenant(),
                DomainPermission.TENANT_RBAC_MANAGE)).isInstanceOf(SecurityException.class);

        var accepted=transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id());
        assertThat(accepted.state()).isEqualTo("ACCEPTED");
        var decision=jdbc.queryForObject("SELECT decided_at FROM public.iam_owner_transfer_request WHERE tenant_id=?",Timestamp.class,f.tenant());
        var expiry=jdbc.queryForObject("SELECT expires_at FROM public.iam_owner_transfer_request WHERE tenant_id=?",Timestamp.class,f.tenant());
        assertThat(decision).isNotNull().isBefore(expiry);
        assertThat(transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id()).state())
                .isEqualTo("ACCEPTED");
        authorization.require(f.staff(),f.tenant(),DomainPermission.TENANT_RBAC_MANAGE);
        assertThatThrownBy(()->authorization.require(f.owner(),f.tenant(),
                DomainPermission.TENANT_RBAC_MANAGE)).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_org_membership m
                JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                WHERE w.id=? AND m.role='OWNER' AND m.status='ACTIVE'
                """,Integer.class,f.tenant())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='OWNER_TRANSFER_ACCEPTED'
                """,Integer.class,f.tenant())).isEqualTo(1);
        assertThatThrownBy(()->transfers.cancelTransfer(actor(f.owner()),f.tenant(),pending.id()))
                .isInstanceOf(SecurityException.class);
    }

    @Test void cancellationExpirationAndForeignTargetsNeverTransferOwnership() {
        Fixture f=fixture();
        UUID outsider=user();
        assertThatThrownBy(()->transfers.requestTransfer(actor(f.owner()),f.tenant(),outsider))
                .isInstanceOf(SecurityException.class);
        var pending=transfers.requestTransfer(actor(f.owner()),f.tenant(),f.staff());
        transfers.cancelTransfer(actor(f.owner()),f.tenant(),pending.id());
        transfers.cancelTransfer(actor(f.owner()),f.tenant(),pending.id());
        assertThatThrownBy(()->transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id()))
                .isInstanceOf(SecurityException.class);

        var next=transfers.requestTransfer(actor(f.owner()),f.tenant(),f.staff());
        // Simulate an expired but structurally valid pending request.
        // Both timestamps must preserve the DB check expires_at > requested_at.
        jdbc.update("""
                UPDATE public.iam_owner_transfer_request
                SET requested_at=?,expires_at=?
                WHERE tenant_id=?
                """,Timestamp.from(Instant.now().minusSeconds(48*3600)),
                Timestamp.from(Instant.now().minusSeconds(24*3600)),f.tenant());
        assertThatThrownBy(()->transfers.acceptTransfer(actor(f.staff()),f.tenant(),next.id()))
                .isInstanceOf(SecurityException.class);
        authorization.require(f.owner(),f.tenant(),DomainPermission.TENANT_RBAC_MANAGE);
        assertThatThrownBy(()->authorization.require(f.staff(),f.tenant(),
                DomainPermission.TENANT_RBAC_MANAGE)).isInstanceOf(SecurityException.class);
    }

    @Test void emergencyRecoveryOnlyWithZeroActiveOwnersAndVerifiedTenantEmployee() {
        Fixture f=fixture();
        assertThatThrownBy(()->recovery.recoverOwner(actor(f.admin()),f.tenant(),f.staff(),"INCIDENT_2026_RM"))
                .isInstanceOf(SecurityException.class);
        UUID outsider=user();
        // Legacy broken/imported state is simulated only in test; normal services
        // prohibit suspension of the last OWNER or account suspension of an OWNER.
        jdbc.update("""
                UPDATE public.iam_org_membership SET status='SUSPENDED'
                WHERE user_id=? AND role='OWNER'
                """,f.owner());
        assertThatThrownBy(()->recovery.recoverOwner(actor(f.admin()),f.tenant(),outsider,"INCIDENT_2026_RM"))
                .isInstanceOf(SecurityException.class);
        recovery.recoverOwner(actor(f.admin()),f.tenant(),f.staff(),"INCIDENT_2026_RM");
        authorization.require(f.staff(),f.tenant(),DomainPermission.TENANT_RBAC_MANAGE);
        assertThatThrownBy(()->authorization.require(f.admin(),f.tenant(),
                DomainPermission.TENANT_RBAC_MANAGE)).isInstanceOf(SecurityException.class);
        access.restoreMember(actor(f.staff()),f.tenant(),f.owner());
        assertThatThrownBy(()->authorization.require(f.owner(),f.tenant(),
                DomainPermission.TENANT_RBAC_MANAGE)).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_org_membership m
                JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                WHERE w.id=? AND m.role='OWNER' AND m.status='ACTIVE'
                """,Integer.class,f.tenant())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='OWNER_RECOVERED'
                """,Integer.class,f.tenant())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT reason_code FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='OWNER_RECOVERED'
                """,String.class,f.tenant())).isEqualTo("INCIDENT_2026_RM");
    }

    @Test void twoConcurrentAcceptsAreIdempotentAndKeepOneOwner() throws Exception {
        Fixture f=fixture();
        var pending=transfers.requestTransfer(actor(f.owner()),f.tenant(),f.staff());
        var start=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            var a=executor.submit(()->{
                start.await(5,TimeUnit.SECONDS);
                return transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id()).state();
            });
            var b=executor.submit(()->{
                start.await(5,TimeUnit.SECONDS);
                return transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id()).state();
            });
            start.countDown();
            assertThat(a.get(20,TimeUnit.SECONDS)).isEqualTo("ACCEPTED");
            assertThat(b.get(20,TimeUnit.SECONDS)).isEqualTo("ACCEPTED");
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='OWNER_TRANSFER_ACCEPTED'
                """,Integer.class,f.tenant())).isEqualTo(1);
    }

    @Test void postgresAuditGlobalRoleEventsAreImmutable() throws Exception {
        try(var connection=source.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                    .toLowerCase().contains("postgresql"));
        }
        UUID admin=admin(),staff=user();
        governance.grantAdmin(actor(admin),staff);
        assertThatThrownBy(()->jdbc.update("""
                DELETE FROM public.iam_global_role_event WHERE target_user_id=?
                """,staff)).isInstanceOf(Exception.class);
    }

    @Test void successorSuspendedAfterTransferRequestCannotBecomeOwner() {
        Fixture f=fixture();
        var request=transfers.requestTransfer(actor(f.owner()),f.tenant(),f.staff());
        access.suspendMember(actor(f.owner()),f.tenant(),f.staff());
        assertThatThrownBy(()->transfers.acceptTransfer(actor(f.staff()),f.tenant(),request.id()))
                .isInstanceOf(SecurityException.class);
        authorization.require(f.owner(),f.tenant(),DomainPermission.TENANT_RBAC_MANAGE);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='OWNER_TRANSFER_ACCEPTED'
                """,Integer.class,f.tenant())).isZero();
    }

    @Test void recoveredOwnerMayRestoreSuspendedOrganization() {
        Fixture f=fixture();
        // Simulated exceptional legacy state, never reachable through normal
        // last-OWNER guard. An administrator cannot open CRM via this recovery.
        jdbc.update("""
                UPDATE public.iam_org_membership
                SET status='SUSPENDED' WHERE user_id=? AND role='OWNER'
                """,f.owner());
        jdbc.update("""
                UPDATE public.iam_workspace SET status='SUSPENDED' WHERE id=?
                """,f.tenant());
        recovery.recoverOwner(actor(f.admin()),f.tenant(),f.staff(),"INCIDENT_2026_RM");
        assertThatThrownBy(()->authorization.require(f.staff(),f.tenant(),
                DomainPermission.TENANT_RBAC_MANAGE)).isInstanceOf(SecurityException.class);
        access.restoreTenant(actor(f.staff()),f.tenant());
        authorization.require(f.staff(),f.tenant(),DomainPermission.TENANT_RBAC_MANAGE);
        assertThatThrownBy(()->authorization.require(f.admin(),f.tenant(),
                DomainPermission.CRM_READ)).isInstanceOf(SecurityException.class);
    }

    @Test void concurrentEmergencyRecoveryAdmitsOnlyOneOwner() throws Exception {
        Fixture f=fixture();
        UUID otherEmployee=user(),secondAdmin=admin();
        enrollment.invite(actor(f.owner()),f.tenant(),otherEmployee);
        enrollment.accept(actor(otherEmployee),f.tenant());
        jdbc.update("""
                UPDATE public.iam_org_membership SET status='SUSPENDED'
                WHERE user_id=? AND role='OWNER'
                """,f.owner());
        var begin=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{
                begin.await(5,TimeUnit.SECONDS);
                try { recovery.recoverOwner(actor(f.admin()),f.tenant(),f.staff(),"INCIDENT_2026_RM"); return true; }
                catch(SecurityException conflict) { return false; }
            });
            var b=pool.submit(()->{
                begin.await(5,TimeUnit.SECONDS);
                try { recovery.recoverOwner(actor(secondAdmin),f.tenant(),otherEmployee,"INCIDENT_2026_RM"); return true; }
                catch(SecurityException conflict) { return false; }
            });
            begin.countDown();
            assertThat((a.get(20,TimeUnit.SECONDS)?1:0)
                    +(b.get(20,TimeUnit.SECONDS)?1:0)).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='OWNER_RECOVERED'
                """,Integer.class,f.tenant())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_org_membership m
                JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                WHERE w.id=? AND m.status='ACTIVE' AND m.role='OWNER'
                """,Integer.class,f.tenant())).isEqualTo(1);
    }

    @Test @Transactional
    void initialAdminBootstrapRejectsPreviouslyRevokedGlobalRole() throws Exception {
        UUID candidate=user(),previous=user();
        String secret="different-offline-secret-"+UUID.randomUUID()+"-"+UUID.randomUUID();
        String digest=HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(secret.getBytes(StandardCharsets.UTF_8)));
        jdbc.update("""
                INSERT INTO public.iam_global_role_assignment
                  (id,user_id,role,granted_at,revoked_at)
                VALUES (?,?,'PLATFORM_ADMIN',?,?)
                """,UUID.randomUUID(),previous,
                Timestamp.from(Instant.now().minusSeconds(7200)),
                Timestamp.from(Instant.now().minusSeconds(3600)));
        var configured=new PlatformAdminGovernanceService(jdbc,true,digest);
        assertThatThrownBy(()->configured.bootstrapFirstAdmin(actor(candidate),secret))
                .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT bootstrapped FROM public.iam_global_admin_guard WHERE id=1
                """,Boolean.class)).isFalse();
    }


    @Test void emergencyRecoveryCannotElevatePlatformAdminToOwnTenantOwner() {
        Fixture f=fixture();
        enrollment.invite(actor(f.owner()),f.tenant(),f.admin());
        enrollment.accept(actor(f.admin()),f.tenant());
        jdbc.update("""
                UPDATE public.iam_org_membership
                SET status='SUSPENDED' WHERE user_id=? AND role='OWNER'
                """,f.owner());
        assertThatThrownBy(()->recovery.recoverOwner(actor(f.admin()),f.tenant(),
                f.admin(),"INCIDENT_2026_RM")).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT role FROM public.iam_org_membership m
                JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                WHERE w.id=? AND m.user_id=?
                """,String.class,f.tenant(),f.admin())).isEqualTo("MEMBER");
    }

    @Test void recoveryCancelsAndAuditsOutstandingOwnerTransfer() {
        Fixture f=fixture();
        UUID replacement=user();
        enrollment.invite(actor(f.owner()),f.tenant(),replacement);
        enrollment.accept(actor(replacement),f.tenant());
        var requested=transfers.requestTransfer(actor(f.owner()),f.tenant(),f.staff());
        jdbc.update("""
                UPDATE public.iam_org_membership SET status='SUSPENDED'
                WHERE user_id=? AND role='OWNER'
                """,f.owner());
        recovery.recoverOwner(actor(f.admin()),f.tenant(),replacement,"INCIDENT_2026_RM");
        assertThat(jdbc.queryForObject("""
                SELECT state FROM public.iam_owner_transfer_request WHERE tenant_id=?
                """,String.class,f.tenant())).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND target_user_id=? AND action_code='OWNER_TRANSFER_CANCELLED'
                  AND reason_code='INCIDENT_2026_RM'
                """,Integer.class,f.tenant(),f.staff())).isEqualTo(1);
        assertThatThrownBy(()->transfers.acceptTransfer(actor(f.staff()),f.tenant(),requested.id()))
                .isInstanceOf(SecurityException.class);
        authorization.require(replacement,f.tenant(),DomainPermission.TENANT_RBAC_MANAGE);
    }



    private void xdRequirePostgres() throws Exception {
        try(var connection=source.getConnection()){
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                    .toLowerCase(java.util.Locale.ROOT).contains("postgresql"));
        }
    }

    private record OwnershipFootprint(
            java.util.List<java.util.Map<String,Object>> memberships,
            java.util.List<java.util.Map<String,Object>> request,
            java.util.List<java.util.Map<String,Object>> events) {}

    // Independent SQL oracle: preserve versions, timestamps, actors and request identity.
    private OwnershipFootprint xdFootprint(Fixture f) {
        return new OwnershipFootprint(
                jdbc.queryForList("""
                        SELECT m.user_id,m.role,m.status,m.row_version
                        FROM public.iam_org_membership m
                        JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                        WHERE w.id=? ORDER BY m.user_id
                        """,f.tenant()),
                jdbc.queryForList("""
                        SELECT request_id,from_user_id,to_user_id,state,requested_at,expires_at,
                               decided_at,row_version
                        FROM public.iam_owner_transfer_request WHERE tenant_id=?
                        """,f.tenant()),
                jdbc.queryForList("""
                        SELECT id,actor_user_id,action_code,target_user_id,occurred_at,reason_code
                        FROM public.iam_tenant_rbac_event WHERE tenant_id=? ORDER BY id
                        """,f.tenant()));
    }

    private void xdAssertOwnership(Fixture f,UUID expectedOwner,UUID requestId,String state,
                                   int accepted,int cancelled,int recovered) {
        assertThat(jdbc.query("""
                SELECT m.user_id FROM public.iam_org_membership m
                JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                JOIN public.iam_user_account u ON u.id=m.user_id
                WHERE w.id=? AND m.role='OWNER' AND m.status='ACTIVE' AND u.status='ACTIVE'
                """,(rs,n)->rs.getObject(1,UUID.class),f.tenant())).containsExactly(expectedOwner);
        assertThat(jdbc.queryForObject("""
                SELECT state FROM public.iam_owner_transfer_request
                WHERE tenant_id=? AND request_id=?
                """,String.class,f.tenant(),requestId)).isEqualTo(state);
        assertThat(xdEvents(f,"OWNER_TRANSFER_REQUESTED")).isEqualTo(1);
        assertThat(xdEvents(f,"OWNER_TRANSFER_ACCEPTED")).isEqualTo(accepted);
        assertThat(xdEvents(f,"OWNER_TRANSFER_CANCELLED")).isEqualTo(cancelled);
        assertThat(xdEvents(f,"OWNER_RECOVERED")).isEqualTo(recovered);
    }

    private int xdEvents(Fixture f,String action) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code=?
                """,Integer.class,f.tenant(),action);
    }

    private static void xdAwait(CountDownLatch latch) {
        try{
            if(!latch.await(20,TimeUnit.SECONDS))throw new IllegalStateException("XD_OWNER_BARRIER_TIMEOUT");
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // The winning command has returned inside its still-open transaction.
    // Prove the competing connection actually waits on that transaction.
    // An unrelated timeout, deadlock or exception is not accepted as denial.
    private void xdOwnershipRace(Runnable firstCommand,Runnable secondCommand) throws Exception {
        var tx=new TransactionTemplate(transactionManager);
        var held=new CountDownLatch(1);var release=new CountDownLatch(1);
        var holderPid=new java.util.concurrent.CompletableFuture<Integer>();
        var waiterPid=new java.util.concurrent.CompletableFuture<Integer>();
        try(var pool=Executors.newFixedThreadPool(2)){
            try{
                var first=pool.submit(()->tx.execute(s->{
                    holderPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    firstCommand.run();
                    held.countDown();
                    xdAwait(release);
                    return true;
                }));
                assertThat(held.await(10,TimeUnit.SECONDS)).as("winner admitted before commit").isTrue();
                var second=pool.submit(()->tx.execute(s->{
                    waiterPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    secondCommand.run();
                    return true;
                }));
                int holder=holderPid.get(5,TimeUnit.SECONDS),waiter=waiterPid.get(5,TimeUnit.SECONDS);
                assertThat(holder).isNotEqualTo(waiter);
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
                boolean blocked=false;
                while(System.nanoTime()<deadline){
                    blocked=Boolean.TRUE.equals(jdbc.queryForObject(
                            "SELECT CAST(? AS INTEGER)=ANY(pg_blocking_pids(?))",
                            Boolean.class,holder,waiter));
                    if(blocked)break;
                    if(second.isDone())break;
                    Thread.sleep(20);
                }
                assertThat(blocked).as("actual PostgreSQL owner-command lock wait").isTrue();
                release.countDown();
                assertThat(first.get(20,TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(()->second.get(20,TimeUnit.SECONDS))
                        .isInstanceOf(java.util.concurrent.ExecutionException.class)
                        .hasCauseInstanceOf(SecurityException.class);
            }finally{release.countDown();}
        }
    }

    @Test void xdOwnershipPostgresAcceptAndCancelSerializeBothCommitOrders() throws Exception {
        xdRequirePostgres();
        for(boolean acceptFirst:new boolean[]{true,false}){
            Fixture f=fixture();
            var pending=transfers.requestTransfer(actor(f.owner()),f.tenant(),f.staff());
            Runnable accept=()->transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id());
            Runnable cancel=()->transfers.cancelTransfer(actor(f.owner()),f.tenant(),pending.id());
            xdOwnershipRace(acceptFirst?accept:cancel,acceptFirst?cancel:accept);
            xdAssertOwnership(f,acceptFirst?f.staff():f.owner(),pending.id(),
                    acceptFirst?"ACCEPTED":"CANCELLED",acceptFirst?1:0,acceptFirst?0:1,0);
            var committed=xdFootprint(f);
            if(acceptFirst)assertThat(transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id()).state())
                    .isEqualTo("ACCEPTED");
            else transfers.cancelTransfer(actor(f.owner()),f.tenant(),pending.id());
            assertThat(xdFootprint(f)).isEqualTo(committed);
        }
    }

    @Test void xdOwnershipPostgresAcceptAndSuccessorSuspensionSerializeBothCommitOrders() throws Exception {
        xdRequirePostgres();
        for(boolean acceptFirst:new boolean[]{true,false}){
            Fixture f=fixture();
            var pending=transfers.requestTransfer(actor(f.owner()),f.tenant(),f.staff());
            Runnable accept=()->transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id());
            Runnable suspend=()->access.suspendMember(actor(f.owner()),f.tenant(),f.staff());
            xdOwnershipRace(acceptFirst?accept:suspend,acceptFirst?suspend:accept);
            xdAssertOwnership(f,acceptFirst?f.staff():f.owner(),pending.id(),
                    acceptFirst?"ACCEPTED":"PENDING",acceptFirst?1:0,0,0);
            assertThat(xdEvents(f,"MEMBER_SUSPENDED")).isEqualTo(acceptFirst?0:1);
            assertThat(jdbc.queryForObject("""
                    SELECT m.status FROM public.iam_org_membership m
                    JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                    WHERE w.id=? AND m.user_id=?
                    """,String.class,f.tenant(),f.staff())).isEqualTo(acceptFirst?"ACTIVE":"SUSPENDED");
            if(!acceptFirst){
                var blocked=xdFootprint(f);
                assertThatThrownBy(()->transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id()))
                        .isInstanceOf(SecurityException.class);
                assertThat(xdFootprint(f)).isEqualTo(blocked);
                access.restoreMember(actor(f.owner()),f.tenant(),f.staff());
                assertThat(transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id()).state())
                        .isEqualTo("ACCEPTED");
                xdAssertOwnership(f,f.staff(),pending.id(),"ACCEPTED",1,0,0);
            }
        }
    }

    @Test void xdOwnershipRollbackAfterAcceptancePreservesWholeFootprintAndAllowsRetry() {
        Fixture f=fixture();
        var pending=transfers.requestTransfer(actor(f.owner()),f.tenant(),f.staff());
        var before=xdFootprint(f);
        new TransactionTemplate(transactionManager).executeWithoutResult(s->{
            assertThat(transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id()).state())
                    .isEqualTo("ACCEPTED");
            xdAssertOwnership(f,f.staff(),pending.id(),"ACCEPTED",1,0,0);
            s.setRollbackOnly();
        });
        assertThat(xdFootprint(f)).isEqualTo(before);
        xdAssertOwnership(f,f.owner(),pending.id(),"PENDING",0,0,0);
        assertThat(transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id()).state())
                .isEqualTo("ACCEPTED");
        xdAssertOwnership(f,f.staff(),pending.id(),"ACCEPTED",1,0,0);
        var committed=xdFootprint(f);
        transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id());
        assertThat(xdFootprint(f)).isEqualTo(committed);
    }

    @Test void xdOwnershipPostgresDemotionFailureAfterPromotionRollsBackEveryEffect() throws Exception {
        xdRequirePostgres();
        Fixture f=fixture();
        var pending=transfers.requestTransfer(actor(f.owner()),f.tenant(),f.staff());
        var before=xdFootprint(f);
        UUID org=jdbc.queryForObject("SELECT organization_id FROM public.iam_workspace WHERE id=?",
                UUID.class,f.tenant());
        String suffix=UUID.randomUUID().toString().replace("-","");
        String fn="xd_owner_fault_"+suffix,trigger="xd_owner_trg_"+suffix;
        // Fixture-scoped trigger proves promotion was visible to the failing
        // transaction before injecting failure at the following demotion.
        jdbc.execute("""
                CREATE FUNCTION public.%s() RETURNS trigger LANGUAGE plpgsql AS $xd_owner$
                BEGIN
                  IF OLD.organization_id='%s'::uuid AND OLD.user_id='%s'::uuid
                     AND OLD.role='OWNER' AND NEW.role='MEMBER' THEN
                    IF NOT EXISTS (SELECT 1 FROM public.iam_org_membership
                      WHERE organization_id=OLD.organization_id AND user_id='%s'::uuid
                        AND role='OWNER' AND status='ACTIVE') THEN
                      RAISE EXCEPTION 'XD_OWNER_PROMOTION_NOT_OBSERVED';
                    END IF;
                    RAISE EXCEPTION 'XD_OWNER_DEMOTION_FAULT';
                  END IF;
                  RETURN NEW;
                END;
                $xd_owner$
                """.formatted(fn,org,f.owner(),f.staff()));
        try{
            jdbc.execute("CREATE TRIGGER "+trigger+" BEFORE UPDATE ON public.iam_org_membership "+
                    "FOR EACH ROW EXECUTE FUNCTION public."+fn+"()");
            assertThatThrownBy(()->transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id()))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class)
                    .hasStackTraceContaining("XD_OWNER_DEMOTION_FAULT");
            assertThat(xdFootprint(f)).isEqualTo(before);
            xdAssertOwnership(f,f.owner(),pending.id(),"PENDING",0,0,0);
        }finally{
            jdbc.execute("DROP TRIGGER IF EXISTS "+trigger+" ON public.iam_org_membership");
            jdbc.execute("DROP FUNCTION IF EXISTS public."+fn+"()");
        }
        assertThat(transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id()).state())
                .isEqualTo("ACCEPTED");
        xdAssertOwnership(f,f.staff(),pending.id(),"ACCEPTED",1,0,0);
    }

    @Test void xdOwnershipPostgresNormalTransferAndEmergencyRecoveryRespectOwnerFence() throws Exception {
        xdRequirePostgres();
        for(boolean normalFirst:new boolean[]{true,false}){
            Fixture f=fixture();
            UUID replacement=user();
            enrollment.invite(actor(f.owner()),f.tenant(),replacement);
            enrollment.accept(actor(replacement),f.tenant());
            var pending=transfers.requestTransfer(actor(f.owner()),f.tenant(),f.staff());
            if(!normalFirst){
                // Exceptional imported-state fixture: normal IAM commands do not
                // permit removal of the last eligible owner.
                jdbc.update("""
                        UPDATE public.iam_org_membership SET status='SUSPENDED'
                        WHERE user_id=? AND organization_id=(SELECT organization_id
                          FROM public.iam_workspace WHERE id=?) AND role='OWNER'
                        """,f.owner(),f.tenant());
            }
            Runnable accept=()->transfers.acceptTransfer(actor(f.staff()),f.tenant(),pending.id());
            Runnable recover=()->recovery.recoverOwner(actor(f.admin()),f.tenant(),replacement,"XD_OWNER_INCIDENT");
            xdOwnershipRace(normalFirst?accept:recover,normalFirst?recover:accept);
            xdAssertOwnership(f,normalFirst?f.staff():replacement,pending.id(),
                    normalFirst?"ACCEPTED":"CANCELLED",normalFirst?1:0,normalFirst?0:1,normalFirst?0:1);
            assertThat(xdEvents(f,"OWNER_DEMOTED_BY_RECOVERY")).isEqualTo(normalFirst?0:1);
            if(!normalFirst){
                access.restoreMember(actor(replacement),f.tenant(),f.owner());
                xdAssertOwnership(f,replacement,pending.id(),"CANCELLED",0,1,1);
            }
            assertThatThrownBy(()->authorization.require(f.admin(),f.tenant(),DomainPermission.TENANT_RBAC_MANAGE))
                    .isInstanceOf(SecurityException.class);
        }
    }

    @Test void tcrud04RevokedPlatformAdministratorCannotProvisionTenantOrRecoverOwner() {
        UUID revokedAdmin=admin(),activeAdmin=admin(),eligibleOwner=user();
        UUID blockedTenant=UUID.randomUUID();
        governance.revokeAdmin(actor(activeAdmin),revokedAdmin);
        assertThatThrownBy(()->provisioning.provision(actor(revokedAdmin),blockedTenant,
                eligibleOwner,"Blocked LLP","Blocked","KZ"))
                .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM public.iam_workspace WHERE id=?",
                Integer.class,blockedTenant)).isZero();
        assertThatThrownBy(()->provisioning.provision(null,blockedTenant,
                eligibleOwner,"Blocked LLP","Blocked","KZ"))
                .isInstanceOf(SecurityException.class);

        UUID tenant=UUID.randomUUID(),owner=user(),staff=user();
        provisioning.provision(actor(activeAdmin),tenant,owner,"Owned LLP","Owned","KZ");
        enrollment.invite(actor(owner),tenant,staff);
        enrollment.accept(actor(staff),tenant);
        assertThatThrownBy(()->recovery.recoverOwner(actor(revokedAdmin),tenant,staff,
                "INCIDENT_2026_RM"))
                .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_org_membership m
                JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                WHERE w.id=? AND m.user_id=? AND m.role='OWNER'
                """,Integer.class,tenant,owner)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='OWNER_RECOVERED'
                """,Integer.class,tenant)).isZero();
    }


    @Test void reciprocalAdminRevocationSerializesWithoutDeadlock() throws Exception {
        xdRequirePostgres();
        UUID a=admin(),b=admin();
        xdOwnershipRace(()->governance.revokeAdmin(actor(a),b),
            ()->governance.revokeAdmin(actor(b),a));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_global_role_assignment WHERE user_id=? AND revoked_at IS NULL",Long.class,a)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_global_role_assignment WHERE user_id=? AND revoked_at IS NULL",Long.class,b)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_global_role_event WHERE actor_user_id=? AND target_user_id=? AND action_code='ADMIN_REVOKED'",Long.class,a,b)).isEqualTo(1L);
    }
}
