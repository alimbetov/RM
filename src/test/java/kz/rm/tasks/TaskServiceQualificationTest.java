package kz.rm.tasks;

import kz.rm.iam.*;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
class TaskServiceQualificationTest {
    @Autowired TaskService tasks;
    @Autowired ReportingHierarchyService hierarchy;
    @Autowired TaskCrmFollowupService followups;
    @Autowired kz.rm.crm.AuthenticatedCrmCommands bsrCustomers;
    @Autowired kz.rm.crm.CrmInteractionService bsrInteractions;
    @Autowired TaskCrmReconciliationService reconciliation;
    @Autowired TaskReconciliationSnapshotService snapshots;
    @Autowired UserAccountRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired TenantAccessStatusService tenantAccessStatus;
    @Autowired GlobalAccountStatusService globalAccountStatus;
    @Autowired TenantEmployeeSeparationService separation;
    @Autowired TenantMemberEnrollmentService enrollment;
    @Autowired EmployeeResponsibilityRecoveryService recovery;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;

    private record Tenant(UUID id, VerifiedActor manager,VerifiedActor staff,UUID orgId,VerifiedActor owner) {}

    private VerifiedActor verified(UUID user) {
        String subject=jdbc.queryForObject("""
            SELECT external_subject FROM public.iam_user_account WHERE id=?
            """,String.class,user);
        JwtDecoder decoder=token->Jwt.withTokenValue(token)
            .header("alg","RS256").subject(subject).issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(600)).build();
        return new OidcActorResolver(decoder,users).resolve("task-test");
    }

    private Tenant tenant() {
        UUID owner=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "task-owner-"+UUID.randomUUID(),"Task owner")).getId();
        UUID manager=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "task-manager-"+UUID.randomUUID(),"Task manager")).getId();
        UUID staff=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "task-staff-"+UUID.randomUUID(),"Task employee")).getId();
        UUID org=organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),
            "TASK LLP","TASK workspace","KZ")).getId();
        UUID tenant=workspaces.saveAndFlush(
            WorkspaceEntity.organization(UUID.randomUUID(),org)).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),org,owner,OrganizationMembershipEntity.Role.OWNER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),org,manager,OrganizationMembershipEntity.Role.MANAGER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),org,staff,OrganizationMembershipEntity.Role.MEMBER));
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?",tenant);
        VerifiedActor a=verified(owner),b=verified(staff);
        var managerRole=roles.createRole(a,tenant,
            "TASK_M_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),
            "Task manager");
        roles.grant(a,tenant,managerRole.id(),DomainPermission.TASK_MANAGE);
        roles.grant(a,tenant,managerRole.id(),DomainPermission.TASK_READ);
        roles.grant(a,tenant,managerRole.id(),DomainPermission.CRM_READ);
        roles.assign(a,tenant,manager,managerRole.id());
        var recovery=roles.createRole(a,tenant,"TASK_OWNER_RECOVERY","Explicit owner recovery");
        roles.grant(a,tenant,recovery.id(),DomainPermission.TASK_MANAGE);
        roles.grant(a,tenant,recovery.id(),DomainPermission.TASK_READ);
        roles.assignOwnWorkingRole(a,tenant,recovery.id());
        var employee=roles.createRole(a,tenant,
            "TASK_E_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),
            "Task employee");
        roles.grant(a,tenant,employee.id(),DomainPermission.TASK_EXECUTE);
        roles.grant(a,tenant,employee.id(),DomainPermission.TASK_READ);
        roles.assign(a,tenant,staff,employee.id());
        roles.enable(a,tenant);
        hierarchy.setManager(a,tenant,staff,manager,0);
        return new Tenant(tenant,verified(manager),b,org,a);
    }

    private void admitRecipient(Tenant t,UUID recipient){
        roles.assign(t.owner(),t.id(),recipient,staffExecuteRole(t));
        hierarchy.setManager(t.owner(),t.id(),recipient,t.manager().userId(),0);
    }

    private static final Instant DUE=Instant.parse("2027-02-01T08:00:00Z");

    @Test void t01ManagerCreatesAssignedTaskAndEmployeeCompletesHistory() {
        var t=tenant();
        var created=tasks.create(t.manager(),t.id(),"Prepare customer call",
            t.staff().userId(),DUE,"task-create-001");
        assertThat(created.state()).isEqualTo(TaskState.OPEN);
        assertThat(created.version()).isZero();
        assertThat(tasks.create(t.manager(),t.id(),"Prepare customer call",
            t.staff().userId(),DUE,"task-create-001").id()).isEqualTo(created.id());
        assertThatThrownBy(()->tasks.create(t.manager(),t.id(),"Review order",
            t.staff().userId(),DUE,"task-create-001"))
            .hasMessage("TASK_REQUEST_REPLAY_CONFLICT");
        assertThat(tasks.listMine(t.staff(),t.id(),null,10,0))
            .extracting(TaskService.Task::id).contains(created.id());
        var started=tasks.start(t.staff(),t.id(),created.id(),0);
        assertThat(started.state()).isEqualTo(TaskState.IN_PROGRESS);
        var blocked=tasks.block(t.staff(),t.id(),created.id(),1);
        assertThat(blocked.state()).isEqualTo(TaskState.BLOCKED);
        var resumed=tasks.resume(t.staff(),t.id(),created.id(),2);
        assertThat(resumed.state()).isEqualTo(TaskState.IN_PROGRESS);
        var done=tasks.complete(t.staff(),t.id(),created.id(),3);
        assertThat(done.state()).isEqualTo(TaskState.COMPLETED);
        assertThatThrownBy(()->tasks.start(t.staff(),t.id(),created.id(),4))
            .hasMessage("TASK_TRANSITION_INVALID");
        var archived=tasks.archive(t.manager(),t.id(),created.id(),4);
        assertThat(archived.state()).isEqualTo(TaskState.ARCHIVED);
        assertThat(tasks.historyMine(t.manager(),t.id(),created.id(),10))
            .extracting(TaskService.Event::action)
            .containsExactly("ARCHIVED","COMPLETED","RESUMED","BLOCKED","STARTED","CREATED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),created.id())).isEqualTo(6);
    }

    @Test void t02TenantIsolationAndEmployeeCannotManageOrArchive() {
        var a=tenant();var b=tenant();
        var task=tasks.create(a.manager(),a.id(),"General operations",
            a.staff().userId(),DUE,"task-isolation-001");
        assertThatThrownBy(()->tasks.getMine(b.manager(),b.id(),task.id()))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.start(b.staff(),b.id(),task.id(),0))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.create(a.staff(),a.id(),"Escalation",
            a.staff().userId(),DUE,"task-escalate-001"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.archive(a.staff(),a.id(),task.id(),0))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.assign(a.manager(),a.id(),task.id(),
            b.staff().userId(),0)).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
            SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?
            """,Long.class,a.id(),task.id())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_item WHERE tenant_id=? AND id=?
            """,Integer.class,b.id(),task.id())).isZero();
    }

    @Test void t03StaleVersionAndInvalidTransitionLeaveNoEvent() {
        var a=tenant();
        var task=tasks.create(a.manager(),a.id(),"Review document",
            a.staff().userId(),DUE,"task-version-001");
        assertThatThrownBy(()->tasks.complete(a.staff(),a.id(),task.id(),0))
            .hasMessage("TASK_TRANSITION_INVALID");
        assertThat(tasks.start(a.staff(),a.id(),task.id(),0).version()).isEqualTo(1);
        assertThatThrownBy(()->tasks.complete(a.staff(),a.id(),task.id(),0))
            .hasMessage("TASK_STALE_VERSION");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,a.id(),task.id())).isEqualTo(2);
    }

    @Test void t04PostgresqlConcurrentStartAllowsExactlyOneTransition() throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        var created=tasks.create(t.manager(),t.id(),"Check inventory",
            t.staff().userId(),DUE,"task-concurr-001");
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->{
                start.await(5,TimeUnit.SECONDS);
                try {tasks.start(t.staff(),t.id(),created.id(),0);return "OK";}
                catch(IllegalStateException e){return e.getMessage();}
            });
            var second=pool.submit(()->{
                start.await(5,TimeUnit.SECONDS);
                try {tasks.start(t.staff(),t.id(),created.id(),0);return "OK";}
                catch(IllegalStateException e){return e.getMessage();}
            });
            start.countDown();
            assertThat(java.util.List.of(first.get(12,TimeUnit.SECONDS),
                second.get(12,TimeUnit.SECONDS))).containsExactlyInAnyOrder(
                    "OK","TASK_STALE_VERSION");
        }
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),created.id())).isEqualTo(2);
        assertConcurrentStartReceipt(t,false);
        assertConcurrentStartReceipt(t,true);
    }

    private void assertConcurrentStartReceipt(Tenant t,boolean differentTask) throws Exception {
        var a=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,
            "fas-start-a-"+UUID.randomUUID());
        var b=differentTask?tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,
            "fas-start-b-"+UUID.randomUUID()):a;
        String key="fas-start-receipt-"+UUID.randomUUID();
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            java.util.concurrent.Callable<String> first=()->{
                assertThat(gate.await(5,TimeUnit.SECONDS)).isTrue();
                try {return "OK:"+tasks.start(t.staff(),t.id(),a.id(),0,key).id();}
                catch(TaskConflictException conflict){return conflict.code();}
            };
            java.util.concurrent.Callable<String> second=()->{
                assertThat(gate.await(5,TimeUnit.SECONDS)).isTrue();
                try {return "OK:"+tasks.start(t.staff(),t.id(),b.id(),0,key).id();}
                catch(TaskConflictException conflict){return conflict.code();}
            };
            var x=pool.submit(first);var y=pool.submit(second);gate.countDown();
            var results=java.util.List.of(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS));
            if(differentTask){
                assertThat(results).contains("TASK_REQUEST_REPLAY_CONFLICT");
                assertThat(results.stream().filter(v->v.startsWith("OK:")).count()).isEqualTo(1);
                var winner=tasks.getMine(t.manager(),t.id(),a.id());
                var other=tasks.getMine(t.manager(),t.id(),b.id());
                assertThat(java.util.List.of(winner.version(),other.version())).containsExactlyInAnyOrder(0L,1L);
                assertThat(java.util.List.of(winner.state(),other.state())).containsExactlyInAnyOrder(TaskState.OPEN,TaskState.IN_PROGRESS);
            }else assertThat(results).containsExactly("OK:"+a.id(),"OK:"+a.id());
        }
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND actor_user_id=? AND request_key=?
            """,Integer.class,t.id(),t.staff().userId(),key)).isEqualTo(1);
    }

    @Test void t05PostgresqlImmutableTaskHistoryRejectsTampering() throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        var created=tasks.create(t.manager(),t.id(),"Review order",
            t.staff().userId(),DUE,"task-immut-001");
        assertThatThrownBy(()->jdbc.update("""
            DELETE FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,t.id(),created.id())).isInstanceOf(Exception.class);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),created.id())).isEqualTo(1);
    }
    @Test void t06ReassignmentHistoryCapturesBothEmployeesAndRevokesOldVisibility() {
        var t=tenant();
        var created=tasks.create(t.manager(),t.id(),"General operations",
            t.staff().userId(),DUE,"task-reassign-001");
        UUID replacement=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "task-replacement-"+UUID.randomUUID(),"Replacement")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),t.orgId(),replacement,OrganizationMembershipEntity.Role.MEMBER));
        admitRecipient(t,replacement);
        var reassigned=tasks.assign(t.manager(),t.id(),created.id(),replacement,0);
        assertThat(reassigned.assigneeUserId()).isEqualTo(replacement);
        assertThat(reassigned.version()).isEqualTo(1);
        var events=tasks.historyMine(t.manager(),t.id(),created.id(),10);
        assertThat(events).hasSize(2);
        assertThat(events.getFirst().action()).isEqualTo("ASSIGNED");
        assertThat(events.getFirst().previousAssigneeUserId())
            .isEqualTo(t.staff().userId());
        assertThat(events.getFirst().nextAssigneeUserId()).isEqualTo(replacement);
        assertThat(events.get(1).previousAssigneeUserId()).isNull();
        assertThat(events.get(1).nextAssigneeUserId()).isEqualTo(t.staff().userId());
        assertThatThrownBy(()->tasks.getMine(t.staff(),t.id(),created.id()))
            .hasMessage("TASK_NOT_ACCESSIBLE");
        // An obsolete assignee must not distinguish current from stale versions.
        for(long version : new long[]{0L,1L}) {
            assertThatThrownBy(()->tasks.start(t.staff(),t.id(),created.id(),version,
                "task-former-assignee-001"))
                .isInstanceOf(SecurityException.class).hasMessage("TASK_ASSIGNEE_ONLY");
        }
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event
            WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),created.id())).isEqualTo(2);
    }

    @Test void t07SuspendedAssigneeCannotReceiveNewTaskOrReassignment() {
        var t=tenant();
        var created=tasks.create(t.manager(),t.id(),"Review document",
            t.staff().userId(),DUE,"task-keep-001");
        UUID suspended=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "task-disabled-"+UUID.randomUUID(),"Disabled")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),t.orgId(),suspended,OrganizationMembershipEntity.Role.MEMBER));
        jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",suspended);
        assertThatThrownBy(()->tasks.assign(t.manager(),t.id(),created.id(),suspended,0))
            .hasMessage("TASK_ASSIGNEE_MUST_BE_ACTIVE_MEMBER");
        assertThatThrownBy(()->tasks.create(t.manager(),t.id(),"Review order",
            suspended,DUE,"task-blocked-001"))
            .hasMessage("TASK_ASSIGNEE_MUST_BE_ACTIVE_MEMBER");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_item WHERE tenant_id=?
            """,Integer.class,t.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),created.id())).isEqualTo(1);
    }

    @Test void t08PostgresqlSuspensionWaitsUntilAdmittedCreationCommits() throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        var admitted=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var suspendStarted=new CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var create=pool.submit(()->tx.execute(status->{
                var task=tasks.create(t.manager(),t.id(),"Check inventory",
                    t.staff().userId(),DUE,"task-race-lock-001");
                admitted.countDown();
                try {
                    if(!release.await(10,TimeUnit.SECONDS))
                        throw new IllegalStateException("TASK_RACE_TIMEOUT");
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return task;
            }));
            assertThat(admitted.await(10,TimeUnit.SECONDS)).isTrue();
            var suspension=pool.submit(()->{
                suspendStarted.countDown();
                return jdbc.update("""
                    UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?
                    """,t.staff().userId());
            });
            assertThat(suspendStarted.await(10,TimeUnit.SECONDS)).isTrue();
            release.countDown();
            var task=create.get(15,TimeUnit.SECONDS);
            assertThat(task.state()).isEqualTo(TaskState.OPEN);
            assertThat(suspension.get(15,TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                SELECT status FROM public.iam_user_account WHERE id=?
                """,String.class,t.staff().userId())).isEqualTo("SUSPENDED");
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.task_event
                WHERE tenant_id=? AND task_id=?
                """,Integer.class,t.id(),task.id())).isEqualTo(1);
        } finally {
            release.countDown();
        }
    }

    @Test void t09LegacyNullAssigneeCanBeAssignedWithoutLosingAudit() {
        var t=tenant();
        UUID legacy=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO crm.task_item
              (tenant_id,id,assignee_user_id,status,due_at,created_at,row_version,title)
            VALUES (?,?,NULL,'OPEN',?,?,0,?)
            """,t.id(),legacy,java.sql.Timestamp.from(DUE),
            java.sql.Timestamp.from(Instant.now()),"Migrated task");
        assertThatThrownBy(()->tasks.assign(t.manager(),t.id(),legacy,t.staff().userId(),0))
            .isInstanceOf(SecurityException.class);
        var recoveryRole=roles.createRole(t.owner(),t.id(),"LEGACY_TASK_RECOVERY","Legacy task recovery");
        roles.grant(t.owner(),t.id(),recoveryRole.id(),DomainPermission.TASK_MANAGE);
        roles.grant(t.owner(),t.id(),recoveryRole.id(),DomainPermission.TASK_READ);
        roles.assignOwnWorkingRole(t.owner(),t.id(),recoveryRole.id());
        var assigned=tasks.ownerAssignForRecovery(t.owner(),t.id(),legacy,t.staff().userId(),0,"legacy-owner-recovery-001");
        assertThat(assigned.assigneeUserId()).isEqualTo(t.staff().userId());
        assertThat(assigned.version()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event
            WHERE tenant_id=? AND task_id=? AND action_code='ASSIGNED'
              AND previous_assignee_user_id IS NULL AND next_assignee_user_id=?
            """,Integer.class,t.id(),legacy,t.staff().userId())).isEqualTo(1);
        assertThat(tasks.getMine(t.staff(),t.id(),legacy).id()).isEqualTo(legacy);
    }

    @Test void t10TitleVocabularyRejectsSensitiveFreeTextWithoutWrites() {
        var t=tenant();
        assertThatThrownBy(()->tasks.create(t.manager(),t.id(),
            "Customer alice@example.com",t.staff().userId(),DUE,"task-pii-001"))
            .hasMessage("TASK_TITLE_NOT_APPROVED");
        assertThatThrownBy(()->tasks.create(t.manager(),t.id(),
            "Call +77011234567",t.staff().userId(),DUE,"task-pii-002"))
            .hasMessage("TASK_TITLE_NOT_APPROVED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_item WHERE tenant_id=?
            """,Integer.class,t.id())).isZero();
    }

    private UUID staffExecuteRole(Tenant t) {
        return jdbc.queryForObject("""
            SELECT a.role_id FROM public.iam_tenant_user_role a
            JOIN public.iam_tenant_role_permission p
              ON p.tenant_id=a.tenant_id AND p.role_id=a.role_id
            WHERE a.tenant_id=? AND a.user_id=? AND p.permission_code='TASK_EXECUTE'
            """,UUID.class,t.id(),t.staff().userId());
    }

    @Test void t11LostResponseRetryReturnsSameTaskWithoutDuplicateTransition() {
        var t=tenant();
        var created=tasks.create(t.manager(),t.id(),"Review order",
            t.staff().userId(),DUE,"task-retry-create-001");
        assertThat(tasks.create(t.manager(),t.id(),"Review order",
            t.staff().userId(),DUE,"task-retry-create-001").id()).isEqualTo(created.id());
        var started=tasks.start(t.staff(),t.id(),created.id(),0,"task-execute-retry-001");
        var replay=tasks.start(t.staff(),t.id(),created.id(),0,"task-execute-retry-001");
        assertThat(replay).isEqualTo(started);
        assertThatThrownBy(()->tasks.block(t.staff(),t.id(),created.id(),1,
            "task-execute-retry-001")).hasMessage("TASK_REQUEST_REPLAY_CONFLICT");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),created.id())).isEqualTo(2);
        tasks.block(t.staff(),t.id(),created.id(),1,"task-execute-block-001");
        assertThatThrownBy(()->tasks.start(t.staff(),t.id(),created.id(),0,
            "task-execute-retry-001")).hasMessage("TASK_RECEIPT_SUPERSEDED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),created.id())).isEqualTo(3);
    }

    @Test void t12EarlierTaskPermissionRevocationDeniesExecutionWithoutWrites() {
        var t=tenant();
        var task=tasks.create(t.manager(),t.id(),"Check inventory",
            t.staff().userId(),DUE,"task-revoke-early-001");
        roles.revoke(t.owner(),t.id(),staffExecuteRole(t),DomainPermission.TASK_EXECUTE);
        assertThatThrownBy(()->tasks.start(t.staff(),t.id(),task.id(),0,
            "task-revoked-exec-001")).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),task.id())).isEqualTo(1);
    }

    @Test void t13EarlierMembershipRevocationDeniesAssigneeCreation() {
        var t=tenant();
        jdbc.update("""
            UPDATE public.iam_org_membership SET status='SUSPENDED'
            WHERE organization_id=? AND user_id=?
            """,t.orgId(),t.staff().userId());
        assertThatThrownBy(()->tasks.create(t.manager(),t.id(),"Check inventory",
            t.staff().userId(),DUE,"task-member-deny-001"))
            .hasMessage("TASK_ASSIGNEE_MUST_BE_ACTIVE_MEMBER");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_item WHERE tenant_id=?
            """,Integer.class,t.id())).isZero();
    }

    @Test void t14PostgresqlRoleRevocationWaitsForAdmittedExecutionCommit() throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        var task=tasks.create(t.manager(),t.id(),"Review order",
            t.staff().userId(),DUE,"task-perm-race-001");
        UUID role=staffExecuteRole(t);
        var admitted=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var startedRevoke=new CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var execution=pool.submit(()->tx.execute(status->{
                var result=tasks.start(t.staff(),t.id(),task.id(),0,
                    "task-perm-race-key-001");
                admitted.countDown();
                try {
                    if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("TIMEOUT");
                }catch(InterruptedException e){
                    Thread.currentThread().interrupt();throw new IllegalStateException(e);
                }
                return result;
            }));
            assertThat(admitted.await(10,TimeUnit.SECONDS)).isTrue();
            var revoke=pool.submit(()->{
                startedRevoke.countDown();
                roles.revoke(t.owner(),t.id(),role,DomainPermission.TASK_EXECUTE);
                return true;
            });
            assertThat(startedRevoke.await(10,TimeUnit.SECONDS)).isTrue();
            release.countDown();
            assertThat(execution.get(15,TimeUnit.SECONDS).state())
                .isEqualTo(TaskState.IN_PROGRESS);
            assertThat(revoke.get(15,TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(()->tasks.start(t.staff(),t.id(),task.id(),0,
                "task-perm-race-key-001")).isInstanceOf(SecurityException.class);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
                """,Integer.class,t.id(),task.id())).isEqualTo(2);
        } finally {release.countDown();}
    }

    @Test void t15PostgresqlMembershipRevocationWaitsForTaskAssignmentCommit() throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        var admitted=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var revocationRequested=new CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var creation=pool.submit(()->tx.execute(status->{
                var task=tasks.create(t.manager(),t.id(),"General operations",
                    t.staff().userId(),DUE,"task-membership-race-001");
                admitted.countDown();
                try {
                    if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("TIMEOUT");
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();throw new IllegalStateException(e);
                }
                return task;
            }));
            assertThat(admitted.await(10,TimeUnit.SECONDS)).isTrue();
            var revoke=pool.submit(()->tx.execute(status->{
                revocationRequested.countDown();
                jdbc.queryForObject("""
                    SELECT id FROM public.iam_workspace WHERE id=? FOR UPDATE
                    """,UUID.class,t.id());
                return jdbc.update("""
                    UPDATE public.iam_org_membership SET status='SUSPENDED'
                    WHERE organization_id=? AND user_id=?
                    """,t.orgId(),t.staff().userId());
            }));
            assertThat(revocationRequested.await(10,TimeUnit.SECONDS)).isTrue();
            release.countDown();
            var task=creation.get(15,TimeUnit.SECONDS);
            assertThat(revoke.get(15,TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.task_event
                WHERE tenant_id=? AND task_id=?
                """,Integer.class,t.id(),task.id())).isEqualTo(1);
            assertThatThrownBy(()->tasks.start(t.staff(),t.id(),task.id(),0,
                "task-membership-after-001")).isInstanceOf(SecurityException.class);
        } finally {release.countDown();}
    }

    @Test void t16LostResponseAssignmentRetryUsesOneImmutableEvent() {
        var t=tenant();
        var task=tasks.create(t.manager(),t.id(),"Review order",
            t.staff().userId(),DUE,"task-assign-create-001");
        UUID replacement=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "task-retry-target-"+UUID.randomUUID(),"Replacement")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),t.orgId(),replacement,OrganizationMembershipEntity.Role.MEMBER));
        assertThatThrownBy(()->tasks.assign(t.manager(),t.id(),task.id(),replacement,0,"task-assignment-key-001"))
            .isInstanceOf(SecurityException.class);
        hierarchy.setManager(t.owner(),t.id(),replacement,t.manager().userId(),0);
        assertThatThrownBy(()->tasks.assign(t.manager(),t.id(),task.id(),replacement,0,"task-assignment-key-001"))
            .isInstanceOf(SecurityException.class);
        roles.assign(t.owner(),t.id(),replacement,staffExecuteRole(t));
        for(int attempt=0;attempt<2;attempt++)
            assertThatThrownBy(()->tasks.assign(t.manager(),t.id(),task.id(),
                t.staff().userId(),0,"task-assign-no-change-001"))
                .isInstanceOf(TaskConflictException.class).hasMessage("TASK_NO_CHANGE");
        assertThat(tasks.assign(t.manager(),t.id(),task.id(),t.staff().userId(),0))
            .isEqualTo(task);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",
            Integer.class,t.id(),task.id())).isEqualTo(1);
        var first=tasks.assign(t.manager(),t.id(),task.id(),replacement,0,
            "task-assignment-key-001");
        var retry=tasks.assign(t.manager(),t.id(),task.id(),replacement,0,
            "task-assignment-key-001");
        assertThat(retry).isEqualTo(first);
        assertThatThrownBy(()->tasks.assign(t.manager(),t.id(),task.id(),
            replacement,1,"task-assign-no-change-002"))
            .isInstanceOf(TaskConflictException.class).hasMessage("TASK_NO_CHANGE");
        assertThatThrownBy(()->tasks.assign(t.manager(),t.id(),task.id(),
            t.staff().userId(),0,"task-assignment-key-001"))
            .hasMessage("TASK_REQUEST_REPLAY_CONFLICT");
        hierarchy.setManager(t.owner(),t.id(),replacement,null,1);
        assertThatThrownBy(()->tasks.assign(t.manager(),t.id(),task.id(),replacement,0,"task-assignment-key-001"))
            .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),task.id())).isEqualTo(2);
    }

    @Test void t17ArchiveRetryAndCrossTaskKeyCollisionFailClosed() {
        var t=tenant();
        var first=tasks.create(t.manager(),t.id(),"Review order",
            t.staff().userId(),DUE,"task-archive-create-001");
        var second=tasks.create(t.manager(),t.id(),"Check inventory",
            t.staff().userId(),DUE,"task-archive-create-002");
        tasks.start(t.staff(),t.id(),first.id(),0,"task-first-start-001");
        tasks.complete(t.staff(),t.id(),first.id(),1,"task-first-done-001");
        tasks.start(t.staff(),t.id(),second.id(),0,"task-second-start-001");
        tasks.complete(t.staff(),t.id(),second.id(),1,"task-second-done-001");
        var archived=tasks.archive(t.manager(),t.id(),first.id(),2,
            "task-archive-key-001");
        assertThat(tasks.archive(t.manager(),t.id(),first.id(),2,
            "task-archive-key-001")).isEqualTo(archived);
        assertThatThrownBy(()->tasks.archive(t.manager(),t.id(),second.id(),2,
            "task-archive-key-001")).hasMessage("TASK_REQUEST_REPLAY_CONFLICT");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event
            WHERE tenant_id=? AND task_id=? AND action_code='ARCHIVED'
            """,Integer.class,t.id(),first.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event
            WHERE tenant_id=? AND task_id=? AND action_code='ARCHIVED'
            """,Integer.class,t.id(),second.id())).isZero();
    }

    private UUID crmInteraction(Tenant t,String state) {
        UUID customer=UUID.randomUUID();
        UUID interaction=UUID.randomUUID();
        var now=java.sql.Timestamp.from(Instant.now());
        jdbc.update("""
            INSERT INTO crm.customer
              (tenant_id,id,customer_type,organization_label,status,created_at,row_version)
            VALUES (?,?,'COMPANY','Synthetic CRM customer','ACTIVE',?,0)
            """,t.id(),customer,now);
        jdbc.update("""
            INSERT INTO crm.customer_interaction
              (tenant_id,id,customer_id,kind,status,responsible_user_id,
               occurred_at,request_key,request_sha256,created_by,created_at,updated_at,row_version)
            VALUES (?,?,?,'CALL',?,?,?, ?,?,?,?, ?,0)
            """,t.id(),interaction,customer,state,t.manager().userId(),now,
            "crmtest_"+UUID.randomUUID().toString().replace("-",""),
            new byte[32],t.manager().userId(),now,now);
        return interaction;
    }

    @Test void t18CrmFollowupCreationRetryAndScopedLinkRead() {
        var t=tenant();
        UUID interaction=crmInteraction(t,"OPEN");
        var task=followups.create(t.manager(),t.id(),interaction,"Prepare customer call",
            t.staff().userId(),DUE,"task-crm-followup-001");
        assertThat(followups.create(t.manager(),t.id(),interaction,"Prepare customer call",
            t.staff().userId(),DUE,"task-crm-followup-001").id()).isEqualTo(task.id());
        var link=followups.getMine(t.manager(),t.id(),task.id());
        assertThat(link.interactionId()).isEqualTo(interaction);
        assertThat(link.taskId()).isEqualTo(task.id());
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_crm_followup
            WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),task.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event
            WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),task.id())).isEqualTo(1);
        assertThatThrownBy(()->followups.getMine(t.staff(),t.id(),task.id()))
            .isInstanceOf(SecurityException.class);
    }

    @Test void t19CrmFollowupRejectsForeignAndClosedInteractionWithNoTasks() {
        var a=tenant();
        var b=tenant();
        UUID foreign=crmInteraction(b,"OPEN");
        UUID cancelled=crmInteraction(a,"CANCELLED");
        assertThatThrownBy(()->followups.create(a.manager(),a.id(),foreign,
            "Prepare customer call",a.staff().userId(),DUE,"task-crm-foreign-001"))
            .hasMessage("TASK_CRM_INTERACTION_NOT_ACTIVE");
        assertThatThrownBy(()->followups.create(a.manager(),a.id(),cancelled,
            "Prepare customer call",a.staff().userId(),DUE,"task-crm-closed-001"))
            .isInstanceOf(TaskConflictException.class).hasMessage("TASK_CRM_INTERACTION_NOT_ACTIVE");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_item WHERE tenant_id=?
            """,Integer.class,a.id())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_crm_followup WHERE tenant_id=?
            """,Integer.class,a.id())).isZero();
    }

    @Test void t20CrmFollowupCannotReuseTaskRequestForAnotherInteraction() {
        var t=tenant();
        UUID first=crmInteraction(t,"OPEN");
        UUID second=crmInteraction(t,"OPEN");
        var task=followups.create(t.manager(),t.id(),first,"Review order",
            t.staff().userId(),DUE,"task-crm-conflict-001");
        assertThatThrownBy(()->followups.create(t.manager(),t.id(),second,"Review order",
            t.staff().userId(),DUE,"task-crm-conflict-001"))
            .isInstanceOf(TaskConflictException.class).hasMessage("TASK_CRM_LINK_REPLAY_CONFLICT");
        assertThat(followups.getMine(t.manager(),t.id(),task.id()).interactionId())
            .isEqualTo(first);
    }

    @Test void t21PostgresqlCrmLinkIsImmutableAndCompositeTenantFkIsEnforced() throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var a=tenant();
        var b=tenant();
        UUID interaction=crmInteraction(a,"OPEN");
        UUID foreign=crmInteraction(b,"OPEN");
        var task=followups.create(a.manager(),a.id(),interaction,"Review order",
            a.staff().userId(),DUE,"task-crm-pg-fk-001");
        assertThatThrownBy(()->jdbc.update("""
            UPDATE crm.task_crm_followup SET interaction_id=?
            WHERE tenant_id=? AND task_id=?
            """,foreign,a.id(),task.id())).isInstanceOf(Exception.class);
        assertThatThrownBy(()->jdbc.update("""
            DELETE FROM crm.task_crm_followup WHERE tenant_id=? AND task_id=?
            """,a.id(),task.id())).isInstanceOf(Exception.class);
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO crm.task_crm_followup
              (tenant_id,task_id,interaction_id,created_by,linked_at)
            VALUES (?,?,?,?,?)
            """,a.id(),UUID.randomUUID(),foreign,a.manager().userId(),
            java.sql.Timestamp.from(Instant.now()))).isInstanceOf(Exception.class);
        assertThat(followups.getMine(a.manager(),a.id(),task.id()).interactionId())
            .isEqualTo(interaction);
    }

    @Test void t22CrmFollowupRetryAfterSourceClosureReturnsOriginalTask() {
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        var original=followups.create(t.manager(),t.id(),source,"Review order",
            t.staff().userId(),DUE,"task-crm-closed-retry-001");
        jdbc.update("""
            UPDATE crm.customer_interaction
            SET status='COMPLETED',row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var retried=followups.create(t.manager(),t.id(),source,"Review order",
            t.staff().userId(),DUE,"task-crm-closed-retry-001");
        assertThat(retried.id()).isEqualTo(original.id());
        assertThatThrownBy(()->followups.create(t.manager(),t.id(),source,"Review order",
            t.staff().userId(),DUE,"task-crm-closed-new-001"))
            .hasMessage("TASK_CRM_INTERACTION_NOT_ACTIVE");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_crm_followup
            WHERE tenant_id=? AND interaction_id=?
            """,Integer.class,t.id(),source)).isEqualTo(1);
    }

    @Test void t23ManagerReschedulePreservesDueEvidenceAndKeyedReplay() {
        var t=tenant();
        var created=tasks.create(t.manager(),t.id(),"Review order",
            t.staff().userId(),DUE,"task-due-create-001");
        for(int attempt=0;attempt<2;attempt++)
            assertThatThrownBy(()->tasks.reschedule(t.manager(),t.id(),created.id(),DUE,0,
                "task-due-no-change-001"))
                .isInstanceOf(TaskConflictException.class).hasMessage("TASK_NO_CHANGE");
        assertThat(tasks.reschedule(t.manager(),t.id(),created.id(),DUE,0,null))
            .isEqualTo(created);
        assertThat(tasks.historyMine(t.manager(),t.id(),created.id(),10)).hasSize(1);
        Instant next=DUE.plusSeconds(172800);
        var changed=tasks.reschedule(t.manager(),t.id(),created.id(),next,0,
            "task-due-change-001");
        assertThat(changed.dueAt()).isEqualTo(next);
        assertThat(changed.version()).isEqualTo(1);
        assertThat(tasks.reschedule(t.manager(),t.id(),created.id(),next,0,
            "task-due-change-001")).isEqualTo(changed);
        assertThatThrownBy(()->tasks.reschedule(t.manager(),t.id(),created.id(),next,1,
            "task-due-no-change-002"))
            .isInstanceOf(TaskConflictException.class).hasMessage("TASK_NO_CHANGE");
        assertThatThrownBy(()->tasks.reschedule(t.manager(),t.id(),created.id(),
            next.plusSeconds(3600),0,"task-due-change-001"))
            .hasMessage("TASK_REQUEST_REPLAY_CONFLICT");
        var events=tasks.historyMine(t.manager(),t.id(),created.id(),10);
        assertThat(events.getFirst().action()).isEqualTo("DUE_DATE_CHANGED");
        assertThat(events.getFirst().previousDueAt()).isEqualTo(DUE);
        assertThat(events.getFirst().nextDueAt()).isEqualTo(next);
        assertThat(events).hasSize(2);
        assertThatThrownBy(()->tasks.reschedule(t.staff(),t.id(),created.id(),
            next.plusSeconds(1),1,"task-due-employee-001"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.reschedule(t.manager(),t.id(),created.id(),
            next.plusSeconds(1),0,"task-due-stale-001"))
            .hasMessage("TASK_STALE_VERSION");
    }

    @Test void t24TerminalTaskCannotRescheduleAndReplayedOldDueReceiptIsSuperseded() {
        var t=tenant();
        var task=tasks.create(t.manager(),t.id(),"Check inventory",
            t.staff().userId(),DUE,"task-due-term-001");
        Instant next=DUE.plusSeconds(3600);
        tasks.reschedule(t.manager(),t.id(),task.id(),next,0,"task-due-term-key-001");
        tasks.start(t.staff(),t.id(),task.id(),1,"task-due-start-001");
        tasks.complete(t.staff(),t.id(),task.id(),2,"task-due-done-001");
        assertThatThrownBy(()->tasks.reschedule(t.manager(),t.id(),task.id(),
            next.plusSeconds(3600),3,"task-due-after-done-001"))
            .hasMessage("TASK_RESCHEDULE_TERMINAL");
        assertThatThrownBy(()->tasks.reschedule(t.manager(),t.id(),task.id(),
            next,0,"task-due-term-key-001"))
            .hasMessage("TASK_RECEIPT_SUPERSEDED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),task.id())).isEqualTo(4);
    }

    @Test void t25ClosedCrmSourcePreservesLinkedTaskAndHistoryButRejectsNewLink() {
        var t=tenant();
        UUID interaction=crmInteraction(t,"OPEN");
        var task=followups.create(t.manager(),t.id(),interaction,"Prepare customer call",
            t.staff().userId(),DUE,"task-source-cancel-001");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
            row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),interaction);
        assertThat(followups.getMine(t.manager(),t.id(),task.id()).interactionId())
            .isEqualTo(interaction);
        assertThat(tasks.start(t.staff(),t.id(),task.id(),0).state())
            .isEqualTo(TaskState.IN_PROGRESS);
        assertThat(tasks.complete(t.staff(),t.id(),task.id(),1).state())
            .isEqualTo(TaskState.COMPLETED);
        assertThatThrownBy(()->followups.create(t.manager(),t.id(),interaction,
            "Prepare customer call",t.staff().userId(),DUE,"task-source-cancel-new-001"))
            .hasMessage("TASK_CRM_INTERACTION_NOT_ACTIVE");
        assertThat(tasks.historyMine(t.manager(),t.id(),task.id(),10)).hasSize(3);
    }

    @Test void t26RollbackBeforeFollowupCommitAllowsExactRequestRetry() {
        var t=tenant();
        UUID interaction=crmInteraction(t,"OPEN");
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        assertThatThrownBy(()->tx.execute(status->{
            followups.create(t.manager(),t.id(),interaction,"Review order",
                t.staff().userId(),DUE,"task-rollback-followup-001");
            throw new IllegalStateException("TEST_CRASH_BEFORE_COMMIT");
        })).hasMessage("TEST_CRASH_BEFORE_COMMIT");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_item WHERE tenant_id=? AND created_request_key=?
            """,Integer.class,t.id(),"task-rollback-followup-001")).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_crm_followup WHERE tenant_id=?
            """,Integer.class,t.id())).isZero();
        var task=followups.create(t.manager(),t.id(),interaction,"Review order",
            t.staff().userId(),DUE,"task-rollback-followup-001");
        assertThat(followups.getMine(t.manager(),t.id(),task.id()).interactionId())
            .isEqualTo(interaction);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_item WHERE tenant_id=? AND created_request_key=?
            """,Integer.class,t.id(),"task-rollback-followup-001")).isEqualTo(1);
    }

    @Test void t27PostgresqlConcurrentRescheduleAndReassignmentHaveSingleWinner()
             throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        UUID replacement=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "task-race-target-"+UUID.randomUUID(),"Other assignee")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),t.orgId(),replacement,OrganizationMembershipEntity.Role.MEMBER));
        admitRecipient(t,replacement);
        var task=tasks.create(t.manager(),t.id(),"General operations",
            t.staff().userId(),DUE,"task-r2-race-create-001");
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var due=pool.submit(()->{
                gate.await(5,TimeUnit.SECONDS);
                try {tasks.reschedule(t.manager(),t.id(),task.id(),DUE.plusSeconds(7200),
                      0,"task-r2-race-due-001");return "OK";}
                catch(IllegalStateException e){return e.getMessage();}
            });
            var assignment=pool.submit(()->{
                gate.await(5,TimeUnit.SECONDS);
                try {tasks.assign(t.manager(),t.id(),task.id(),replacement,
                      0,"task-r2-race-assign-001");return "OK";}
                catch(IllegalStateException e){return e.getMessage();}
            });
            gate.countDown();
            assertThat(java.util.List.of(due.get(20,TimeUnit.SECONDS),
                assignment.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(
                    "OK","TASK_STALE_VERSION");
        }
        assertThat(jdbc.queryForObject("""
            SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?
            """,Long.class,t.id(),task.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),task.id())).isEqualTo(2);
    }

    @Test void t28PostgresqlTwoManagersConcurrentReassignmentExactlyOneWins()
             throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        UUID manager2=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "task-manager-two-"+UUID.randomUUID(),"Secondary manager")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),t.orgId(),manager2,OrganizationMembershipEntity.Role.MANAGER));
        var role=roles.createRole(t.owner(),t.id(),
            "TASK_SECOND_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),
            "Second manager");
        roles.grant(t.owner(),t.id(),role.id(),DomainPermission.TASK_MANAGE);
        roles.grant(t.owner(),t.id(),role.id(),DomainPermission.TASK_READ);
        roles.assign(t.owner(),t.id(),manager2,role.id());
        VerifiedActor actor2=verified(manager2);
        UUID target1=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "task-new-one-"+UUID.randomUUID(),"Assignee one")).getId();
        UUID target2=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "task-new-two-"+UUID.randomUUID(),"Assignee two")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),t.orgId(),target1,OrganizationMembershipEntity.Role.MEMBER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),t.orgId(),target2,OrganizationMembershipEntity.Role.MEMBER));
        var task=tasks.create(t.manager(),t.id(),"General operations",
            t.staff().userId(),DUE,"task-double-manager-001");
        // Creator and current supervisor may both assign to their own
        // direct reports. A losing supervisor may lose live object scope.
        hierarchy.setManager(t.owner(),t.id(),t.staff().userId(),manager2,1);
        admitRecipient(t,target1);
        roles.assign(t.owner(),t.id(),target2,staffExecuteRole(t));
        hierarchy.setManager(t.owner(),t.id(),target2,manager2,0);
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->{
                gate.await(5,TimeUnit.SECONDS);
                try {tasks.assign(t.manager(),t.id(),task.id(),target1,0,
                    "task-double-manager-key1");return "OK";}
                catch(IllegalStateException | SecurityException e){return e.getMessage();}
            });
            var second=pool.submit(()->{
                gate.await(5,TimeUnit.SECONDS);
                try {tasks.assign(actor2,t.id(),task.id(),target2,0,
                    "task-double-manager-key2");return "OK";}
                catch(IllegalStateException | SecurityException e){return e.getMessage();}
            });
            gate.countDown();
            String firstResult=first.get(20,TimeUnit.SECONDS),secondResult=second.get(20,TimeUnit.SECONDS);
            if("OK".equals(firstResult))assertThat(secondResult).isEqualTo("TASK_NOT_ACCESSIBLE");
            else {
                assertThat(secondResult).isEqualTo("OK");
                assertThat(firstResult).isEqualTo("TASK_STALE_VERSION");
            }
        }
        assertThat(jdbc.queryForObject("""
            SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?
            """,Long.class,t.id(),task.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event
            WHERE tenant_id=? AND task_id=? AND action_code='ASSIGNED'
            """,Integer.class,t.id(),task.id())).isEqualTo(1);
    }

    @Test void t29ManagerCancellationIsIdempotentAndNotArchival() {
        var t=tenant();
        var task=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),
            DUE,"task-r3-cancel-create-001");
        var cancelled=tasks.cancel(t.manager(),t.id(),task.id(),0,"task-r3-cancel-key-001");
        assertThat(cancelled.state()).isEqualTo(TaskState.CANCELLED);
        assertThat(cancelled.version()).isEqualTo(1);
        assertThat(tasks.cancel(t.manager(),t.id(),task.id(),0,
            "task-r3-cancel-key-001")).isEqualTo(cancelled);
        assertThatThrownBy(()->tasks.archive(t.manager(),t.id(),task.id(),1))
            .hasMessage("TASK_ARCHIVE_REQUIRES_COMPLETED");
        assertThatThrownBy(()->tasks.start(t.staff(),t.id(),task.id(),1))
            .hasMessage("TASK_TRANSITION_INVALID");
        assertThat(tasks.historyMine(t.manager(),t.id(),task.id(),10).getFirst()
            .reasonCode()).isEqualTo("MANAGER_CANCELLED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),task.id())).isEqualTo(2);
    }

    @Test void t30InProgressCancellationForbidsCompletionAndPreservesEvidence() {
        var t=tenant();
        var task=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),
            DUE,"task-r3-progress-create");
        tasks.start(t.staff(),t.id(),task.id(),0,"task-r3-progress-start");
        var cancelled=tasks.cancel(t.manager(),t.id(),task.id(),1,"task-r3-progress-cancel");
        assertThat(cancelled.state()).isEqualTo(TaskState.CANCELLED);
        assertThatThrownBy(()->tasks.complete(t.staff(),t.id(),task.id(),2))
            .hasMessage("TASK_TRANSITION_INVALID");
        assertThatThrownBy(()->tasks.requeue(t.manager(),t.id(),task.id(),2,
            "task-r3-progress-requeue")).hasMessage("TASK_REQUEUE_STATE_INVALID");
        assertThat(tasks.historyMine(t.manager(),t.id(),task.id(),10))
            .extracting(TaskService.Event::action)
            .containsExactly("CANCELLED","STARTED","CREATED");
    }

    @Test void t31RequeueRemovesAssignmentAndManagerMayClaimForNewStaff() {
        var t=tenant();
        var task=tasks.create(t.manager(),t.id(),"General operations",t.staff().userId(),
            DUE,"task-r3-queue-create-001");
        var queued=tasks.requeue(t.manager(),t.id(),task.id(),0,"task-r3-queue-key-001");
        assertThat(queued.state()).isEqualTo(TaskState.QUEUED);
        assertThat(queued.assigneeUserId()).isNull();
        assertThat(tasks.requeue(t.manager(),t.id(),task.id(),0,
            "task-r3-queue-key-001")).isEqualTo(queued);
        assertThatThrownBy(()->tasks.getMine(t.staff(),t.id(),task.id()))
            .hasMessage("TASK_NOT_ACCESSIBLE");
        UUID replacement=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "r3-replacement-"+UUID.randomUUID(),"Replacement")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),t.orgId(),replacement,OrganizationMembershipEntity.Role.MEMBER));
        admitRecipient(t,replacement);
        var assigned=tasks.assign(t.manager(),t.id(),task.id(),replacement,1,
            "task-r3-queue-assign-001");
        assertThat(assigned.state()).isEqualTo(TaskState.OPEN);
        assertThat(assigned.assigneeUserId()).isEqualTo(replacement);
        assertThat(tasks.historyMine(t.manager(),t.id(),task.id(),10).getFirst()
            .from()).isEqualTo(TaskState.QUEUED);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),task.id())).isEqualTo(3);
    }

    @Test void t32RequeueRequiresStoppedWorkAndCannotBeStartedUnassigned() {
        var t=tenant();
        var task=tasks.create(t.manager(),t.id(),"Review document",t.staff().userId(),
            DUE,"task-r3-block-create-001");
        tasks.start(t.staff(),t.id(),task.id(),0,"task-r3-block-start-001");
        assertThatThrownBy(()->tasks.requeue(t.manager(),t.id(),task.id(),1,
            "task-r3-not-blocked-001")).hasMessage("TASK_REQUEUE_STATE_INVALID");
        tasks.block(t.staff(),t.id(),task.id(),1,"task-r3-block-now-001");
        var queued=tasks.requeue(t.manager(),t.id(),task.id(),2,
            "task-r3-block-to-queue");
        assertThat(queued.state()).isEqualTo(TaskState.QUEUED);
        assertThatThrownBy(()->tasks.start(t.staff(),t.id(),task.id(),3))
            .hasMessage("TASK_ASSIGNEE_ONLY");
        assertThatThrownBy(()->tasks.reschedule(t.staff(),t.id(),task.id(),DUE,3,
            "task-r3-staff-edit-001")).isInstanceOf(SecurityException.class);
    }

    @Test void t33CancelledCrmInteractionRequiresExplicitScopedReconciliation() {
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        var open=followups.create(t.manager(),t.id(),source,"Review order",
            t.staff().userId(),DUE,"task-r3-crm-open-001");
        var done=followups.create(t.manager(),t.id(),source,"Check inventory",
            t.staff().userId(),DUE,"task-r3-crm-done-001");
        tasks.start(t.staff(),t.id(),done.id(),0,"task-r3-done-start-001");
        tasks.complete(t.staff(),t.id(),done.id(),1,"task-r3-done-complete-001");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
                row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var pending=reconciliation.pending(t.manager(),t.id(),source,100);
        assertThat(pending).extracting(TaskCrmReconciliationService.Pending::taskId)
            .containsExactly(open.id());
        assertThat(tasks.getMine(t.manager(),t.id(),open.id()).state())
            .isEqualTo(TaskState.OPEN);
        var cancelled=reconciliation.reconcileCancelled(t.manager(),t.id(),source,open.id(),
            0,"task-r3-reconcile-001");
        assertThat(cancelled.state()).isEqualTo(TaskState.CANCELLED);
        assertThat(reconciliation.reconcileCancelled(t.manager(),t.id(),source,open.id(),
            0,"task-r3-reconcile-001")).isEqualTo(cancelled);
        assertThat(reconciliation.pending(t.manager(),t.id(),source,100)).isEmpty();
        assertThat(tasks.getMine(t.manager(),t.id(),done.id()).state())
            .isEqualTo(TaskState.COMPLETED);
        assertThat(tasks.historyMine(t.manager(),t.id(),open.id(),10).getFirst()
            .reasonCode()).isEqualTo("SOURCE_CANCELLED");
    }

    @Test void t34ReconciliationAndQueueRollbackLeaveNoPartialEvents() {
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        var task=followups.create(t.manager(),t.id(),source,"General operations",
            t.staff().userId(),DUE,"task-r3-rollback-create");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
                row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        assertThatThrownBy(()->tx.execute(status->{
            reconciliation.reconcileCancelled(t.manager(),t.id(),source,task.id(),0,
                "task-r3-rollback-key");
            throw new IllegalStateException("TASK_TEST_CRASH_BEFORE_COMMIT");
        })).hasMessage("TASK_TEST_CRASH_BEFORE_COMMIT");
        assertThat(tasks.getMine(t.manager(),t.id(),task.id()).state())
            .isEqualTo(TaskState.OPEN);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),task.id())).isEqualTo(1);
        assertThat(reconciliation.reconcileCancelled(t.manager(),t.id(),source,task.id(),0,
            "task-r3-rollback-key").state()).isEqualTo(TaskState.CANCELLED);
    }

    @Test void t35PostgresqlCancelRacesWithEmployeeCompletionExactlyOneWins() throws Exception {
        try(var conn=dataSource.getConnection()) {
            Assumptions.assumeTrue(conn.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        assertCancellationCompletionRace(false);
        assertCancellationCompletionRace(true);
    }

    private void assertCancellationCompletionRace(boolean reconcile) throws Exception {
        var t=tenant();
        UUID source=reconcile?crmInteraction(t,"OPEN"):null;
        var task=reconcile
            ?followups.create(t.manager(),t.id(),source,"Review order",t.staff().userId(),
                DUE,"task-r3-cancel-race-create")
            :tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),
                DUE,"task-r3-cancel-race-create");
        tasks.start(t.staff(),t.id(),task.id(),0,"task-r3-cancel-race-start");
        if(reconcile)jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',row_version=row_version+1
            WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{
                gate.await(5,TimeUnit.SECONDS);
                try {
                    if(reconcile)reconciliation.reconcileCancelled(t.manager(),t.id(),source,task.id(),1,
                        "task-r3-cancel-race-key");
                    else tasks.cancel(t.manager(),t.id(),task.id(),1,"task-r3-cancel-race-key");
                    return "OK";
                }
                catch(IllegalStateException e){return e.getMessage();}
            });
            var b=pool.submit(()->{
                gate.await(5,TimeUnit.SECONDS);
                try {tasks.complete(t.staff(),t.id(),task.id(),1,
                    "task-r3-complete-race-key");return "OK";}
                catch(IllegalStateException e){return e.getMessage();}
            });
            gate.countDown();
            assertThat(java.util.List.of(a.get(20,TimeUnit.SECONDS),
                b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(
                    "OK","TASK_STALE_VERSION");
        }
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),task.id())).isEqualTo(3);
    }

    @Test void t36PostgresqlRequeueRacesWithReassignmentExactlyOneWins() throws Exception {
        try(var conn=dataSource.getConnection()) {
            Assumptions.assumeTrue(conn.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        UUID target=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "r3-race-target-"+UUID.randomUUID(),"Replacement")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),t.orgId(),target,OrganizationMembershipEntity.Role.MEMBER));
        admitRecipient(t,target);
        var task=tasks.create(t.manager(),t.id(),"General operations",t.staff().userId(),
            DUE,"task-r3-queue-race-create");
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{
                gate.await(5,TimeUnit.SECONDS);
                try {tasks.requeue(t.manager(),t.id(),task.id(),0,
                    "task-r3-queue-race-key");return "OK";}
                catch(IllegalStateException e){return e.getMessage();}
            });
            var b=pool.submit(()->{
                gate.await(5,TimeUnit.SECONDS);
                try {tasks.assign(t.manager(),t.id(),task.id(),target,0,
                    "task-r3-assign-race-key");return "OK";}
                catch(IllegalStateException e){return e.getMessage();}
            });
            gate.countDown();
            assertThat(java.util.List.of(a.get(20,TimeUnit.SECONDS),
                b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(
                    "OK","TASK_STALE_VERSION");
        }
        assertThat(jdbc.queryForObject("""
            SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?
            """,Long.class,t.id(),task.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),task.id())).isEqualTo(2);
    }

    @Test void t37ReconciliationRejectsUnrelatedSourceAndForeignTenantWithoutTaskMutation() {
        var a=tenant();var b=tenant();
        UUID aSource=crmInteraction(a,"OPEN");
        UUID otherSource=crmInteraction(a,"OPEN");
        UUID foreignSource=crmInteraction(b,"OPEN");
        var task=followups.create(a.manager(),a.id(),aSource,"Review order",
            a.staff().userId(),DUE,"task-review-reconcile-source-001");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
            row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,a.id(),aSource);
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
            row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,a.id(),otherSource);
        assertThatThrownBy(()->reconciliation.reconcileCancelled(a.manager(),a.id(),
            otherSource,task.id(),0,"task-review-wrong-source-001"))
            .hasMessage("TASK_CRM_SOURCE_NOT_CANCELLED");
        assertThatThrownBy(()->reconciliation.reconcileCancelled(a.manager(),a.id(),
            foreignSource,task.id(),0,"task-review-foreign-source-001"))
            .hasMessage("TASK_CRM_SOURCE_NOT_CANCELLED");
        assertThatThrownBy(()->reconciliation.reconcileCancelled(b.manager(),b.id(),
            foreignSource,task.id(),0,"task-review-foreign-tenant-001"))
            .isInstanceOf(TaskConflictException.class).hasMessage("TASK_CRM_SOURCE_NOT_CANCELLED");
        assertThat(tasks.getMine(a.manager(),a.id(),task.id()).state())
            .isEqualTo(TaskState.OPEN);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,a.id(),task.id())).isEqualTo(1);
    }

    @Test void t38PostgresqlSourceCancellationSerializesAgainstFollowupCreation()
             throws Exception {
        try(var conn=dataSource.getConnection()) {
            Assumptions.assumeTrue(conn.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        var created=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var closureStarted=new CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->tx.execute(status->{
                var task=followups.create(t.manager(),t.id(),source,"Review order",
                    t.staff().userId(),DUE,"task-review-source-race-001");
                created.countDown();
                try {
                    if(!release.await(15,TimeUnit.SECONDS))
                        throw new IllegalStateException("TASK_SOURCE_RACE_TIMEOUT");
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return task;
            }));
            assertThat(created.await(15,TimeUnit.SECONDS)).isTrue();
            var second=pool.submit(()->{
                closureStarted.countDown();
                return jdbc.update("""
                    UPDATE crm.customer_interaction SET status='CANCELLED',
                    row_version=row_version+1 WHERE tenant_id=? AND id=?
                    """,t.id(),source);
            });
            assertThat(closureStarted.await(10,TimeUnit.SECONDS)).isTrue();
            release.countDown();
            var task=first.get(25,TimeUnit.SECONDS);
            assertThat(second.get(25,TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(followups.getMine(t.manager(),t.id(),task.id()).interactionId())
                .isEqualTo(source);
            assertThatThrownBy(()->followups.create(t.manager(),t.id(),source,
                "Review order",t.staff().userId(),DUE,"task-review-source-race-new-001"))
                .hasMessage("TASK_CRM_INTERACTION_NOT_ACTIVE");
            assertThat(followups.create(t.manager(),t.id(),source,"Review order",
                t.staff().userId(),DUE,"task-review-source-race-001").id())
                .isEqualTo(task.id());
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.task_crm_followup
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.id(),source)).isEqualTo(1);
        } finally {release.countDown();}
    }

    @Test void t39ManagerQueuePaginatesAndHidesUnassignedTasksFromEmployee() {
        var t=tenant();
        var created=new java.util.ArrayList<TaskService.Task>();
        for(int i=0;i<5;i++) {
            var task=tasks.create(t.manager(),t.id(),"General operations",
                t.staff().userId(),DUE,"task-r31-queue-"+i+"-001");
            tasks.requeue(t.manager(),t.id(),task.id(),0,"task-r31-requeue-"+i+"-001");
            created.add(task);
        }
        var seen=new java.util.HashSet<UUID>();
        UUID cursor=null;
        do {
            var page=tasks.managerQueue(t.manager(),t.id(),2,cursor);
            assertThat(page.items().size()).isBetween(1,2);
            for(var task:page.items()){
                assertThat(task.state()).isEqualTo(TaskState.QUEUED);
                assertThat(task.assigneeUserId()).isNull();
                assertThat(seen.add(task.id())).isTrue();
            }
            cursor=page.nextAfterId();
        }while(cursor!=null);
        assertThat(seen).containsExactlyInAnyOrderElementsOf(
            created.stream().map(TaskService.Task::id).toList());
        assertThatThrownBy(()->tasks.managerQueue(t.staff(),t.id(),2,null))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.managerQueue(t.manager(),t.id(),101,null))
            .hasMessage("TASK_QUEUE_PAGE_INVALID");
        for(var task:created) {
            assertThatThrownBy(()->tasks.getMine(t.staff(),t.id(),task.id()))
                .hasMessage("TASK_NOT_ACCESSIBLE");
        }
    }

    @Test void t40ManagerQueueCannotExposeAnotherTenantOrUnauthorizedRole() {
        var a=tenant();
        var b=tenant();
        var task=tasks.create(a.manager(),a.id(),"General operations",
            a.staff().userId(),DUE,"task-r31-isolate-001");
        tasks.requeue(a.manager(),a.id(),task.id(),0,"task-r31-isolate-queue-001");
        assertThat(tasks.managerQueue(b.manager(),b.id(),20,null).items())
            .extracting(TaskService.Task::id).doesNotContain(task.id());
        assertThat(tasks.managerQueue(a.manager(),a.id(),20,null).items())
            .extracting(TaskService.Task::id).contains(task.id());
        assertThatThrownBy(()->tasks.managerQueue(b.staff(),a.id(),20,null))
            .isInstanceOf(SecurityException.class);
    }

    @Test void xdDisabledEmployeeLosesAccessButManagerCanReviewAndTransferOpenWork() {
        var a=tenant();
        var b=tenant();
        var open=tasks.create(a.manager(),a.id(),"Review order",a.staff().userId(),
                DUE,"xd-open-work-001");
        var running=tasks.create(a.manager(),a.id(),"Review document",a.staff().userId(),
                DUE,"xd-running-work-001");
        tasks.start(a.staff(),a.id(),running.id(),running.version());
        var finished=tasks.create(a.manager(),a.id(),"General operations",a.staff().userId(),
                DUE,"xd-finished-work-001");
        var started=tasks.start(a.staff(),a.id(),finished.id(),finished.version());
        tasks.complete(a.staff(),a.id(),finished.id(),started.version());
        var blocked=tasks.create(a.manager(),a.id(),"Check inventory",a.staff().userId(),
                DUE,"xd-blocked-work-001");
        var blockedStarted=tasks.start(a.staff(),a.id(),blocked.id(),blocked.version());
        var stopped=tasks.block(a.staff(),a.id(),blocked.id(),blockedStarted.version());
        var queued=tasks.create(a.manager(),a.id(),"Review order",a.staff().userId(),
                DUE,"xd-queued-work-001");
        tasks.requeue(a.manager(),a.id(),queued.id(),queued.version(),"xd-queue-work-001");

        // The same identity can operate in another tenant; local suspension must not leak.
        memberships.saveAndFlush(new OrganizationMembershipEntity(
                UUID.randomUUID(),b.orgId(),a.staff().userId(),OrganizationMembershipEntity.Role.MEMBER));
        roles.assign(b.owner(),b.id(),a.staff().userId(),staffExecuteRole(b));
        hierarchy.setManager(b.owner(),b.id(),a.staff().userId(),b.manager().userId(),0);
        var other=tasks.create(b.manager(),b.id(),"Review document",a.staff().userId(),
                DUE,"xd-other-tenant-work-001");
        assertThat(tasks.managerUnavailableAssigneeTasks(a.manager(),a.id(),10,null).items()).isEmpty();
        assertThatThrownBy(()->tasks.managerUnavailableAssigneeTasks(a.staff(),a.id(),10,null))
                .isInstanceOf(SecurityException.class);

        tenantAccessStatus.suspendMember(a.owner(),a.id(),a.staff().userId());
        assertThatThrownBy(()->tasks.getMine(a.staff(),a.id(),open.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.complete(a.staff(),a.id(),running.id(),running.version()+1))
                .isInstanceOf(SecurityException.class);
        var first=tasks.managerUnavailableAssigneeTasks(a.manager(),a.id(),1,null);
        assertThat(first.items()).hasSize(1);
        assertThat(first.nextAfterId()).isNotNull();
        var second=tasks.managerUnavailableAssigneeTasks(a.manager(),a.id(),1,first.nextAfterId());
        assertThat(second.items()).hasSize(1);
        assertThat(second.nextAfterId()).isNotNull();
        var third=tasks.managerUnavailableAssigneeTasks(a.manager(),a.id(),1,second.nextAfterId());
        assertThat(third.items()).hasSize(1);
        assertThat(third.nextAfterId()).isNull();
        assertThat(java.util.List.of(first.items().getFirst().id(),second.items().getFirst().id(),
                third.items().getFirst().id()))
                .containsExactlyInAnyOrder(open.id(),running.id(),blocked.id());
        assertThat(tasks.managerUnavailableAssigneeTasks(a.manager(),a.id(),10,null).items())
                .contains(stopped);
        assertThat(tasks.start(a.staff(),b.id(),other.id(),other.version()).state())
                .isEqualTo(TaskState.IN_PROGRESS);
        assertThat(tasks.managerUnavailableAssigneeTasks(b.manager(),b.id(),10,null).items()).isEmpty();
        assertThatThrownBy(()->tasks.managerUnavailableAssigneeTasks(b.manager(),a.id(),10,null))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.managerUnavailableAssigneeTasks(a.staff(),a.id(),10,null))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.managerUnavailableAssigneeTasks(a.manager(),a.id(),101,null))
                .hasMessage("TASK_QUEUE_PAGE_INVALID");

        UUID successor=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "xd-successor-"+UUID.randomUUID(),"Successor")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
                UUID.randomUUID(),a.orgId(),successor,OrganizationMembershipEntity.Role.MEMBER));
        admitRecipient(a,successor);
        var assigned=tasks.assign(a.manager(),a.id(),open.id(),successor,open.version(),
                "xd-transfer-work-001");
        assertThat(tasks.getMine(verified(successor),a.id(),open.id()).assigneeUserId())
                .isEqualTo(successor);
        assertThat(assigned.version()).isEqualTo(open.version()+1);
        assertThat(tasks.managerUnavailableAssigneeTasks(a.manager(),a.id(),10,null).items())
                .extracting(TaskService.Task::id).containsExactlyInAnyOrder(running.id(),blocked.id());
        var transferred=tasks.assign(a.manager(),a.id(),blocked.id(),successor,stopped.version(),
                "xd-transfer-blocked-001");
        assertThat(transferred.state()).isEqualTo(TaskState.BLOCKED);
        assertThat(transferred.dueAt()).isEqualTo(stopped.dueAt());
        assertThat(transferred.version()).isEqualTo(stopped.version()+1);
        assertThat(tasks.assign(a.manager(),a.id(),blocked.id(),successor,stopped.version(),
                "xd-transfer-blocked-001")).isEqualTo(transferred);
        assertThat(tasks.historyMine(a.manager(),a.id(),blocked.id(),10))
                .extracting(TaskService.Event::action)
                .containsExactly("ASSIGNED","BLOCKED","STARTED","CREATED");
        var assignment=tasks.historyMine(a.manager(),a.id(),blocked.id(),10).getFirst();
        assertThat(assignment.previousAssigneeUserId()).isEqualTo(a.staff().userId());
        assertThat(assignment.nextAssigneeUserId()).isEqualTo(successor);
        assertThat(assignment.actorUserId()).isEqualTo(a.manager().userId());
        assertThat(tasks.resume(verified(successor),a.id(),blocked.id(),transferred.version()).state())
                .isEqualTo(TaskState.IN_PROGRESS);
        assertThat(tasks.managerUnavailableAssigneeTasks(a.manager(),a.id(),10,null).items())
                .extracting(TaskService.Task::id).containsExactly(running.id());
        // IN_PROGRESS recovery must not bypass its existing stop-work transition.
        assertThatThrownBy(()->tasks.assign(a.manager(),a.id(),running.id(),successor,
                running.version()+1,"xd-running-transfer-001"))
                .hasMessage("TASK_REASSIGN_STATE_INVALID");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
                """,Integer.class,a.id(),running.id())).isEqualTo(2);
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(b.manager(),a.id(),running.id(),
                running.version()+1,"xd-stop-foreign-001")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(a.owner(),a.id(),running.id(),
                running.version(),"xd-stop-stale-001")).hasMessage("TASK_STALE_VERSION");
        var recovered=tasks.stopUnavailableAssigneeWork(a.owner(),a.id(),running.id(),
                running.version()+1,"xd-stop-running-001");
        assertThat(recovered.state()).isEqualTo(TaskState.BLOCKED);
        assertThat(recovered.version()).isEqualTo(running.version()+2);
        assertThat(recovered.assigneeUserId()).isEqualTo(a.staff().userId());
        assertThat(recovered.dueAt()).isEqualTo(running.dueAt());
        assertThat(recovered.createdBy()).isEqualTo(running.createdBy());
        assertThat(tasks.stopUnavailableAssigneeWork(a.owner(),a.id(),running.id(),
                running.version()+1,"xd-stop-running-001")).isEqualTo(recovered);
        var recoveryEvent=tasks.historyMine(a.manager(),a.id(),running.id(),10).getFirst();
        assertThat(recoveryEvent.action()).isEqualTo("BLOCKED");
        assertThat(recoveryEvent.reasonCode()).isEqualTo("ASSIGNEE_UNAVAILABLE");
        assertThat(recoveryEvent.actorUserId()).isEqualTo(a.owner().userId());
        assertThat(recoveryEvent.from()).isEqualTo(TaskState.IN_PROGRESS);
        assertThat(recoveryEvent.to()).isEqualTo(TaskState.BLOCKED);
        assertThat(recoveryEvent.previousAssigneeUserId()).isEqualTo(a.staff().userId());
        assertThat(recoveryEvent.nextAssigneeUserId()).isEqualTo(a.staff().userId());
        assertThat(tasks.managerUnavailableAssigneeTasks(a.manager(),a.id(),10,null).items())
                .containsExactly(recovered);
        var recoveredAssignment=tasks.assign(a.manager(),a.id(),running.id(),successor,
                recovered.version(),"xd-running-transfer-002");
        var resumed=tasks.resume(verified(successor),a.id(),running.id(),recoveredAssignment.version());
        var completed=tasks.complete(verified(successor),a.id(),running.id(),resumed.version());
        assertThat(completed.state()).isEqualTo(TaskState.COMPLETED);
        assertThat(completed.dueAt()).isEqualTo(running.dueAt());
        assertThat(tasks.historyMine(a.manager(),a.id(),running.id(),10))
                .extracting(TaskService.Event::action)
                .containsExactly("COMPLETED","RESUMED","ASSIGNED","BLOCKED","STARTED","CREATED");
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(a.owner(),a.id(),running.id(),
                running.version()+1,"xd-stop-running-001")).hasMessage("TASK_RECEIPT_SUPERSEDED");
        tenantAccessStatus.restoreMember(a.owner(),a.id(),a.staff().userId());
        assertThat(tasks.managerUnavailableAssigneeTasks(a.manager(),a.id(),10,null).items()).isEmpty();
        assertThatThrownBy(()->tasks.getMine(a.staff(),a.id(),running.id()))
                .isInstanceOf(SecurityException.class);
        assertThat(tasks.getMine(verified(successor),a.id(),running.id())).isEqualTo(completed);
        assertThatThrownBy(()->tasks.getMine(a.staff(),a.id(),blocked.id()))
                .isInstanceOf(SecurityException.class);
        assertThat(tasks.getMine(verified(successor),a.id(),blocked.id()).assigneeUserId())
                .isEqualTo(successor);
        assertThat(tasks.managerQueue(a.manager(),a.id(),10,null).items())
                .extracting(TaskService.Task::id).containsExactly(queued.id());
    }

    @Test void xdUnavailableRecoveryRejectsActiveAssigneeAndRollsBackAtomically() {
        var t=tenant();
        var open=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"xd-recovery-open-001");
        var running=tasks.start(t.staff(),t.id(),open.id(),open.version());
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(t.staff(),t.id(),running.id(),
                running.version(),"xd-stop-staff-001")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),
                running.version(),null)).hasMessage("TASK_REQUEST_KEY_INVALID");
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),
                running.version(),"xd-stop-active-001")).hasMessage("TASK_ASSIGNEE_AVAILABLE");
        UUID role=staffExecuteRole(t);
        var alternative=roles.createRole(t.owner(),t.id(),"XD_ALT_EXECUTE","Alternative executor");
        roles.grant(t.owner(),t.id(),alternative.id(),DomainPermission.TASK_EXECUTE);
        roles.assign(t.owner(),t.id(),t.staff().userId(),alternative.id());
        roles.revoke(t.owner(),t.id(),role,DomainPermission.TASK_EXECUTE);
        assertThat(tasks.managerUnavailableAssigneeTasks(t.manager(),t.id(),10,null).items()).isEmpty();
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),
                running.version(),"xd-stop-role-only-001")).hasMessage("TASK_ASSIGNEE_AVAILABLE");
        roles.activateRole(t.owner(),t.id(),alternative.id(),false);
        assertThat(tasks.managerUnavailableAssigneeTasks(t.manager(),t.id(),10,null).items()).containsExactly(running);
        assertThatThrownBy(()->tasks.complete(t.staff(),t.id(),running.id(),running.version()))
                .isInstanceOf(SecurityException.class);
        var permissionTx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        permissionTx.executeWithoutResult(status->{
            assertThat(tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),running.version(),
                    "xd-stop-permission-001").state()).isEqualTo(TaskState.BLOCKED);
            status.setRollbackOnly();
        });
        assertThat(tasks.getMine(t.manager(),t.id(),running.id())).isEqualTo(running);
        roles.activateRole(t.owner(),t.id(),alternative.id(),true);
        assertThat(tasks.managerUnavailableAssigneeTasks(t.manager(),t.id(),10,null).items()).isEmpty();
        roles.unassign(t.owner(),t.id(),t.staff().userId(),alternative.id());
        assertThat(tasks.managerUnavailableAssigneeTasks(t.manager(),t.id(),10,null).items()).containsExactly(running);
        roles.grant(t.owner(),t.id(),role,DomainPermission.TASK_EXECUTE);
        assertThat(tasks.managerUnavailableAssigneeTasks(t.manager(),t.id(),10,null).items()).isEmpty();
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),
                running.version(),"xd-stop-regranted-001")).hasMessage("TASK_ASSIGNEE_AVAILABLE");
        tenantAccessStatus.suspendMember(t.owner(),t.id(),t.staff().userId());
        UUID managerRole=jdbc.queryForObject("""
            SELECT a.role_id FROM public.iam_tenant_user_role a
            JOIN public.iam_tenant_role_permission p ON p.tenant_id=a.tenant_id AND p.role_id=a.role_id
            WHERE a.tenant_id=? AND a.user_id=? AND p.permission_code='TASK_MANAGE'
            """,UUID.class,t.id(),t.manager().userId());
        roles.grant(t.owner(),t.id(),managerRole,DomainPermission.TASK_EXECUTE);
        var other=tasks.create(t.manager(),t.id(),"Review document",t.manager().userId(),DUE,"xd-recovery-other-001");
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),other.id(),
                other.version(),"xd-stop-open-001")).hasMessage("TASK_RECOVERY_STATE_INVALID");
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        tx.executeWithoutResult(status->{
            var stopped=tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),
                    running.version(),"xd-stop-rollback-001");
            assertThat(stopped.state()).isEqualTo(TaskState.BLOCKED);
            status.setRollbackOnly();
        });
        assertThat(tasks.getMine(t.manager(),t.id(),running.id())).isEqualTo(running);
        assertThat(tasks.historyMine(t.manager(),t.id(),running.id(),10))
                .extracting(TaskService.Event::action).containsExactly("STARTED","CREATED");
        var stopped=tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),
                running.version(),"xd-stop-rollback-001");
        assertThat(stopped.state()).isEqualTo(TaskState.BLOCKED);
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),other.id(),
                other.version(),"xd-stop-rollback-001")).hasMessage("TASK_REQUEST_REPLAY_CONFLICT");
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),
                stopped.version(),"xd-stop-again-001")).hasMessage("TASK_RECOVERY_STATE_INVALID");
        tenantAccessStatus.restoreMember(t.owner(),t.id(),t.staff().userId());
        // A committed receipt remains valid after restoration until superseded.
        assertThat(tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),
                running.version(),"xd-stop-rollback-001")).isEqualTo(stopped);
        UUID recoveryRole=jdbc.queryForObject("SELECT id FROM public.iam_tenant_role WHERE tenant_id=? AND role_code='TASK_OWNER_RECOVERY'",
            UUID.class,t.id());
        roles.revoke(t.owner(),t.id(),recoveryRole,DomainPermission.TASK_READ);
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),
                running.version(),"xd-stop-rollback-001")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(t.manager(),t.id(),running.id(),
                running.version(),"xd-stop-rollback-001")).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),running.id())).isEqualTo(3);
    }

    private VerifiedActor xdPlatformAdmin() {
        UUID admin=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "xd-recovery-admin-"+UUID.randomUUID(),"Recovery admin")).getId();
        jdbc.update("""
            INSERT INTO public.iam_global_role_assignment(id,user_id,role,granted_at)
            VALUES (?,?,?,?)
            """,UUID.randomUUID(),admin,"PLATFORM_ADMIN",java.sql.Timestamp.from(Instant.now()));
        return verified(admin);
    }

    @Test void xdGlobalSuspensionAllowsRecoveryWithoutChangingMembership() {
        var t=tenant();
        var admin=xdPlatformAdmin();
        var open=tasks.create(t.manager(),t.id(),"Check inventory",t.staff().userId(),DUE,"xd-global-task-001");
        var running=tasks.start(t.staff(),t.id(),open.id(),open.version());
        globalAccountStatus.suspendAccount(admin,t.staff().userId());
        assertThat(tasks.managerUnavailableAssigneeTasks(t.manager(),t.id(),10,null).items())
                .containsExactly(running);
        var stopped=tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),
                running.version(),"xd-global-stop-001");
        assertThat(stopped.state()).isEqualTo(TaskState.BLOCKED);
        assertThat(jdbc.queryForObject("""
            SELECT status FROM public.iam_org_membership WHERE organization_id=? AND user_id=?
            """,String.class,t.orgId(),t.staff().userId())).isEqualTo("ACTIVE");
        assertThatThrownBy(()->tasks.resume(t.staff(),t.id(),running.id(),stopped.version()))
                .isInstanceOf(SecurityException.class);
        globalAccountStatus.restoreAccount(admin,t.staff().userId());
        assertThat(tasks.managerUnavailableAssigneeTasks(t.manager(),t.id(),10,null).items()).isEmpty();
        assertThat(tasks.getMine(t.staff(),t.id(),running.id())).isEqualTo(stopped);
    }

    @Test void xdPostgresqlUnavailableRecoverySerializesWithMembershipAndGlobalRestore() throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                    .toLowerCase().contains("postgresql"));
        }
        for(boolean global:new boolean[]{false,true})
            for(boolean recoveryFirst:new boolean[]{false,true})
                xdRecoveryRestoreRace(global,recoveryFirst);
        // Extend the already mandatory PostgreSQL method without changing
        // exact-SHA test cardinality or its historical H2 skip contract.
        for(boolean recoveryFirst:new boolean[]{false,true})
            for(String variant:java.util.List.of("GRANT","ACTIVATE","ASSIGN"))
                xdEffectivePermissionRestoreRace(variant,recoveryFirst);
        for(boolean completionFirst:new boolean[]{false,true})
            xdEffectivePermissionRevokeRace(completionFirst);
        xdConcurrentManagersRecovery();
        for(boolean creationFirst:new boolean[]{true,false})
            xdOffboardCreationRace(creationFirst);
        xdRehireWaitsForCommittedRecovery();
        for(boolean assign:new boolean[]{false,true})
            for(boolean recoveryFirst:new boolean[]{false,true})
                xdTransferRestoreRace(assign,recoveryFirst);
    }

    private void xdTransferRestoreRace(boolean assign,boolean recoveryFirst) throws Exception {
        var t=tenant();
        var task=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"xd-transfer-race-create");
        if(assign){
            UUID ownerRole=jdbc.queryForObject("SELECT id FROM public.iam_tenant_role WHERE tenant_id=? AND role_code='TASK_OWNER_RECOVERY'",
                UUID.class,t.id());
            roles.grant(t.owner(),t.id(),ownerRole,DomainPermission.TASK_EXECUTE);
        }
        tenantAccessStatus.suspendMember(t.owner(),t.id(),t.staff().userId());
        Runnable restore=()->tenantAccessStatus.restoreMember(t.owner(),t.id(),t.staff().userId());
        Runnable transfer=()->{
            if(assign)tasks.ownerAssignForRecovery(t.owner(),t.id(),task.id(),t.owner().userId(),
                task.version(),"xd-transfer-race-key");
            else tasks.ownerRequeueForRecovery(t.owner(),t.id(),task.id(),task.version(),"xd-transfer-race-key");
        };
        xdOrderedPermissionRace(recoveryFirst?transfer:restore,recoveryFirst?restore:transfer,
            recoveryFirst?null:"TASK_ASSIGNEE_AVAILABLE",false);
        var current=tasks.getMine(t.manager(),t.id(),task.id());
        assertThat(current.version()).isEqualTo(task.version()+(recoveryFirst?1:0));
        assertThat(current.state()).isEqualTo(recoveryFirst&&!assign?TaskState.QUEUED:TaskState.OPEN);
        assertThat(current.assigneeUserId()).isEqualTo(recoveryFirst?(assign?t.owner().userId():null):t.staff().userId());
        assertThat(current.dueAt()).isEqualTo(task.dueAt());
        assertThat(tasks.historyMine(t.manager(),t.id(),task.id(),10)).hasSize(recoveryFirst?2:1);
        if(recoveryFirst){
            transfer.run();
            assertThat(tasks.getMine(t.manager(),t.id(),task.id())).isEqualTo(current);
            assertThat(tasks.historyMine(t.manager(),t.id(),task.id(),10)).hasSize(2);
        }
    }

    private long membershipVersion(Tenant t){
        return jdbc.queryForObject("""
            SELECT row_version FROM public.iam_org_membership WHERE organization_id=? AND user_id=?
            """,Long.class,t.orgId(),t.staff().userId());
    }

    private void xdOffboardCreationRace(boolean creationFirst) throws Exception {
        var t=tenant();
        long version=membershipVersion(t);
        String key="xd-offboard-create-001";
        Runnable create=()->tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,key);
        Runnable offboard=()->separation.offboard(t.owner(),t.id(),t.staff().userId(),version);
        xdOrderedPermissionRace(creationFirst?create:offboard,creationFirst?offboard:create,null,!creationFirst);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_item WHERE tenant_id=?",
            Integer.class,t.id())).isEqualTo(creationFirst?1:0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=?",
            Integer.class,t.id())).isEqualTo(creationFirst?1:0);
        assertThat(jdbc.queryForObject("SELECT status FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",
            String.class,t.orgId(),t.staff().userId())).isEqualTo("LEFT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_user_role WHERE tenant_id=? AND user_id=?",
            Integer.class,t.id(),t.staff().userId())).isZero();
        assertThat(recovery.review(t.owner(),t.id(),t.staff().userId()).pending().get(EmployeeResponsibilityProbe.Domain.TASKS))
            .isEqualTo(creationFirst?1L:0L);
    }

    private void xdRehireWaitsForCommittedRecovery() throws Exception {
        var t=tenant();
        var task=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"xd-rehire-task-001");
        long leftVersion=separation.offboard(t.owner(),t.id(),t.staff().userId(),membershipVersion(t)).rowVersion();
        UUID key=UUID.randomUUID();
        assertThatThrownBy(()->enrollment.rehire(t.owner(),t.id(),t.staff().userId(),leftVersion,key))
            .isInstanceOfSatisfying(IamLifecycleException.class,e->
                assertThat(e.code()).isEqualTo(IamLifecycleException.Code.IAM_RESPONSIBILITY_RECOVERY_REQUIRED));
        var receipt=new java.util.concurrent.atomic.AtomicReference<TenantMemberEnrollmentService.Invitation>();
        Runnable requeue=()->tasks.ownerRequeueForRecovery(t.owner(),t.id(),task.id(),task.version(),"xd-rehire-requeue-001");
        Runnable rehire=()->receipt.set(enrollment.rehire(t.owner(),t.id(),t.staff().userId(),leftVersion,key));
        xdOrderedPermissionRace(requeue,rehire,null,false);
        var issued=receipt.get();
        assertThat(issued).isNotNull();
        assertThat(issued.generation()).isGreaterThan(1L);
        assertThat(enrollment.rehire(t.owner(),t.id(),t.staff().userId(),leftVersion,key)).isEqualTo(issued);
        assertThat(recovery.review(t.owner(),t.id(),t.staff().userId()).clear()).isTrue();
        assertThat(enrollment.acceptVersioned(t.staff(),t.id(),issued.invitationId(),issued.generation(),issued.rowVersion()).status()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_user_role WHERE tenant_id=? AND user_id=?",
            Integer.class,t.id(),t.staff().userId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_effective_reporting_line WHERE tenant_id=? AND employee_id=?",
            Integer.class,t.id(),t.staff().userId())).isZero();
        var queued=tasks.getMine(t.manager(),t.id(),task.id());
        assertThat(queued.state()).isEqualTo(TaskState.QUEUED);
        assertThat(queued.assigneeUserId()).isNull();
        assertThat(queued.version()).isEqualTo(task.version()+1);
        assertThat(tasks.historyMine(t.manager(),t.id(),task.id(),10)).extracting(TaskService.Event::action)
            .containsExactly("REQUEUED","CREATED");
        assertThatThrownBy(()->tasks.start(t.staff(),t.id(),task.id(),queued.version())).isInstanceOf(SecurityException.class);
    }

    private void xdOrderedPermissionRace(Runnable winner,Runnable waiter,
                                         String expectedDenial,boolean securityDenial) throws Exception {
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        var held=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var holderPid=new java.util.concurrent.CompletableFuture<Integer>();
        var waiterPid=new java.util.concurrent.CompletableFuture<Integer>();
        try(var pool=Executors.newFixedThreadPool(2)) {
            try {
                var first=pool.submit(()->tx.execute(status->{
                    holderPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    winner.run();
                    held.countDown();
                    try {
                        if(!release.await(20,TimeUnit.SECONDS))throw new IllegalStateException("XD_PERMISSION_RACE_TIMEOUT");
                    }catch(InterruptedException e){
                        Thread.currentThread().interrupt();throw new IllegalStateException(e);
                    }
                    return true;
                }));
                assertThat(held.await(10,TimeUnit.SECONDS)).isTrue();
                var second=pool.submit(()->tx.execute(status->{
                    waiterPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    waiter.run();
                    return true;
                }));
                int holder=holderPid.get(5,TimeUnit.SECONDS),waiting=waiterPid.get(5,TimeUnit.SECONDS);
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
                boolean blocked=false;
                while(System.nanoTime()<deadline) {
                    blocked=Boolean.TRUE.equals(jdbc.queryForObject(
                        "SELECT CAST(? AS INTEGER)=ANY(pg_blocking_pids(?))",Boolean.class,holder,waiting));
                    if(blocked)break;
                    Thread.sleep(20);
                }
                assertThat(blocked).as("actual PostgreSQL permission/recovery lock wait").isTrue();
                release.countDown();
                assertThat(first.get(15,TimeUnit.SECONDS)).isTrue();
                if(securityDenial)assertThatThrownBy(()->second.get(15,TimeUnit.SECONDS))
                    .isInstanceOf(java.util.concurrent.ExecutionException.class)
                    .hasRootCauseInstanceOf(SecurityException.class);
                else if(expectedDenial!=null)assertThatThrownBy(()->second.get(15,TimeUnit.SECONDS))
                    .isInstanceOf(java.util.concurrent.ExecutionException.class)
                    .hasRootCauseMessage(expectedDenial);
                else assertThat(second.get(15,TimeUnit.SECONDS)).isTrue();
            } finally {release.countDown();}
        }
    }

    private void xdEffectivePermissionRestoreRace(String variant,boolean recoveryFirst) throws Exception {
        var t=tenant();
        UUID role=staffExecuteRole(t);
        var open=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"xd-perm-race-task-001");
        var running=tasks.start(t.staff(),t.id(),open.id(),open.version());
        Runnable restore;
        switch(variant){
            case "GRANT" -> {
                roles.revoke(t.owner(),t.id(),role,DomainPermission.TASK_EXECUTE);
                restore=()->roles.grant(t.owner(),t.id(),role,DomainPermission.TASK_EXECUTE);
            }
            case "ACTIVATE" -> {
                roles.activateRole(t.owner(),t.id(),role,false);
                restore=()->roles.activateRole(t.owner(),t.id(),role,true);
            }
            case "ASSIGN" -> {
                roles.unassign(t.owner(),t.id(),t.staff().userId(),role);
                restore=()->roles.assign(t.owner(),t.id(),t.staff().userId(),role);
            }
            default -> throw new AssertionError(variant);
        }
        assertThat(tasks.managerUnavailableAssigneeTasks(t.manager(),t.id(),10,null).items()).containsExactly(running);
        Runnable stop=()->tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),running.version(),"xd-perm-race-stop-001");
        xdOrderedPermissionRace(recoveryFirst?stop:restore,recoveryFirst?restore:stop,
                recoveryFirst?null:"TASK_ASSIGNEE_AVAILABLE",false);
        var current=tasks.getMine(t.manager(),t.id(),running.id());
        assertThat(current.state()).isEqualTo(recoveryFirst?TaskState.BLOCKED:TaskState.IN_PROGRESS);
        assertThat(current.version()).isEqualTo(running.version()+(recoveryFirst?1:0));
        assertThat(current.assigneeUserId()).isEqualTo(running.assigneeUserId());
        assertThat(current.dueAt()).isEqualTo(running.dueAt());
        assertThat(current.createdBy()).isEqualTo(running.createdBy());
        assertThat(jdbc.queryForList("""
            SELECT action_code FROM crm.task_event WHERE tenant_id=? AND task_id=? ORDER BY new_version
            """,String.class,t.id(),running.id())).containsExactlyElementsOf(recoveryFirst?
                java.util.List.of("CREATED","STARTED","BLOCKED"):java.util.List.of("CREATED","STARTED"));
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
              AND reason_code='ASSIGNEE_UNAVAILABLE' AND actor_user_id=?
            """,Integer.class,t.id(),running.id(),t.owner().userId())).isEqualTo(recoveryFirst?1:0);
        assertThat(tasks.managerUnavailableAssigneeTasks(t.manager(),t.id(),10,null).items()).isEmpty();
        var resumed=recoveryFirst?tasks.resume(t.staff(),t.id(),current.id(),current.version()):current;
        assertThat(tasks.complete(t.staff(),t.id(),resumed.id(),resumed.version()).state()).isEqualTo(TaskState.COMPLETED);
    }

    private void xdEffectivePermissionRevokeRace(boolean completionFirst) throws Exception {
        var t=tenant();
        UUID role=staffExecuteRole(t);
        var open=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"xd-revoke-race-task-001");
        var running=tasks.start(t.staff(),t.id(),open.id(),open.version());
        Runnable complete=()->tasks.complete(t.staff(),t.id(),running.id(),running.version(),"xd-revoke-race-complete-001");
        Runnable revoke=()->roles.revoke(t.owner(),t.id(),role,DomainPermission.TASK_EXECUTE);
        xdOrderedPermissionRace(completionFirst?complete:revoke,completionFirst?revoke:complete,null,!completionFirst);
        var current=tasks.getMine(t.manager(),t.id(),running.id());
        assertThat(current.state()).isEqualTo(completionFirst?TaskState.COMPLETED:TaskState.IN_PROGRESS);
        assertThat(current.version()).isEqualTo(running.version()+(completionFirst?1:0));
        assertThat(jdbc.queryForList("""
            SELECT action_code FROM crm.task_event WHERE tenant_id=? AND task_id=? ORDER BY new_version
            """,String.class,t.id(),running.id())).containsExactlyElementsOf(completionFirst?
                java.util.List.of("CREATED","STARTED","COMPLETED"):java.util.List.of("CREATED","STARTED"));
        assertThat(tasks.managerUnavailableAssigneeTasks(t.manager(),t.id(),10,null).items())
            .containsExactlyElementsOf(completionFirst?java.util.List.of():java.util.List.of(running));
        if(!completionFirst)assertThat(tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),
                running.version(),"xd-revoke-race-recover-001").state()).isEqualTo(TaskState.BLOCKED);
    }

    private void xdConcurrentManagersRecovery() throws Exception {
        var t=tenant();
        UUID role=staffExecuteRole(t);
        UUID secondId=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "xd-second-manager-"+UUID.randomUUID(),"Second manager")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),t.orgId(),secondId,
                OrganizationMembershipEntity.Role.MANAGER));
        var secondRole=roles.createRole(t.owner(),t.id(),"XD_SECOND_MANAGER","Second manager");
        roles.grant(t.owner(),t.id(),secondRole.id(),DomainPermission.TASK_MANAGE);
        roles.grant(t.owner(),t.id(),secondRole.id(),DomainPermission.TASK_READ);
        roles.assign(t.owner(),t.id(),secondId,secondRole.id());
        var second=verified(secondId);
        var open=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"xd-manager-race-task-001");
        var running=tasks.start(t.staff(),t.id(),open.id(),open.version());
        roles.revoke(t.owner(),t.id(),role,DomainPermission.TASK_EXECUTE);
        Runnable firstStop=()->tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),running.version(),"xd-manager-race-first-001");
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(second,t.id(),running.id(),running.version(),"xd-manager-race-denied-001"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.stopUnavailableAssigneeWork(t.manager(),t.id(),running.id(),running.version(),"xd-manager-race-denied-002"))
            .isInstanceOf(SecurityException.class);
        // Two independent requests by the sole authorized owner must still serialize.
        Runnable secondStop=()->tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),running.version(),"xd-manager-race-second-001");
        xdOrderedPermissionRace(firstStop,secondStop,"TASK_STALE_VERSION",false);
        var current=tasks.getMine(t.manager(),t.id(),running.id());
        assertThat(current.state()).isEqualTo(TaskState.BLOCKED);
        assertThat(current.version()).isEqualTo(running.version()+1);
        assertThat(jdbc.queryForList("""
            SELECT actor_user_id FROM crm.task_event WHERE tenant_id=? AND task_id=? AND reason_code='ASSIGNEE_UNAVAILABLE'
            """,UUID.class,t.id(),running.id())).containsExactly(t.owner().userId());
    }

    private void xdRecoveryRestoreRace(boolean global,boolean recoveryFirst) throws Exception {
        var t=tenant();
        var open=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"xd-race-task-001");
        var running=tasks.start(t.staff(),t.id(),open.id(),open.version());
        var admin=global?xdPlatformAdmin():null;
        if(global)globalAccountStatus.suspendAccount(admin,t.staff().userId());
        else tenantAccessStatus.suspendMember(t.owner(),t.id(),t.staff().userId());
        Runnable restore=()->{
            if(global)globalAccountStatus.restoreAccount(admin,t.staff().userId());
            else tenantAccessStatus.restoreMember(t.owner(),t.id(),t.staff().userId());
        };
        Runnable stop=()->tasks.stopUnavailableAssigneeWork(t.owner(),t.id(),running.id(),
                running.version(),"xd-race-stop-001");
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        var held=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var holderPid=new java.util.concurrent.CompletableFuture<Integer>();
        var waiterPid=new java.util.concurrent.CompletableFuture<Integer>();
        try(var pool=Executors.newFixedThreadPool(2)) {
            try {
                var first=pool.submit(()->tx.execute(status->{
                    holderPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    (recoveryFirst?stop:restore).run();
                    held.countDown();
                    try {
                        if(!release.await(15,TimeUnit.SECONDS))throw new IllegalStateException("XD_RACE_TIMEOUT");
                    }catch(InterruptedException e){
                        Thread.currentThread().interrupt();throw new IllegalStateException(e);
                    }
                    return true;
                }));
                assertThat(held.await(10,TimeUnit.SECONDS)).isTrue();
                var second=pool.submit(()->tx.execute(status->{
                    waiterPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    (recoveryFirst?restore:stop).run();
                    return true;
                }));
                int holder=holderPid.get(5,TimeUnit.SECONDS),waiter=waiterPid.get(5,TimeUnit.SECONDS);
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
                boolean blocked=false;
                while(System.nanoTime()<deadline) {
                    blocked=Boolean.TRUE.equals(jdbc.queryForObject(
                        "SELECT CAST(? AS INTEGER)=ANY(pg_blocking_pids(?))",Boolean.class,holder,waiter));
                    if(blocked)break;
                    Thread.sleep(20);
                }
                assertThat(blocked).as("actual PostgreSQL lock wait: global=%s recoveryFirst=%s",
                        global,recoveryFirst).isTrue();
                release.countDown();
                assertThat(first.get(15,TimeUnit.SECONDS)).isTrue();
                if(recoveryFirst)assertThat(second.get(15,TimeUnit.SECONDS)).isTrue();
                else assertThatThrownBy(()->second.get(15,TimeUnit.SECONDS))
                        .isInstanceOf(java.util.concurrent.ExecutionException.class)
                        .hasRootCauseMessage("TASK_ASSIGNEE_AVAILABLE");
            } finally {release.countDown();}
        }
        var current=tasks.getMine(t.manager(),t.id(),running.id());
        assertThat(current.state()).isEqualTo(recoveryFirst?TaskState.BLOCKED:TaskState.IN_PROGRESS);
        assertThat(current.version()).isEqualTo(running.version()+(recoveryFirst?1:0));
        assertThat(current.assigneeUserId()).isEqualTo(running.assigneeUserId());
        assertThat(current.dueAt()).isEqualTo(running.dueAt());
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
              AND reason_code='ASSIGNEE_UNAVAILABLE'
            """,Integer.class,t.id(),running.id())).isEqualTo(recoveryFirst?1:0);
        assertThat(tasks.managerUnavailableAssigneeTasks(t.manager(),t.id(),10,null).items()).isEmpty();
    }

    @Test void t41CancelledCrmReconciliationPageAdvancesWithoutRepeatingTasks() {
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        var created=new java.util.ArrayList<UUID>();
        for(int i=0;i<5;i++){
            var task=followups.create(t.manager(),t.id(),source,"Review order",
                t.staff().userId(),DUE,"task-r31-crm-page-"+i+"-001");
            created.add(task.id());
        }
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
            row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var first=reconciliation.pendingPage(t.manager(),t.id(),source,null,2);
        assertThat(first.items()).hasSize(2);
        assertThat(first.nextAfterTaskId()).isNotNull();
        var selected=first.items().getFirst();
        reconciliation.reconcileCancelled(t.manager(),t.id(),source,
            selected.taskId(),selected.version(),"task-r31-page-reconcile-001");
        var all=new java.util.HashSet<UUID>();
        for(var item:first.items())assertThat(all.add(item.taskId())).isTrue();
        UUID cursor=first.nextAfterTaskId();
        while(cursor!=null){
            var page=reconciliation.pendingPage(t.manager(),t.id(),source,cursor,2);
            for(var item:page.items())assertThat(all.add(item.taskId())).isTrue();
            cursor=page.nextAfterTaskId();
        }
        assertThat(all).containsExactlyInAnyOrderElementsOf(created);
        assertThat(reconciliation.pendingPage(t.manager(),t.id(),source,null,100).items())
            .extracting(TaskCrmReconciliationService.Pending::taskId)
            .doesNotContain(selected.taskId());
        assertThatThrownBy(()->reconciliation.pendingPage(t.staff(),t.id(),source,null,2))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->reconciliation.pendingPage(t.manager(),t.id(),source,null,0))
            .hasMessage("TASK_RECONCILE_QUERY_INVALID");
    }

    @Test void t42PostgresqlQueuePageDoesNotResurrectConcurrentlyClaimedTask() throws Exception {
        try(var conn=dataSource.getConnection()){
            Assumptions.assumeTrue(conn.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        UUID replacement=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "task-r31-claim-"+UUID.randomUUID(),"Queue claim")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),t.orgId(),replacement,OrganizationMembershipEntity.Role.MEMBER));
        admitRecipient(t,replacement);
        var task=tasks.create(t.manager(),t.id(),"Review order",
            t.staff().userId(),DUE,"task-r31-claim-create-001");
        tasks.requeue(t.manager(),t.id(),task.id(),0,"task-r31-claim-requeue-001");
        var page=tasks.managerQueue(t.manager(),t.id(),10,null);
        assertThat(page.items()).extracting(TaskService.Task::id).contains(task.id());
        var claim=tasks.assign(t.manager(),t.id(),task.id(),replacement,1,
            "task-r31-claim-assign-001");
        assertThat(claim.state()).isEqualTo(TaskState.OPEN);
        assertThat(tasks.managerQueue(t.manager(),t.id(),10,null).items())
            .extracting(TaskService.Task::id).doesNotContain(task.id());
        assertThatThrownBy(()->tasks.assign(t.manager(),t.id(),task.id(),
            t.staff().userId(),1,"task-r31-stale-claim-001"))
            .hasMessage("TASK_STALE_VERSION");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
            """,Integer.class,t.id(),task.id())).isEqualTo(3);
    }

    @Test void t43FrozenReconciliationTraversalSurvivesConcurrentTaskCancellation() {
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        var created=new java.util.ArrayList<UUID>();
        for(int i=0;i<5;i++) {
            var task=followups.create(t.manager(),t.id(),source,"General operations",
                t.staff().userId(),DUE,"task-r32-snapshot-"+i+"-001");
            created.add(task.id());
        }
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
                row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var snapshot=snapshots.capture(t.manager(),t.id(),source,
            "task-r32-capture-request-001");
        assertThat(snapshot.itemCount()).isEqualTo(5);
        assertThat(snapshots.capture(t.manager(),t.id(),source,
            "task-r32-capture-request-001").id()).isEqualTo(snapshot.id());
        var first=snapshots.page(t.manager(),t.id(),snapshot.id(),null,2);
        assertThat(first.items()).hasSize(2);
        var changed=first.items().getFirst();
        reconciliation.reconcileCancelled(t.manager(),t.id(),source,changed.taskId(),
            changed.capturedVersion(),"task-r32-reconcile-changed-001");
        var collected=new java.util.HashSet<UUID>();
        first.items().forEach(x->assertThat(collected.add(x.taskId())).isTrue());
        UUID cursor=first.nextAfterTaskId();
        while(cursor!=null) {
            var page=snapshots.page(t.manager(),t.id(),snapshot.id(),cursor,2);
            page.items().forEach(x->assertThat(collected.add(x.taskId())).isTrue());
            cursor=page.nextAfterTaskId();
        }
        assertThat(collected).containsExactlyInAnyOrderElementsOf(created);
        assertThat(snapshots.page(t.manager(),t.id(),snapshot.id(),null,100).items())
            .hasSize(5);
        assertThat(reconciliation.pending(t.manager(),t.id(),source,100)).hasSize(4);
        assertThatThrownBy(()->reconciliation.reconcileCancelled(
            t.manager(),t.id(),source,changed.taskId(),changed.capturedVersion(),
            "task-r32-stale-reconcile-001")).hasMessage("TASK_STALE_VERSION");
    }

    @Test void t44SnapshotTenantAndActorPrivacyRequestReplayAndInvalidSource() {
        var a=tenant();var b=tenant();
        UUID source=crmInteraction(a,"OPEN");
        assertThatThrownBy(()->snapshots.capture(a.manager(),a.id(),source,
            "task-r32-not-cancelled-001"))
            .hasMessage("TASK_SNAPSHOT_SOURCE_NOT_CANCELLED");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
                row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,a.id(),source);
        var snap=snapshots.capture(a.manager(),a.id(),source,"task-r32-private-001");
        assertThat(snap.itemCount()).isZero();
        assertThatThrownBy(()->snapshots.page(b.manager(),b.id(),snap.id(),null,10))
            .hasMessage("TASK_SNAPSHOT_NOT_ACCESSIBLE");
        assertThatThrownBy(()->snapshots.page(a.staff(),a.id(),snap.id(),null,10))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->snapshots.page(a.manager(),a.id(),snap.id(),null,101))
            .hasMessage("TASK_SNAPSHOT_PAGE_INVALID");
        UUID unrelated=crmInteraction(a,"OPEN");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
                row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,a.id(),unrelated);
        assertThatThrownBy(()->snapshots.capture(a.manager(),a.id(),unrelated,
            "task-r32-private-001")).hasMessage("TASK_SNAPSHOT_REQUEST_CONFLICT");
    }

    @Test void t45SnapshotRollbackBeforeCommitKeepsNoManifestAndRetryWorks() {
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        followups.create(t.manager(),t.id(),source,"Review order",
            t.staff().userId(),DUE,"task-r32-rollback-source-001");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
                row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        assertThatThrownBy(()->tx.execute(status->{
            snapshots.capture(t.manager(),t.id(),source,"task-r32-snapshot-crash-001");
            throw new IllegalStateException("TASK_SNAPSHOT_SIMULATED_CRASH");
        })).hasMessage("TASK_SNAPSHOT_SIMULATED_CRASH");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_reconciliation_snapshot
            WHERE tenant_id=? AND request_key=?
            """,Integer.class,t.id(),"task-r32-snapshot-crash-001")).isZero();
        var retried=snapshots.capture(t.manager(),t.id(),source,
            "task-r32-snapshot-crash-001");
        assertThat(retried.itemCount()).isEqualTo(1);
        assertThat(snapshots.page(t.manager(),t.id(),retried.id(),null,5).items())
            .hasSize(1);
    }

    @Test void t46PostgresqlSnapshotManifestAndEntriesAreImmutable() throws Exception {
        try(var conn=dataSource.getConnection()) {
            Assumptions.assumeTrue(conn.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        var task=followups.create(t.manager(),t.id(),source,"Review order",
            t.staff().userId(),DUE,"task-r32-immutable-source-001");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
                row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var snap=snapshots.capture(t.manager(),t.id(),source,
            "task-r32-immutable-capture-001");
        assertThatThrownBy(()->jdbc.update("""
            DELETE FROM crm.task_reconciliation_snapshot_item
            WHERE tenant_id=? AND snapshot_id=? AND task_id=?
            """,t.id(),snap.id(),task.id())).isInstanceOf(Exception.class);
        assertThatThrownBy(()->jdbc.update("""
            UPDATE crm.task_reconciliation_snapshot SET item_count=0
            WHERE tenant_id=? AND id=?
            """,t.id(),snap.id())).isInstanceOf(Exception.class);
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO crm.task_reconciliation_snapshot_item
            (tenant_id,snapshot_id,task_id,captured_state,captured_version)
            VALUES (?,?,?,'OPEN',0)
            """,t.id(),snap.id(),UUID.randomUUID())).isInstanceOf(Exception.class);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_reconciliation_snapshot_seal
            WHERE tenant_id=? AND snapshot_id=? AND length(items_sha256)=64
            """,Integer.class,t.id(),snap.id())).isEqualTo(1);
        assertThatThrownBy(()->jdbc.update("""
            DELETE FROM crm.task_reconciliation_snapshot_seal
            WHERE tenant_id=? AND snapshot_id=?
            """,t.id(),snap.id())).isInstanceOf(Exception.class);
        assertThat(snapshots.page(t.manager(),t.id(),snap.id(),null,10).items())
            .hasSize(1);

        // Concurrency regression on an already COMMITTED, unsealed snapshot
        // header. In T1 a new seal is uncommitted; T2 attempts a late item
        // insert. Both paths must serialize on the header row. If T2 proceeds
        // after T1 commits, it must re-read the seal and fail closed.
        var unrelated=tasks.create(t.manager(),t.id(),"Review order",
            t.staff().userId(),DUE,"task-r32-unrelated-late-item-001");
        UUID unsealed=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO crm.task_reconciliation_snapshot
              (tenant_id,id,interaction_id,created_by,request_key,captured_at,item_count)
            VALUES (?,?,?,?,?,CURRENT_TIMESTAMP,0)
            """,t.id(),unsealed,source,t.manager().userId(),
            "task-r32-late-insert-race-001");
        var inserted=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var lateStarted=new CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var publish=pool.submit(()->tx.execute(status->{
                jdbc.update("""
                    INSERT INTO crm.task_reconciliation_snapshot_seal
                      (tenant_id,snapshot_id,sealed_at,items_sha256)
                    VALUES (?,?,CURRENT_TIMESTAMP,?)
                    """,t.id(),unsealed,
                    "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
                inserted.countDown();
                try {
                    if(!release.await(20,TimeUnit.SECONDS))
                        throw new IllegalStateException("TASK_SEAL_RACE_TIMEOUT");
                }catch(InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return true;
            }));
            assertThat(inserted.await(15,TimeUnit.SECONDS)).isTrue();
            var late=pool.submit(()->{
                lateStarted.countDown();
                try {
                    jdbc.update("""
                        INSERT INTO crm.task_reconciliation_snapshot_item
                        (tenant_id,snapshot_id,task_id,captured_state,captured_version)
                        VALUES (?,?,?,'OPEN',0)
                        """,t.id(),unsealed,unrelated.id());
                    return "UNEXPECTED_INSERT";
                }catch(Exception expected) {
                    return "REJECTED";
                }
            });
            assertThat(lateStarted.await(10,TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(()->late.get(300,TimeUnit.MILLISECONDS))
                    .isInstanceOf(java.util.concurrent.TimeoutException.class);
            }finally{release.countDown();}
            assertThat(publish.get(30,TimeUnit.SECONDS)).isTrue();
            assertThat(late.get(30,TimeUnit.SECONDS)).isEqualTo("REJECTED");
            assertThat(snapshots.verifyIntegrity(t.manager(),t.id(),unsealed)).isTrue();
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.task_reconciliation_snapshot_item
                WHERE tenant_id=? AND snapshot_id=?
                """,Integer.class,t.id(),unsealed)).isZero();
        }finally{release.countDown();}

        // Another 0153 invariant: a header cannot be sealed with a count
        // different from the actual immutable item membership.
        var rejectedHeaderTx=
            new org.springframework.transaction.support.TransactionTemplate(transactions);
        rejectedHeaderTx.execute(status->{
            UUID wrongCount=UUID.randomUUID();
            jdbc.update("""
                INSERT INTO crm.task_reconciliation_snapshot
                  (tenant_id,id,interaction_id,created_by,request_key,captured_at,item_count)
                VALUES (?,?,?,?,?,CURRENT_TIMESTAMP,1)
                """,t.id(),wrongCount,source,t.manager().userId(),
                "task-r32-invalid-count-001");
            assertThatThrownBy(()->jdbc.update("""
                INSERT INTO crm.task_reconciliation_snapshot_seal
                  (tenant_id,snapshot_id,sealed_at,items_sha256)
                VALUES (?,?,CURRENT_TIMESTAMP,?)
                """,t.id(),wrongCount,
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"))
                .isInstanceOf(Exception.class);
            // PostgreSQL marks the transaction aborted after the trigger
            // exception; always roll back the intentionally invalid header.
            status.setRollbackOnly();
            return null;
        });
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_reconciliation_snapshot
            WHERE tenant_id=? AND request_key=?
            """,Integer.class,t.id(),"task-r32-invalid-count-001")).isZero();
    }

    @Test void t47PostgresqlConcurrentSnapshotSameRequestCommitsSingleSealedManifest()
            throws Exception {
        try(var conn=dataSource.getConnection()) {
            Assumptions.assumeTrue(conn.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        followups.create(t.manager(),t.id(),source,"Review order",
            t.staff().userId(),DUE,"task-r32-samekey-source-001");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
            row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{
                gate.await(10,TimeUnit.SECONDS);
                return snapshots.capture(t.manager(),t.id(),source,"task-r32-samekey-capture-001");
            });
            var b=pool.submit(()->{
                gate.await(10,TimeUnit.SECONDS);
                return snapshots.capture(t.manager(),t.id(),source,"task-r32-samekey-capture-001");
            });
            gate.countDown();
            var first=a.get(30,TimeUnit.SECONDS);
            var second=b.get(30,TimeUnit.SECONDS);
            assertThat(first.id()).isEqualTo(second.id());
            assertThat(first.itemCount()).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.task_reconciliation_snapshot
                WHERE tenant_id=? AND request_key=?
                """,Integer.class,t.id(),"task-r32-samekey-capture-001")).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.task_reconciliation_snapshot_seal
                WHERE tenant_id=? AND snapshot_id=?
                """,Integer.class,t.id(),first.id())).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.task_reconciliation_snapshot_item
                WHERE tenant_id=? AND snapshot_id=?
                """,Integer.class,t.id(),first.id())).isEqualTo(1);
        }
    }

    @Test void t48PostgresqlSnapshotOverCapacityRejectsWithoutPartialManifest()
            throws Exception {
        try(var conn=dataSource.getConnection()) {
            Assumptions.assumeTrue(conn.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        jdbc.update("""
            INSERT INTO crm.task_item(tenant_id,id,status,created_at,row_version)
            SELECT ?,md5('task-r32-cap-' || generate_series::text)::uuid,
                   'OPEN',CURRENT_TIMESTAMP,0
            FROM generate_series(1,10001)
            """,t.id());
        jdbc.update("""
            INSERT INTO crm.task_crm_followup
              (tenant_id,task_id,interaction_id,created_by,linked_at)
            SELECT tenant_id,id,?,?,CURRENT_TIMESTAMP FROM crm.task_item
            WHERE tenant_id=? AND created_by IS NULL
            """,source,t.manager().userId(),t.id());
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_crm_followup
            WHERE tenant_id=? AND interaction_id=?
            """,Integer.class,t.id(),source)).isEqualTo(10001);
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
            row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        assertThatThrownBy(()->snapshots.capture(t.manager(),t.id(),source,
            "task-r32-cap-overflow-001"))
            .hasMessage("TASK_SNAPSHOT_CAPACITY_EXCEEDED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_reconciliation_snapshot WHERE tenant_id=?
            """,Integer.class,t.id())).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_reconciliation_snapshot_seal WHERE tenant_id=?
            """,Integer.class,t.id())).isZero();
    }

    @Test void t49CommittedSnapshotReplaysAfterStatusChangeAndLostResponse() {
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        followups.create(t.manager(),t.id(),source,"Review order",
            t.staff().userId(),DUE,"task-r32-postcommit-source-001");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
            row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        var original=tx.execute(status->snapshots.capture(t.manager(),t.id(),source,
            "task-r32-postcommit-key-001"));
        // A caller losing the response after commit cannot distinguish success
        // from a failure. The same request must return the committed receipt.
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='OPEN',
            row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var replay=snapshots.capture(t.manager(),t.id(),source,
            "task-r32-postcommit-key-001");
        assertThat(replay.id()).isEqualTo(original.id());
        assertThat(replay.itemCount()).isEqualTo(original.itemCount());
        assertThatThrownBy(()->snapshots.capture(t.manager(),t.id(),source,
            "task-r32-new-after-reopen-001"))
            .hasMessage("TASK_SNAPSHOT_SOURCE_NOT_CANCELLED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_reconciliation_snapshot
            WHERE tenant_id=? AND request_key=?
            """,Integer.class,t.id(),"task-r32-postcommit-key-001")).isEqualTo(1);
        assertThat(snapshots.verifyIntegrity(t.manager(),t.id(),original.id())).isTrue();
    }

    @Test void t50SnapshotIntegrityVerifiesPersistedRowsAndDeniesForeignActor() {
        var t=tenant();
        var other=tenant();
        UUID source=crmInteraction(t,"OPEN");
        followups.create(t.manager(),t.id(),source,"Review order",
            t.staff().userId(),DUE,"task-r32-digest-source-001");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
            row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var snap=snapshots.capture(t.manager(),t.id(),source,
            "task-r32-digest-capture-001");
        assertThat(snapshots.verifyIntegrity(t.manager(),t.id(),snap.id())).isTrue();
        assertThatThrownBy(()->snapshots.verifyIntegrity(t.staff(),t.id(),snap.id()))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->snapshots.verifyIntegrity(other.manager(),other.id(),snap.id()))
            .isInstanceOf(SecurityException.class);
    }

    @Test void t51PostgresqlExactlyTenThousandTasksCaptureAndPageWithoutLoss()
            throws Exception {
        try(var conn=dataSource.getConnection()) {
            Assumptions.assumeTrue(conn.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        jdbc.update("""
            INSERT INTO crm.task_item(tenant_id,id,status,created_at,row_version)
            SELECT ?,md5('task-r32-exact-' || generate_series::text)::uuid,
                   'OPEN',CURRENT_TIMESTAMP,0
            FROM generate_series(1,10000)
            """,t.id());
        jdbc.update("""
            INSERT INTO crm.task_crm_followup
              (tenant_id,task_id,interaction_id,created_by,linked_at)
            SELECT tenant_id,id,?,?,CURRENT_TIMESTAMP FROM crm.task_item
            WHERE tenant_id=? AND created_by IS NULL
            """,source,t.manager().userId(),t.id());
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
            row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var snap=snapshots.capture(t.manager(),t.id(),source,
            "task-r32-exact-boundary-001");
        assertThat(snap.itemCount()).isEqualTo(10000);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_reconciliation_snapshot_item
            WHERE tenant_id=? AND snapshot_id=?
            """,Integer.class,t.id(),snap.id())).isEqualTo(10000);
        assertThat(snapshots.verifyIntegrity(t.manager(),t.id(),snap.id())).isTrue();
        int count=0;UUID cursor=null;
        do {
            var page=snapshots.page(t.manager(),t.id(),snap.id(),cursor,100);
            assertThat(page.items()).isNotEmpty();
            count+=page.items().size();
            cursor=page.nextAfterTaskId();
        }while(cursor!=null);
        assertThat(count).isEqualTo(10000);
    }

    @Test void t52PostgresqlCrmStatusRaceSerializesWithSnapshotCapture()
            throws Exception {
        try(var conn=dataSource.getConnection()) {
            Assumptions.assumeTrue(conn.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        followups.create(t.manager(),t.id(),source,"Review order",
            t.staff().userId(),DUE,"task-r32-source-race-001");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
            row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        var locked=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var captureStarted=new CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var statusChange=pool.submit(()->tx.execute(status->{
                jdbc.queryForObject("""
                    SELECT id FROM crm.customer_interaction
                    WHERE tenant_id=? AND id=? FOR UPDATE
                    """,UUID.class,t.id(),source);
                jdbc.update("""
                    UPDATE crm.customer_interaction SET status='OPEN',
                    row_version=row_version+1 WHERE tenant_id=? AND id=?
                    """,t.id(),source);
                locked.countDown();
                try {
                    if(!release.await(20,TimeUnit.SECONDS))
                        throw new IllegalStateException("TASK_SNAPSHOT_RACE_TIMEOUT");
                }catch(InterruptedException e){
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return true;
            }));
            assertThat(locked.await(20,TimeUnit.SECONDS)).isTrue();
            var capture=pool.submit(()->{
                captureStarted.countDown();
                try {
                    snapshots.capture(t.manager(),t.id(),source,"task-r32-race-denied-001");
                    return "UNEXPECTED_SUCCESS";
                }catch(IllegalStateException e){return e.getMessage();}
            });
            assertThat(captureStarted.await(10,TimeUnit.SECONDS)).isTrue();
            release.countDown();
            assertThat(statusChange.get(30,TimeUnit.SECONDS)).isTrue();
            assertThat(capture.get(30,TimeUnit.SECONDS))
                .isEqualTo("TASK_SNAPSHOT_SOURCE_NOT_CANCELLED");
        } finally {release.countDown();}
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_reconciliation_snapshot
            WHERE tenant_id=?
            """,Integer.class,t.id())).isZero();
    }

    @Test void t53PostgresqlManagerRevocationRacesWithSnapshotCapture()
            throws Exception {
        try(var conn=dataSource.getConnection()) {
            Assumptions.assumeTrue(conn.getMetaData().getDatabaseProductName()
                .toLowerCase().contains("postgresql"));
        }
        var t=tenant();
        UUID source=crmInteraction(t,"OPEN");
        followups.create(t.manager(),t.id(),source,"Review order",
            t.staff().userId(),DUE,"task-r32-revoke-source-001");
        jdbc.update("""
            UPDATE crm.customer_interaction SET status='CANCELLED',
            row_version=row_version+1 WHERE tenant_id=? AND id=?
            """,t.id(),source);
        UUID managerRole=jdbc.queryForObject("""
            SELECT a.role_id FROM public.iam_tenant_user_role a
            JOIN public.iam_tenant_role_permission p
              ON p.tenant_id=a.tenant_id AND p.role_id=a.role_id
            WHERE a.tenant_id=? AND a.user_id=?
              AND p.permission_code='TASK_MANAGE'
            """,UUID.class,t.id(),t.manager().userId());
        var captured=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var revokeStarted=new CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->tx.execute(status->{
                var snap=snapshots.capture(t.manager(),t.id(),source,
                    "task-r32-revoke-capture-001");
                captured.countDown();
                try {
                    if(!release.await(20,TimeUnit.SECONDS))
                        throw new IllegalStateException("TASK_REVOKE_RACE_TIMEOUT");
                }catch(InterruptedException e){
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return snap;
            }));
            assertThat(captured.await(20,TimeUnit.SECONDS)).isTrue();
            var revoke=pool.submit(()->{
                revokeStarted.countDown();
                roles.revoke(t.owner(),t.id(),managerRole,DomainPermission.TASK_MANAGE);
                return true;
            });
            assertThat(revokeStarted.await(10,TimeUnit.SECONDS)).isTrue();
            release.countDown();
            var snap=first.get(30,TimeUnit.SECONDS);
            assertThat(revoke.get(30,TimeUnit.SECONDS)).isTrue();
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.task_reconciliation_snapshot_seal
                WHERE tenant_id=? AND snapshot_id=?
                """,Integer.class,t.id(),snap.id())).isEqualTo(1);
            assertThatThrownBy(()->snapshots.page(t.manager(),t.id(),snap.id(),null,10))
                .isInstanceOf(SecurityException.class);
            assertThatThrownBy(()->snapshots.capture(t.manager(),t.id(),source,
                "task-r32-revoke-deny-001")).isInstanceOf(SecurityException.class);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.task_reconciliation_snapshot WHERE tenant_id=?
                """,Integer.class,t.id())).isEqualTo(1);
        } finally {release.countDown();}
    }


    @Test void oidcReconciliationAndQueueDoNotExposeOtherManagersTasks(){
        var t=tenant();
        UUID other=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "scope-manager-"+UUID.randomUUID(),"Other manager")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),
            t.orgId(),other,OrganizationMembershipEntity.Role.MANAGER));
        var role=roles.createRole(t.owner(),t.id(),"SCOPE_"+UUID.randomUUID().toString()
            .replace("-","").toUpperCase(java.util.Locale.ROOT),"Scope manager");
        for(var permission:java.util.List.of(DomainPermission.TASK_MANAGE,DomainPermission.TASK_READ,DomainPermission.CRM_READ))
            roles.grant(t.owner(),t.id(),role.id(),permission);
        roles.assign(t.owner(),t.id(),other,role.id());
        var outsider=verified(other);
        UUID source=crmInteraction(t,"OPEN");
        assertThatThrownBy(()->tasks.create(outsider,t.id(),"Review order",t.staff().userId(),DUE,"scope-create-denied-001"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->followups.create(outsider,t.id(),source,"Review order",t.staff().userId(),DUE,"scope-followup-denied-001"))
            .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_item WHERE tenant_id=?",Integer.class,t.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_crm_followup WHERE tenant_id=?",Integer.class,t.id())).isZero();
        var task=followups.create(t.manager(),t.id(),source,"Review order",
            t.staff().userId(),DUE,"scope-crm-hidden-001");
        hierarchy.setManager(t.owner(),t.id(),t.staff().userId(),null,1);
        assertThatThrownBy(()->followups.create(t.manager(),t.id(),source,"Review order",t.staff().userId(),DUE,"scope-crm-hidden-001"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"scope-create-revoked-001"))
            .isInstanceOf(SecurityException.class);
        hierarchy.setManager(t.owner(),t.id(),t.staff().userId(),t.manager().userId(),2);
        assertThat(followups.create(t.manager(),t.id(),source,"Review order",t.staff().userId(),DUE,"scope-crm-hidden-001"))
            .isEqualTo(task);
        jdbc.update("UPDATE crm.customer_interaction SET status='CANCELLED',row_version=row_version+1 WHERE tenant_id=? AND id=?",
            t.id(),source);
        assertThat(reconciliation.pending(outsider,t.id(),source,10)).isEmpty();
        assertThat(reconciliation.pendingPage(outsider,t.id(),source,null,10).items()).isEmpty();
        assertThatThrownBy(()->reconciliation.reconcileCancelled(outsider,t.id(),source,task.id(),task.version(),"scope-crm-denied-001"))
            .isInstanceOf(SecurityException.class);
        assertThat(reconciliation.pending(t.manager(),t.id(),source,10)).extracting(TaskCrmReconciliationService.Pending::taskId)
            .containsExactly(task.id());
        assertThatThrownBy(()->tasks.reschedule(outsider,t.id(),task.id(),DUE.plusSeconds(60),task.version(),"scope-due-denied-001"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.cancel(outsider,t.id(),task.id(),task.version(),"scope-cancel-denied-001"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.archive(outsider,t.id(),task.id(),999,"scope-archive-denied-001"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.assign(outsider,t.id(),task.id(),t.staff().userId(),task.version()))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.assign(outsider,t.id(),task.id(),t.staff().userId(),999,"scope-assign-denied-001"))
            .isInstanceOf(SecurityException.class);
        assertThat(tasks.getMine(t.manager(),t.id(),task.id())).isEqualTo(task);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",
            Integer.class,t.id(),task.id())).isEqualTo(1);
        UUID executionRole=staffExecuteRole(t);
        roles.revoke(t.owner(),t.id(),executionRole,DomainPermission.TASK_EXECUTE);
        assertThat(tasks.managerUnavailableAssigneeTasks(outsider,t.id(),1,null).items()).isEmpty();
        assertThat(tasks.managerUnavailableAssigneeTasks(t.manager(),t.id(),1,null).items()).containsExactly(task);
        assertThatThrownBy(()->tasks.ownerUnavailableAssigneeTasks(outsider,t.id(),t.staff().userId(),1,null))
            .isInstanceOf(SecurityException.class);
        var ownerRecovery=roles.createRole(t.owner(),t.id(),"SCOPE_OWNER_RECOVERY","Explicit owner recovery");
        roles.grant(t.owner(),t.id(),ownerRecovery.id(),DomainPermission.TASK_MANAGE);
        roles.grant(t.owner(),t.id(),ownerRecovery.id(),DomainPermission.TASK_READ);
        roles.assignOwnWorkingRole(t.owner(),t.id(),ownerRecovery.id());
        assertThat(tasks.managerUnavailableAssigneeTasks(t.owner(),t.id(),1,null).items()).isEmpty();
        assertThat(tasks.ownerUnavailableAssigneeTasks(t.owner(),t.id(),t.staff().userId(),1,null).items()).containsExactly(task);
        assertThatThrownBy(()->tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"scope-execute-denied-001"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->followups.create(t.manager(),t.id(),source,"Review order",t.staff().userId(),DUE,"scope-crm-hidden-001"))
            .isInstanceOf(SecurityException.class);
        roles.grant(t.owner(),t.id(),executionRole,DomainPermission.TASK_EXECUTE);
        var queued=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"scope-queue-create-001");
        assertThatThrownBy(()->tasks.requeue(outsider,t.id(),queued.id(),queued.version(),"scope-requeue-denied-001"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.ownerRequeueForRecovery(t.manager(),t.id(),queued.id(),queued.version(),"scope-requeue-denied-002"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.requeue(t.owner(),t.id(),queued.id(),queued.version(),"scope-requeue-denied-003"))
            .isInstanceOf(SecurityException.class);
        tasks.requeue(t.manager(),t.id(),queued.id(),queued.version(),"scope-queue-requeue-001");
        assertThat(tasks.managerQueue(outsider,t.id(),10,null).items()).isEmpty();
        assertThat(tasks.managerQueue(t.manager(),t.id(),10,null).items()).extracting(TaskService.Task::id)
            .containsExactly(queued.id());
    }

    // BSR-FINAL R1C: use real CRM commands and validated signed actors.
    // Retain the older SQL-fixture tests as independent service/lock regression.
    private record BsrCrmSource(Tenant tenant,VerifiedActor writer,VerifiedActor manager,
                                VerifiedActor staff,UUID interaction) {}

    private BsrCrmSource bsrRealCrmSource(JourneySignedActorFixture issuer) {
        var t=tenant();
        var writer=issuer.resolve(jdbc,users,t.owner().userId());
        var manager=issuer.resolve(jdbc,users,t.manager().userId());
        var staff=issuer.resolve(jdbc,users,t.staff().userId());
        var role=roles.createRole(writer,t.id(),"BSR_CRM_WRITER","Explicit CRM writer");
        roles.grant(writer,t.id(),role.id(),DomainPermission.CRM_WRITE);
        roles.grant(writer,t.id(),role.id(),DomainPermission.CRM_READ);
        roles.assignOwnWorkingRole(writer,t.id(),role.id());
        var customer=bsrCustomers.createCompany(writer,t.id(),"BSR CRM customer",null);
        var interaction=bsrInteractions.record(writer,t.id(),customer.id(),null,
            kz.rm.crm.CrmInteractionService.Kind.CALL,writer.userId(),
            Instant.parse("2026-11-28T10:00:00Z"),DUE,"bsr-real-source-001");
        return new BsrCrmSource(t,writer,manager,staff,interaction.id());
    }

    private void bsrAssertCancellation(BsrCrmSource s) {
        assertThat(jdbc.queryForObject("""
            SELECT status FROM crm.customer_interaction WHERE tenant_id=? AND id=? AND row_version=1
            """,String.class,s.tenant().id(),s.interaction())).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForList("""
            SELECT action_code FROM crm.customer_interaction_event
            WHERE tenant_id=? AND interaction_id=? ORDER BY new_version
            """,String.class,s.tenant().id(),s.interaction())).containsExactly("CREATED","CANCELLED");
        assertThat(jdbc.queryForObject("""
            SELECT actor_id FROM crm.customer_interaction_event
            WHERE tenant_id=? AND interaction_id=? AND action_code='CANCELLED' AND new_version=1
            """,UUID.class,s.tenant().id(),s.interaction())).isEqualTo(s.writer().userId());
    }

    @Test void bsrTask01SignedRealCrmFollowupLifecycleAndDeniedSources() throws Exception {
        try(var issuer=new JourneySignedActorFixture()) {
            var s=bsrRealCrmSource(issuer);
            UUID tenant=s.tenant().id();
            var task=followups.create(s.manager(),tenant,s.interaction(),"Review order",
                s.staff().userId(),DUE,"bsr-real-followup-001");
            assertThat(followups.create(s.manager(),tenant,s.interaction(),"Review order",
                s.staff().userId(),DUE,"bsr-real-followup-001")).isEqualTo(task);
            var started=tasks.start(s.staff(),tenant,task.id(),0,"bsr-real-start-001");
            var due=tasks.reschedule(s.manager(),tenant,task.id(),DUE.plusSeconds(3600),
                started.version(),"bsr-real-reschedule-001");
            var completed=tasks.complete(s.staff(),tenant,task.id(),due.version(),"bsr-real-complete-001");
            assertThat(completed.state()).isEqualTo(TaskState.COMPLETED);
            assertThat(completed.version()).isEqualTo(3);
            assertThat(followups.getMine(s.manager(),tenant,task.id()).interactionId()).isEqualTo(s.interaction());
            assertThat(jdbc.queryForList("""
                SELECT action_code FROM crm.task_event WHERE tenant_id=? AND task_id=? ORDER BY new_version
                """,String.class,tenant,task.id())).containsExactly("CREATED","STARTED","DUE_DATE_CHANGED","COMPLETED");
            assertThat(jdbc.queryForList("""
                SELECT actor_user_id FROM crm.task_event WHERE tenant_id=? AND task_id=? ORDER BY new_version
                """,UUID.class,tenant,task.id())).containsExactly(s.manager().userId(),s.staff().userId(),
                    s.manager().userId(),s.staff().userId());
            var other=bsrRealCrmSource(issuer);
            assertThatThrownBy(()->followups.create(s.manager(),tenant,other.interaction(),"Review order",
                s.staff().userId(),DUE,"bsr-foreign-followup-001")).hasMessage("TASK_CRM_INTERACTION_NOT_ACTIVE");
            bsrInteractions.cancel(s.writer(),tenant,s.interaction(),0);
            bsrAssertCancellation(s);
            assertThatThrownBy(()->followups.create(s.manager(),tenant,s.interaction(),"Review order",
                s.staff().userId(),DUE,"bsr-closed-followup-001")).hasMessage("TASK_CRM_INTERACTION_NOT_ACTIVE");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_item WHERE tenant_id=?",
                Integer.class,tenant)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_crm_followup WHERE tenant_id=?",
                Integer.class,tenant)).isEqualTo(1);
            assertThat(tasks.getMine(s.manager(),tenant,task.id())).isEqualTo(completed);
        }
    }

    @Test void bsrTask02RealCancellationAndFollowupBothCommitOrdersPg() throws Exception {
        try(var conn=dataSource.getConnection()) {
            Assumptions.assumeTrue(conn.getMetaData().getDatabaseProductName().toLowerCase().contains("postgresql"));
        }
        try(var issuer=new JourneySignedActorFixture()) {
            for(boolean cancelFirst:new boolean[]{false,true}) {
                var s=bsrRealCrmSource(issuer);
                UUID tenant=s.tenant().id();
                var created=new java.util.concurrent.atomic.AtomicReference<TaskService.Task>();
                Runnable create=()->created.set(followups.create(s.manager(),tenant,s.interaction(),
                    "Review order",s.staff().userId(),DUE,"bsr-race-followup-001"));
                Runnable cancel=()->bsrInteractions.cancel(s.writer(),tenant,s.interaction(),0);
                // Requires the real PostgreSQL blocker relationship, not just scheduling delay.
                xdOrderedPermissionRace(cancelFirst?cancel:create,cancelFirst?create:cancel,
                    cancelFirst?"TASK_CRM_INTERACTION_NOT_ACTIVE":null,false);
                bsrAssertCancellation(s);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_item WHERE tenant_id=?",
                    Integer.class,tenant)).isEqualTo(cancelFirst?0:1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_crm_followup WHERE tenant_id=?",
                    Integer.class,tenant)).isEqualTo(cancelFirst?0:1);
                var snapshot=snapshots.capture(s.manager(),tenant,s.interaction(),"bsr-race-snapshot-001");
                assertThat(snapshot.itemCount()).isEqualTo(cancelFirst?0:1);
                // First response must equal the independent persisted timestamp,
                // not merely match the replay after a lossy time conversion.
                Instant persistedCapturedAt=jdbc.queryForObject("""
                    SELECT captured_at FROM crm.task_reconciliation_snapshot
                    WHERE tenant_id=? AND id=?
                    """,(rs,n)->rs.getTimestamp(1).toInstant(),tenant,snapshot.id());
                assertThat(persistedCapturedAt).isNotNull();
                assertThat(snapshot.capturedAt()).isEqualTo(persistedCapturedAt);
                assertThat(snapshots.verifyIntegrity(s.manager(),tenant,snapshot.id())).isTrue();
                assertThat(snapshots.capture(s.manager(),tenant,s.interaction(),"bsr-race-snapshot-001"))
                    .isEqualTo(snapshot);
                if(cancelFirst) {
                    assertThat(created.get()).isNull();
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=?",
                        Integer.class,tenant)).isZero();
                } else {
                    var task=created.get();
                    assertThat(task).isNotNull();
                    assertThat(followups.create(s.manager(),tenant,s.interaction(),"Review order",
                        s.staff().userId(),DUE,"bsr-race-followup-001")).isEqualTo(task);
                    var cancelled=reconciliation.reconcileCancelled(s.manager(),tenant,s.interaction(),
                        task.id(),task.version(),"bsr-race-reconcile-001");
                    assertThat(cancelled.state()).isEqualTo(TaskState.CANCELLED);
                    assertThat(reconciliation.reconcileCancelled(s.manager(),tenant,s.interaction(),
                        task.id(),task.version(),"bsr-race-reconcile-001")).isEqualTo(cancelled);
                    assertThat(jdbc.queryForList("""
                        SELECT action_code FROM crm.task_event WHERE tenant_id=? AND task_id=? ORDER BY new_version
                        """,String.class,tenant,task.id())).containsExactly("CREATED","CANCELLED");
                    assertThat(jdbc.queryForObject("""
                        SELECT reason_code FROM crm.task_event WHERE tenant_id=? AND task_id=? AND action_code='CANCELLED'
                        """,String.class,tenant,task.id())).isEqualTo("SOURCE_CANCELLED");
                    assertThat(snapshots.page(s.manager(),tenant,snapshot.id(),null,10).items())
                        .containsExactly(new TaskReconciliationSnapshotService.Item(task.id(),TaskState.OPEN,0));
                    assertThat(snapshots.verifyIntegrity(s.manager(),tenant,snapshot.id())).isTrue();
                }
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_reconciliation_snapshot WHERE tenant_id=?",
                    Integer.class,tenant)).isEqualTo(1);
            }
        }
    }
}
