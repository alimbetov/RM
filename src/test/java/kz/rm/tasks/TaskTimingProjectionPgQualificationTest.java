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

@SpringBootTest(properties={"rm.tasks.timing-projection.writer-enabled=true",
    "rm.tasks.timing-projection.incremental-enabled=true"})
class TaskTimingProjectionPgQualificationTest {
    @Autowired TaskService tasks;
    @Autowired ReportingHierarchyService hierarchy;
    @Autowired TaskCalendarQueryService calendar;
    @Autowired UserAccountRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired VerifiedTenantRoleCommands roles;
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

    @Autowired TaskTimingProjectionWriter writer;
    @Autowired TaskTimingQueryService timing;
    @Autowired TaskTimingProjectionBackfill backfill;
    @Autowired TaskTimingProjectionReconciliation reconciliation;
    @Autowired TenantEmployeeSeparationService separation;
    @Autowired TenantMemberEnrollmentService enrollment;
    @Autowired EmployeeResponsibilityRecoveryService responsibility;
    @Autowired kz.rm.crm.AuthenticatedCrmCommands customers;
    @Autowired kz.rm.crm.CrmInteractionService interactions;
    @Autowired kz.rm.security.kms.TenantKeyService keys;
    @Autowired TaskCrmFollowupService followups;
    @Autowired TaskCrmReconciliationService crmReconciliation;
    @Test void qualificationLifecycleAndRecovery() throws Exception {
        var t=tenant();
        var x=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"projection-fence-001");
        assertThatThrownBy(()->reconciliation.qualify(t.id(),1)).hasMessage("TASK_PROJECTION_QUALIFICATION_FENCE");
        var progress=reconciliation.advance(t.id(),10);
        assertThat(progress.scanComplete()).isTrue();
        var proof=reconciliation.qualify(t.id(),progress.epoch());
        assertThat(proof.completeAtObservation()).isTrue();
        assertThat(reconciliation.currentCoverage(t.id(),progress.epoch())).isTrue();
        assertThat(reconciliation.currentCoverage(t.id(),progress.epoch()+1)).isFalse();
        assertThat(reconciliation.currentCoverage(tenant().id(),progress.epoch())).isFalse();
        assertThat(jdbc.queryForObject("SELECT lifecycle FROM crm.task_timing_generation WHERE tenant_id=? AND generation=1",String.class,t.id())).isEqualTo("QUALIFIED");
        assertThatThrownBy(()->jdbc.update("DELETE FROM crm.task_timing_reconciliation WHERE tenant_id=? AND observation_id=?",t.id(),proof.observationId())).isInstanceOf(org.springframework.dao.DataAccessException.class);
        tasks.start(t.staff(),t.id(),x.id(),0);
        tasks.complete(t.staff(),t.id(),x.id(),1);
        assertThat(reconciliation.currentCoverage(t.id(),progress.epoch())).isTrue();
        var page=calendar.listMine(t.manager(),t.id(),earlyFilter(TaskCalendarQueryService.Perspective.ALL_VISIBLE,
            java.util.Set.of(TaskState.COMPLETED,TaskState.ARCHIVED)),10,null);
        assertThat(page.items()).hasSize(1);
        var fenced=TaskCalendarQueryService.prepareFencedShadow(page.appliedFilter(),page.evaluatedAt(),
            t.id(),t.manager().userId(),10,null,false,progress.epoch());
        assertThat(jdbc.query(fenced.sql(),fenced.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(true);
        // A different connection observes the committed projection, not the
        // uncommitted stale row. The same transaction must fail its own fence.
        try(var pool=Executors.newSingleThreadExecutor()){
            var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
            tx.executeWithoutResult(status->{
                jdbc.update("UPDATE crm.task_timing_projection SET source_version=1 WHERE tenant_id=? AND task_id=?",t.id(),x.id());
                assertThat(reconciliation.currentCoverage(t.id(),progress.epoch())).isFalse();
                try{
                    assertThat(pool.submit(()->reconciliation.currentCoverage(t.id(),progress.epoch())).get(10,TimeUnit.SECONDS)).isTrue();
                }catch(Exception failure){throw new AssertionError("R4 concurrent snapshot failed",failure);}
                status.setRollbackOnly();
            });
            assertThat(reconciliation.currentCoverage(t.id(),progress.epoch())).isTrue();
        }
        jdbc.update("DELETE FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=?",t.id(),x.id());
        assertThat(reconciliation.currentCoverage(t.id(),progress.epoch())).isFalse();
        assertThat(jdbc.query(fenced.sql(),fenced.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(false);
        assertThat(backfill.batch(t.id(),null,10).processed()).isEqualTo(1);
        assertThat(reconciliation.currentCoverage(t.id(),progress.epoch())).isTrue();
        jdbc.update("UPDATE crm.task_timing_projection SET deadline_changed=TRUE WHERE tenant_id=? AND task_id=?",t.id(),x.id());
        assertThat(reconciliation.currentCoverage(t.id(),progress.epoch())).isFalse();
        assertThat(jdbc.query(fenced.sql(),fenced.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(false);
        jdbc.update("UPDATE crm.task_timing_projection SET deadline_changed=FALSE WHERE tenant_id=? AND task_id=?",t.id(),x.id());
        assertThat(reconciliation.currentCoverage(t.id(),progress.epoch())).isTrue();
        reconciliation.revokeQualification(t.id(),progress.epoch());
        assertThat(reconciliation.currentCoverage(t.id(),progress.epoch())).isFalse();
        assertThat(jdbc.queryForObject("SELECT lifecycle FROM crm.task_timing_generation WHERE tenant_id=? AND generation=1",String.class,t.id())).isEqualTo("RECONCILING");
        jdbc.update("UPDATE crm.task_timing_projection SET deadline_changed=TRUE WHERE tenant_id=? AND task_id=?",t.id(),x.id());
        assertThat(reconciliation.qualify(t.id(),progress.epoch()).drift()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT lifecycle FROM crm.task_timing_generation WHERE tenant_id=? AND generation=1",String.class,t.id())).isEqualTo("RECONCILING");
        var next=reconciliation.restart(t.id());
        assertThat(next.epoch()).isEqualTo(progress.epoch()+1);
        assertThat(reconciliation.currentCoverage(t.id(),progress.epoch())).isFalse();
        assertThat(reconciliation.currentCoverage(t.id(),next.epoch())).isFalse();
        assertThatThrownBy(()->reconciliation.qualify(t.id(),progress.epoch())).hasMessage("TASK_PROJECTION_QUALIFICATION_FENCE");
    }

    @Test void generationCheckpointAndSemanticDrift(){
        var t=tenant();var other=tenant();
        var x=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"projection-gen-001");
        tasks.create(other.manager(),other.id(),"Review order",other.staff().userId(),DUE,"projection-gen-002");
        jdbc.update("DELETE FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=?",t.id(),x.id());
        var missing=reconciliation.observe(t.id());
        assertThat(missing.total()).isEqualTo(1);
        assertThat(missing.missing()).isEqualTo(1);
        assertThat(missing.completeAtObservation()).isFalse();
        var first=reconciliation.advance(t.id(),1);
        assertThat(first.processed()).isEqualTo(1);
        assertThat(first.checkpoint()).isEqualTo(x.id());
        assertThat(reconciliation.advance(t.id(),1).scanComplete()).isTrue();
        assertThat(reconciliation.observe(t.id()).completeAtObservation()).isTrue();
        jdbc.update("UPDATE crm.task_timing_projection SET deadline_changed=TRUE WHERE tenant_id=? AND task_id=?",t.id(),x.id());
        var drift=reconciliation.observe(t.id());
        assertThat(drift.drift()).isEqualTo(1);
        assertThat(drift.completeAtObservation()).isFalse();
        assertThat(reconciliation.observe(other.id()).completeAtObservation()).isTrue();
        assertThat(reconciliation.restart(t.id()).epoch()).isEqualTo(2);
        // Same-version drift must not be silently overwritten by backfill.
        assertThatThrownBy(()->reconciliation.advance(t.id(),1)).hasMessage("TASK_PROJECTION_CONFLICT");
        var restarted=reconciliation.restart(t.id());
        assertThat(restarted.processed()).isZero();
        assertThat(restarted.checkpoint()).isNull();
    }
    private void parity(Tenant t,UUID task){
        var reference=timing.getMine(t.manager(),t.id(),task);
        var p=jdbc.queryForObject("SELECT * FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=? AND generation=1",
            (rs,n)->new TaskTimingProjection(t.id(),task,1,rs.getLong("source_version"),rs.getString("policy_version"),
                TaskTimingProjection.StructuralCompletion.valueOf(rs.getString("completion_structural_code")),
                TaskTimingQueryService.instant(rs,"completion_candidate_at"),
                TaskTimingSnapshot.OriginalEvidence.valueOf(rs.getString("original_evidence")),
                TaskTimingQueryService.instant(rs,"original_due_at"),rs.getObject("deadline_changed",Boolean.class)),t.id(),task);
        assertThat(p.sourceVersion()).isEqualTo(reference.timing().sourceVersion());
        assertThat(p.completionAt(reference.evaluatedAt())).isEqualTo(reference.timing().completionEvidenceCode());
        assertThat(p.originalEvidence()).isEqualTo(reference.timing().originalEvidenceCode());
        assertThat(p.originalDueAt()).isEqualTo(reference.timing().originalDueAt());
        assertThat(p.deadlineChanged()).isEqualTo(reference.timing().deadlineChanged());
        if(reference.timing().completionEvidenceCode()==TaskTimingSnapshot.CompletionEvidence.VALID)
            assertThat(p.completionCandidateAt()).isEqualTo(reference.timing().completedAt());
    }
    @Test void backfillAndShadowParity(){
        var t=tenant();
        var x=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"projection-shadow-001");
        parity(t,x.id());
        tasks.start(t.staff(),t.id(),x.id(),0);parity(t,x.id());
        tasks.block(t.staff(),t.id(),x.id(),1);parity(t,x.id());
        tasks.resume(t.staff(),t.id(),x.id(),2);parity(t,x.id());
        tasks.complete(t.staff(),t.id(),x.id(),3);parity(t,x.id());
        tasks.archive(t.manager(),t.id(),x.id(),4);parity(t,x.id());
        jdbc.update("DELETE FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=?",t.id(),x.id());
        assertThat(backfill.batch(t.id(),null,10).processed()).isEqualTo(1);
        parity(t,x.id());
        assertThat(backfill.batch(t.id(),x.id(),10).processed()).isZero();
        var cutoff=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var f=new TaskCalendarQueryService.AppliedFilter(TaskCalendarQueryService.Perspective.ALL_VISIBLE,
            java.util.Set.of(TaskState.ARCHIVED),null,TaskCalendarQueryService.DateBasis.COMPLETED,
            cutoff.atZone(java.time.ZoneOffset.UTC).toLocalDate().minusDays(1),
            cutoff.atZone(java.time.ZoneOffset.UTC).toLocalDate().plusDays(1),"UTC",false,
            cutoff.minusSeconds(86400),cutoff.plusSeconds(86400));
        var q=TaskCalendarQueryService.prepareShadow(f,cutoff,t.id(),t.manager().userId(),10,null);
        assertThat(jdbc.query(q.sql(),q.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(true);
        jdbc.update("DELETE FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=?",t.id(),x.id());
        assertThat(jdbc.query(q.sql(),q.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(false);
        indexedPersonalPages();
    }

    private TaskCalendarQueryService.Filter earlyFilter(TaskCalendarQueryService.Perspective perspective,
            java.util.Set<TaskState> states){
        var today=Instant.now().atZone(java.time.ZoneOffset.UTC).toLocalDate();
        return new TaskCalendarQueryService.Filter(perspective,states,
            java.util.Set.of(TaskTimingSnapshot.Timeliness.EARLY_50),TaskCalendarQueryService.DateBasis.COMPLETED,
            today.minusDays(1),today.plusDays(2),"UTC",false);
    }
    private void indexedShadow(TaskCalendarQueryService.Page page,UUID tenant,UUID user,
                               int limit,TaskCalendarQueryService.Cursor after,boolean managed,boolean expected){
        assertThat(TaskCalendarQueryService.indexedProjectionEligible(page.appliedFilter())).isTrue();
        var q=TaskCalendarQueryService.prepareShadow(page.appliedFilter(),page.evaluatedAt(),tenant,user,limit,after,managed);
        assertThat(q.sql()).contains("p.completion_candidate_at","page_keys AS MATERIALIZED","p.source_version");
        assertThat(jdbc.query(q.sql(),q.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(expected);
    }
    private UUID completeEarly(Tenant t,String key,boolean archive){
        var x=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),
            Instant.now().plusSeconds(7*86400),key);
        tasks.start(t.staff(),t.id(),x.id(),0);
        tasks.complete(t.staff(),t.id(),x.id(),1);
        if(archive)tasks.archive(t.manager(),t.id(),x.id(),2);
        return x.id();
    }
    private void indexedPersonalPages(){
        var t=tenant();
        UUID first=completeEarly(t,"indexed-first",false),second=completeEarly(t,"indexed-second",true);
        var other=tenant();
        completeEarly(other,"indexed-first",false);
        var states=java.util.Set.of(TaskState.COMPLETED,TaskState.ARCHIVED);
        var filter=earlyFilter(TaskCalendarQueryService.Perspective.MINE_ASSIGNED,states);
        var p=calendar.listMine(t.staff(),t.id(),filter,1,null);
        assertThat(p.items()).hasSize(1);
        assertThat(p.hasMore()).isTrue();
        indexedShadow(p,t.id(),t.staff().userId(),1,null,false,true);
        var next=calendar.listMine(t.staff(),t.id(),filter,1,p.nextCursor());
        assertThat(next.items()).hasSize(1);
        assertThat(next.hasMore()).isFalse();
        indexedShadow(next,t.id(),t.staff().userId(),1,p.nextCursor(),false,true);
        assertThat(java.util.List.of(p.items().getFirst().timing().taskId(),next.items().getFirst().timing().taskId()))
            .containsExactlyInAnyOrder(first,second);
        var archived=earlyFilter(TaskCalendarQueryService.Perspective.ALL_VISIBLE,java.util.Set.of(TaskState.ARCHIVED));
        var only=calendar.listMine(t.staff(),t.id(),archived,10,null);
        assertThat(only.items()).extracting(i->i.timing().taskId()).containsExactly(second);
        indexedShadow(only,t.id(),t.staff().userId(),10,null,false,true);
        var created=earlyFilter(TaskCalendarQueryService.Perspective.MINE_CREATED,states);
        var manager=calendar.listMine(t.manager(),t.id(),created,10,null);
        assertThat(manager.items()).hasSize(2);
        indexedShadow(manager,t.id(),t.manager().userId(),10,null,false,true);
        // Existing event version is valid as a FK but stale for this source.
        jdbc.update("UPDATE crm.task_timing_projection SET source_version=1 WHERE tenant_id=? AND task_id=?",t.id(),first);
        indexedShadow(p,t.id(),t.staff().userId(),1,null,false,false);
        assertThat(calendar.listMine(t.staff(),t.id(),filter,10,null).items()).hasSize(2);
        // Reference remains available; the shadow comparison is not activation.
        jdbc.update("DELETE FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=?",t.id(),first);
        indexedShadow(p,t.id(),t.staff().userId(),1,null,false,false);
        assertThat(backfill.batch(t.id(),null,10).processed()).isEqualTo(2);
        indexedShadow(p,t.id(),t.staff().userId(),1,null,false,true);
    }

    private static final Instant DUE=Instant.parse("2027-02-01T08:00:00Z");
    @org.junit.jupiter.api.BeforeEach void pgOnly() throws Exception {
        try(var c=dataSource.getConnection()){
            Assumptions.assumeTrue("PostgreSQL".equals(c.getMetaData().getDatabaseProductName()));
        }
    }
    private long projected(Tenant t,UUID task){
        return jdbc.queryForObject("SELECT source_version FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=? AND generation=1",
            Long.class,t.id(),task);
    }
    @Test void threeOwnerInsertFamiliesAndRollback() throws Exception {
        var t=tenant();
        var x=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"projection-create-001");
        assertThat(projected(t,x.id())).isZero();
        tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"projection-create-001");
        assertThat(projected(t,x.id())).isZero();
        tasks.reschedule(t.manager(),t.id(),x.id(),DUE.plusSeconds(60),0,"projection-due-001");
        assertThat(projected(t,x.id())).isEqualTo(1);
        tasks.reschedule(t.manager(),t.id(),x.id(),DUE.plusSeconds(60),0,"projection-due-001");
        assertThat(projected(t,x.id())).isEqualTo(1);
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(status->{
            tasks.start(t.staff(),t.id(),x.id(),1);
            assertThat(projected(t,x.id())).isEqualTo(2);
            status.setRollbackOnly();
        });
        assertThat(projected(t,x.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",Long.class,t.id(),x.id())).isEqualTo(2);
        tasks.start(t.staff(),t.id(),x.id(),1);
        tasks.complete(t.staff(),t.id(),x.id(),2);
        assertThat(projected(t,x.id())).isEqualTo(3);
        var reference=timing.getMine(t.staff(),t.id(),x.id()).timing();
        assertThat(jdbc.queryForObject("SELECT completion_structural_code FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=?",
            String.class,t.id(),x.id())).isEqualTo("VALID");
        assertThat(jdbc.queryForObject("SELECT original_due_at FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=?",
            java.sql.Timestamp.class,t.id(),x.id()).toInstant()).isEqualTo(reference.originalDueAt());
        var y=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"projection-create-002");
        tasks.requeue(t.manager(),t.id(),y.id(),0,"projection-requeue-001");
        assertThat(projected(t,y.id())).isEqualTo(1);
        assertThatThrownBy(()->writer.refresh(t.id(),x.id(),3)).isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(status->{
            assertThatThrownBy(()->writer.refresh(t.id(),x.id(),2)).hasMessage("TASK_PROJECTION_SOURCE_VERSION");
            status.setRollbackOnly();
        });
        incrementalSelectionAndFallback();
        concurrentOwnerCommands();
        additionalOwnerParity();
        securityLifecycleProjectionIntegrity();
        independentJvmDeadlineRecovery();
        if(Boolean.getBoolean("rm.radar.r3.benchmark")){
            independentJvmCrmCancellationRecovery();
            longHistoryWriterBenchmark();
        }
    }

    private void incrementalSelectionAndFallback(){
        var t=tenant();
        var x=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"projection-delta-001");
        tasks.start(t.staff(),t.id(),x.id(),0);
        parity(t,x.id());
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(status->{
            // Fixture restores the exact prior structural payload (STARTED
            // changes only source version). Prove the actual delta branch.
            jdbc.update("UPDATE crm.task_timing_projection SET source_version=0 WHERE tenant_id=? AND task_id=?",t.id(),x.id());
            assertThat(writer.refreshOwner(t.id(),x.id(),1)).isTrue();
            parity(t,x.id());
            var same=crashLedger(t,x.id());
            assertThat(writer.refreshOwner(t.id(),x.id(),1)).isFalse();
            assertThat(crashLedger(t,x.id())).isEqualTo(same);
        });
        // A delta with a nonexistent future source version must fail closed;
        // neither an absent locked source nor fallback can mutate the ledger.
        var beforeRejectedVersion=crashLedger(t,x.id());
        assertThatThrownBy(()->new org.springframework.transaction.support.TransactionTemplate(transactions)
            .executeWithoutResult(status->writer.refreshOwner(t.id(),x.id(),2)))
            .isInstanceOf(IllegalStateException.class).hasMessage("TASK_PROJECTION_SOURCE_VERSION");
        assertThat(crashLedger(t,x.id())).isEqualTo(beforeRejectedVersion);
        tasks.reschedule(t.manager(),t.id(),x.id(),DUE.plusSeconds(60),1,"projection-delta-due1");
        parity(t,x.id());
        tasks.reschedule(t.manager(),t.id(),x.id(),DUE.plusSeconds(120),2,"projection-delta-due2");
        parity(t,x.id());
        jdbc.update("DELETE FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=?",t.id(),x.id());
        tasks.complete(t.staff(),t.id(),x.id(),3);
        parity(t,x.id()); // owner canonical fallback for missing base
        tasks.archive(t.manager(),t.id(),x.id(),4);
        parity(t,x.id());
        assertThat(reconciliation.observe(t.id()).completeAtObservation()).isTrue();
    }

    private void concurrentOwnerCommands() throws Exception {
        var t=tenant();
        var x=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"projection-race-001");
        var ready=new CountDownLatch(2);
        var go=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            java.util.concurrent.Callable<Boolean> first=()->raceReschedule(t,x.id(),DUE.plusSeconds(60),"projection-race-a",ready,go);
            java.util.concurrent.Callable<Boolean> second=()->raceReschedule(t,x.id(),DUE.plusSeconds(120),"projection-race-b",ready,go);
            var a=pool.submit(first);var b=pool.submit(second);
            try{
                assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();
            }finally{go.countDown();}
            assertThat(java.util.List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(true,false);
        }
        assertThat(projected(t,x.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",Long.class,t.id(),x.id())).isEqualTo(2);
        parity(t,x.id());
        assertThat(reconciliation.observe(t.id()).completeAtObservation()).isTrue();
    }
    private boolean raceReschedule(Tenant t,UUID task,Instant due,String key,CountDownLatch ready,CountDownLatch go) throws Exception {
        ready.countDown();
        if(!go.await(10,TimeUnit.SECONDS))throw new IllegalStateException("R3_RACE_TIMEOUT");
        try{tasks.reschedule(t.manager(),t.id(),task,due,0,key);return true;}
        catch(TaskConflictException e){assertThat(e).hasMessage("TASK_STALE_VERSION");return false;}
    }

    private void additionalOwnerParity(){
        var t=tenant();
        var x=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"projection-queue-create");
        tasks.requeue(t.manager(),t.id(),x.id(),0,"projection-queue-requeue");
        parity(t,x.id());
        tasks.assign(t.manager(),t.id(),x.id(),t.staff().userId(),1,"projection-queue-assign");
        parity(t,x.id());
        tasks.cancel(t.manager(),t.id(),x.id(),2,"projection-queue-cancel");
        parity(t,x.id());
        assertThat(reconciliation.observe(t.id()).completeAtObservation()).isTrue();
    }

    // Isolate actual writer cost from RBAC, fixture creation, reset and commit
    // latency. Both paths retain the task lock and monotonic version guard;
    // the incremental candidate uses a single bounded SQL UPDATE.
    // The STARTED event preserves the exact previous structural payload.
    // All history is created via real TaskService commands, never bulk SQL.
    private void longHistoryWriterBenchmark() throws Exception {
        var lines=new java.util.ArrayList<String>();
        lines.add("history_events,pair,order,canonical_ns,incremental_ns,delta_selected,semantic_equal");
        for(int history:new int[]{32,256,1024}){
            var t=tenant();
            var x=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"projection-bench-create");
            for(int v=1;v<history-1;v++){
                tasks.reschedule(t.manager(),t.id(),x.id(),DUE.plusSeconds(v*60L),v-1,"projection-bench-due-"+v);
            }
            long version=history-1L;
            tasks.start(t.staff(),t.id(),x.id(),version-1);
            assertThat(projected(t,x.id())).isEqualTo(version);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",
                Long.class,t.id(),x.id())).isEqualTo((long)history);
            parity(t,x.id());
            var canonical=new long[40];
            var incremental=new long[40];
            // Use separate transactions for each pair, alternate execution
            // order, discard eight warmups. Reset is outside the timer.
            for(int pair=-8;pair<40;pair++){
                boolean deltaFirst=(pair&1)==0;
                var sample=new org.springframework.transaction.support.TransactionTemplate(transactions).execute(status->{
                    long[] ns=new long[2];
                    java.util.Map<String,Object> baseline=null,candidate=null;
                    for(int leg=0;leg<2;leg++){
                        boolean delta=leg==0?deltaFirst:!deltaFirst;
                        assertThat(jdbc.update("UPDATE crm.task_timing_projection SET source_version=? WHERE tenant_id=? AND task_id=? AND generation=1",
                            version-1,t.id(),x.id())).isEqualTo(1);
                        long start=System.nanoTime();
                        boolean selected=false;
                        if(delta)selected=writer.refreshOwner(t.id(),x.id(),version);
                        else writer.refresh(t.id(),x.id(),version);
                        long elapsed=System.nanoTime()-start;
                        assertThat(elapsed).isPositive();
                        if(delta)assertThat(selected).isTrue();
                        ns[delta?1:0]=elapsed;
                        var fields=jdbc.queryForMap("""
                            SELECT source_version,policy_version,completion_structural_code,completion_candidate_at,
                                   original_evidence,original_due_at,deadline_changed
                            FROM crm.task_timing_projection
                            WHERE tenant_id=? AND task_id=? AND generation=1
                            """,t.id(),x.id());
                        if(delta)candidate=fields;else baseline=fields;
                    }
                    assertThat(candidate).isEqualTo(baseline);
                    return ns;
                });
                if(pair>=0){
                    canonical[pair]=sample[0];incremental[pair]=sample[1];
                    lines.add(history+","+pair+","+(deltaFirst?"delta-first":"canonical-first")+","+sample[0]+","+sample[1]+",true,true");
                }
            }
            parity(t,x.id());
            assertThat(reconciliation.observe(t.id()).completeAtObservation()).isTrue();
            java.util.Arrays.sort(canonical);java.util.Arrays.sort(incremental);
            System.out.printf(java.util.Locale.ROOT,
                "RADAR_R3_WRITER history=%d pairs=40 canonical_p50_ms=%.3f canonical_p95_ms=%.3f incremental_p50_ms=%.3f incremental_p95_ms=%.3f%n",
                history,canonical[19]/1e6,canonical[37]/1e6,incremental[19]/1e6,incremental[37]/1e6);
        }
        var dir=java.nio.file.Files.createDirectories(java.nio.file.Path.of("target","radar-r3-writer"));
        java.nio.file.Files.write(dir.resolve("paired-samples.csv"),lines);
    }

    // Exercise real IAM owner commands with the incremental writer enabled.
    // The projection is structural only; never a source of employee authority.
    private void securityLifecycleProjectionIntegrity(){
        var t=tenant();
        var recoveryRole=roles.createRole(t.owner(),t.id(),"R5_OWNER_RECOVERY","Explicit owner recovery");
        roles.grant(t.owner(),t.id(),recoveryRole.id(),DomainPermission.TASK_MANAGE);
        roles.grant(t.owner(),t.id(),recoveryRole.id(),DomainPermission.TASK_READ);
        roles.assignOwnWorkingRole(t.owner(),t.id(),recoveryRole.id());
        UUID staff=t.staff().userId();
        UUID staffRole=jdbc.queryForObject("SELECT role_id FROM public.iam_tenant_user_role WHERE tenant_id=? AND user_id=?",
            UUID.class,t.id(),staff);
        var x=tasks.create(t.manager(),t.id(),"Review order",staff,DUE,"r5-lifecycle-create");
        var day=DUE.atZone(java.time.ZoneOffset.UTC).toLocalDate();
        var filter=new TaskCalendarQueryService.Filter(null,null,null,TaskCalendarQueryService.DateBasis.DUE,
            day,day.plusDays(1),"UTC",false);
        assertThat(calendar.listMine(t.staff(),t.id(),filter,10,null).items())
            .extracting(i->i.timing().taskId()).containsExactly(x.id());
        var epoch=reconciliation.advance(t.id(),10).epoch();
        assertThat(reconciliation.qualify(t.id(),epoch).completeAtObservation()).isTrue();
        var before=crashLedger(t,x.id());
        // Functional read permission is live even if structural coverage passes.
        roles.revoke(t.owner(),t.id(),staffRole,DomainPermission.TASK_READ);
        assertThatThrownBy(()->calendar.listMine(t.staff(),t.id(),filter,10,null)).isInstanceOf(SecurityException.class);
        assertThat(reconciliation.currentCoverage(t.id(),epoch)).isTrue();
        assertThat(crashLedger(t,x.id())).isEqualTo(before);
        roles.grant(t.owner(),t.id(),staffRole,DomainPermission.TASK_READ);
        assertThat(calendar.listMine(t.staff(),t.id(),filter,10,null).items()).hasSize(1);
        assertThatThrownBy(()->tasks.ownerRequeueForRecovery(t.owner(),t.id(),x.id(),0,"r5-active-denied"))
            .hasMessage("TASK_ASSIGNEE_AVAILABLE");
        assertThat(crashLedger(t,x.id())).isEqualTo(before);
        long membershipVersion=jdbc.queryForObject(
            "SELECT row_version FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",
            Long.class,t.orgId(),staff);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        // IAM separation and owner recovery in one rolled-back transaction.
        tx.executeWithoutResult(status->{
            separation.offboard(t.owner(),t.id(),staff,membershipVersion);
            var queued=tasks.ownerRequeueForRecovery(t.owner(),t.id(),x.id(),0,"r5-recovery-rollback");
            assertThat(queued.state()).isEqualTo(TaskState.QUEUED);
            assertThat(projected(t,x.id())).isEqualTo(1);
            status.setRollbackOnly();
        });
        assertThat(crashLedger(t,x.id())).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT status FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",
            String.class,t.orgId(),staff)).isEqualTo("ACTIVE");
        assertThat(calendar.listMine(t.staff(),t.id(),filter,10,null).items()).hasSize(1);
        long leftVersion=separation.offboard(t.owner(),t.id(),staff,membershipVersion).rowVersion();
        assertThat(crashLedger(t,x.id())).isEqualTo(before);
        assertThatThrownBy(()->calendar.listMine(t.staff(),t.id(),filter,10,null)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.start(t.staff(),t.id(),x.id(),0)).isInstanceOf(SecurityException.class);
        UUID key=UUID.randomUUID();
        assertThatThrownBy(()->enrollment.rehire(t.owner(),t.id(),staff,leftVersion,key))
            .isInstanceOfSatisfying(IamLifecycleException.class,e->
                assertThat(e.code()).isEqualTo(IamLifecycleException.Code.IAM_RESPONSIBILITY_RECOVERY_REQUIRED));
        assertThat(crashLedger(t,x.id())).isEqualTo(before);
        assertThat(responsibility.review(t.owner(),t.id(),staff).pending().get(EmployeeResponsibilityProbe.Domain.TASKS)).isEqualTo(1L);
        tx.executeWithoutResult(status->{
            tasks.ownerRequeueForRecovery(t.owner(),t.id(),x.id(),0,"r5-recovery-commit");
            assertThat(projected(t,x.id())).isEqualTo(1);
            status.setRollbackOnly();
        });
        assertThat(crashLedger(t,x.id())).isEqualTo(before);
        assertThatThrownBy(()->enrollment.rehire(t.owner(),t.id(),staff,leftVersion,key))
            .isInstanceOfSatisfying(IamLifecycleException.class,e->
                assertThat(e.code()).isEqualTo(IamLifecycleException.Code.IAM_RESPONSIBILITY_RECOVERY_REQUIRED));
        var queued=tasks.ownerRequeueForRecovery(t.owner(),t.id(),x.id(),0,"r5-recovery-commit");
        assertThat(queued.state()).isEqualTo(TaskState.QUEUED);
        assertThat(queued.assigneeUserId()).isNull();
        assertThat(projected(t,x.id())).isEqualTo(queued.version());
        parity(t,x.id());
        assertThat(responsibility.review(t.owner(),t.id(),staff).clear()).isTrue();
        assertThat(reconciliation.currentCoverage(t.id(),epoch)).isTrue();
        var receipt=enrollment.rehire(t.owner(),t.id(),staff,leftVersion,key);
        assertThat(receipt.generation()).isGreaterThan(1L);
        assertThat(enrollment.rehire(t.owner(),t.id(),staff,leftVersion,key)).isEqualTo(receipt);
        assertThat(enrollment.acceptVersioned(t.staff(),t.id(),receipt.invitationId(),receipt.generation(),receipt.rowVersion()).status()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_user_role WHERE tenant_id=? AND user_id=?",
            Integer.class,t.id(),staff)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_effective_reporting_line WHERE tenant_id=? AND employee_id=?",
            Integer.class,t.id(),staff)).isZero();
        var fresh=verified(staff);
        assertThatThrownBy(()->calendar.listMine(fresh,t.id(),filter,10,null)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->tasks.start(fresh,t.id(),x.id(),queued.version())).isInstanceOf(SecurityException.class);
        assertThat(tasks.getMine(t.manager(),t.id(),x.id()).assigneeUserId()).isNull();
        assertThat(tasks.historyMine(t.manager(),t.id(),x.id(),10)).extracting(TaskService.Event::action)
            .containsExactly("REQUEUED","CREATED");
        assertThat(reconciliation.currentCoverage(t.id(),epoch)).isTrue();
        // Simulate incomplete projection: canonical online path still returns
        // the admitted creator's row, while the fenced shadow rejects it.
        var page=calendar.listMine(t.manager(),t.id(),filter,10,null);
        assertThat(page.items()).extracting(i->i.timing().taskId()).containsExactly(x.id());
        var fence=TaskCalendarQueryService.prepareFencedShadow(page.appliedFilter(),page.evaluatedAt(),
            t.id(),t.manager().userId(),10,null,false,epoch);
        assertThat(jdbc.query(fence.sql(),fence.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(true);
        jdbc.update("DELETE FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=?",t.id(),x.id());
        assertThat(jdbc.query(fence.sql(),fence.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(false);
        assertThat(calendar.listMine(t.manager(),t.id(),filter,10,null).items())
            .extracting(i->i.timing().taskId()).containsExactly(x.id());
        assertThatThrownBy(()->calendar.listMine(fresh,t.id(),filter,10,null)).isInstanceOf(SecurityException.class);
        assertThat(backfill.batch(t.id(),null,10).processed()).isEqualTo(1);
        parity(t,x.id());
        assertThat(reconciliation.currentCoverage(t.id(),epoch)).isTrue();
    }

    private record CrashLedger(java.util.List<java.util.Map<String,Object>> task,
                               java.util.List<java.util.Map<String,Object>> events,
                               java.util.List<java.util.Map<String,Object>> projection){}
    private CrashLedger crashLedger(Tenant t,UUID task){
        return new CrashLedger(
            jdbc.queryForList("SELECT * FROM crm.task_item WHERE tenant_id=? AND id=?",t.id(),task),
            jdbc.queryForList("SELECT * FROM crm.task_event WHERE tenant_id=? AND task_id=? ORDER BY new_version",t.id(),task),
            jdbc.queryForList("SELECT * FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=? ORDER BY generation",t.id(),task));
    }
    private record CrmLedger(CrashLedger task,java.util.List<java.util.Map<String,Object>> source,
                             java.util.List<java.util.Map<String,Object>> sourceEvents,
                             java.util.List<java.util.Map<String,Object>> links){}
    private CrmLedger crmLedger(Tenant t,UUID task,UUID source){
        return new CrmLedger(crashLedger(t,task),
            jdbc.queryForList("SELECT to_jsonb(i)::text AS row_content FROM crm.customer_interaction i WHERE tenant_id=? AND id=?",t.id(),source),
            jdbc.queryForList("SELECT * FROM crm.customer_interaction_event WHERE tenant_id=? AND interaction_id=? ORDER BY new_version",t.id(),source),
            jdbc.queryForList("SELECT * FROM crm.task_crm_followup WHERE tenant_id=? AND task_id=?",t.id(),task));
    }

    private void independentJvmCrmCancellationRecovery() throws Exception {
        var t=tenant();
        UUID role=jdbc.queryForObject("SELECT role_id FROM public.iam_tenant_user_role WHERE tenant_id=? AND user_id=?",
            UUID.class,t.id(),t.manager().userId());
        roles.grant(t.owner(),t.id(),role,DomainPermission.CRM_WRITE);
        keys.provision(t.id());
        var customer=customers.createCompany(t.manager(),t.id(),"Radar CRM qualification",null);
        var source=interactions.record(t.manager(),t.id(),customer.id(),null,
            kz.rm.crm.CrmInteractionService.Kind.CALL,t.manager().userId(),
            Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS),DUE,"r5-crm-source");
        var task=followups.create(t.manager(),t.id(),source.id(),"Review order",t.staff().userId(),DUE,"r5-crm-followup");
        var before=crmLedger(t,task.id(),source.id());
        assertThat(followups.create(t.manager(),t.id(),source.id(),"Review order",t.staff().userId(),DUE,"r5-crm-followup").id()).isEqualTo(task.id());
        assertThat(crmLedger(t,task.id(),source.id())).isEqualTo(before);
        assertThatThrownBy(()->crmReconciliation.reconcileCancelled(t.manager(),t.id(),source.id(),task.id(),0,"r5-open-source-denied"))
            .hasMessage("TASK_CRM_SOURCE_NOT_CANCELLED");
        assertThat(crmLedger(t,task.id(),source.id())).isEqualTo(before);
        String key="r5-crm-crash-"+UUID.randomUUID();
        TaskCrashWorker.run("crm-before",91,t.id(),task.id(),t.manager().userId(),DUE,key,source.id());
        assertThat(crmLedger(t,task.id(),source.id())).isEqualTo(before);
        TaskCrashWorker.run("crm-after",92,t.id(),task.id(),t.manager().userId(),DUE,key,source.id());
        var committed=crmLedger(t,task.id(),source.id());
        assertThat(committed.sourceEvents()).hasSize(2);
        assertThat(committed.links()).isEqualTo(before.links());
        assertThat(committed.task().events()).hasSize(2);
        assertThat(projected(t,task.id())).isEqualTo(1);
        assertThat(interactions.get(t.manager(),t.id(),source.id()).status()).isEqualTo(kz.rm.crm.CrmInteractionService.Status.CANCELLED);
        assertThat(tasks.getMine(t.manager(),t.id(),task.id()).state()).isEqualTo(TaskState.CANCELLED);
        assertThat(crmReconciliation.pending(t.manager(),t.id(),source.id(),10)).isEmpty();
        assertThat(tasks.historyMine(t.manager(),t.id(),task.id(),10).getFirst().reasonCode()).isEqualTo("SOURCE_CANCELLED");
        parity(t,task.id());
        TaskCrashWorker.run("crm-retry",0,t.id(),task.id(),t.manager().userId(),DUE,key,source.id());
        assertThat(crmLedger(t,task.id(),source.id())).isEqualTo(committed);
        assertThat(reconciliation.observe(t.id()).completeAtObservation()).isTrue();
    }

    private void independentJvmDeadlineRecovery() throws Exception {
        var t=tenant();
        var x=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"fas-crash-create-"+UUID.randomUUID());
        var next=DUE.plusSeconds(3600);
        String key="fas-crash-due-"+UUID.randomUUID();
        var before=crashLedger(t,x.id());
        TaskCrashWorker.run("before",91,t.id(),x.id(),t.manager().userId(),next,key);
        assertThat(crashLedger(t,x.id())).isEqualTo(before);
        assertThat(projected(t,x.id())).isZero();
        TaskCrashWorker.run("after",92,t.id(),x.id(),t.manager().userId(),next,key);
        var committed=crashLedger(t,x.id());
        assertThat(committed.task()).hasSize(1);
        assertThat(committed.events()).hasSize(2);
        assertThat(committed.projection()).hasSize(1);
        var changed=tasks.getMine(t.manager(),t.id(),x.id());
        assertThat(changed.version()).isEqualTo(1);
        assertThat(changed.dueAt()).isEqualTo(next);
        assertThat(projected(t,x.id())).isEqualTo(1);
        parity(t,x.id());
        TaskCrashWorker.run("retry",0,t.id(),x.id(),t.manager().userId(),next,key);
        assertThat(crashLedger(t,x.id())).isEqualTo(committed);
        assertThatThrownBy(()->tasks.reschedule(t.manager(),t.id(),x.id(),next.plusSeconds(1),0,key))
            .isInstanceOf(TaskConflictException.class).hasMessage("TASK_REQUEST_REPLAY_CONFLICT");
        assertThat(crashLedger(t,x.id())).isEqualTo(committed);
        parity(t,x.id());
    }

    @Test void managedShadowParityUsesLiveReportingScope(){
        var t=tenant();
        UUID supervisor=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "task-supervisor-"+UUID.randomUUID(),"Supervisor")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),t.orgId(),supervisor,
            OrganizationMembershipEntity.Role.MANAGER));
        UUID role=jdbc.queryForObject("SELECT role_id FROM public.iam_tenant_user_role WHERE tenant_id=? AND user_id=?",
            UUID.class,t.id(),t.manager().userId());
        roles.assign(t.owner(),t.id(),supervisor,role);
        var actor=verified(supervisor);
        var x=tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),DUE,"managed-shadow-001");
        var day=DUE.atZone(java.time.ZoneOffset.UTC).toLocalDate();
        var filter=new TaskCalendarQueryService.Filter(null,null,null,TaskCalendarQueryService.DateBasis.DUE,
            day,day.plusDays(1),"UTC",false);
        // Complete under the original authorized manager, before moving the
        // employee. Keep the creator different from the supervisor so that
        // detach proves loss of hierarchy-derived visibility, not ownership.
        var completed=completeEarly(t,"indexed-managed",false);
        var early=earlyFilter(TaskCalendarQueryService.Perspective.ALL_VISIBLE,java.util.Set.of(TaskState.COMPLETED));
        var epoch=reconciliation.advance(t.id(),10).epoch();
        assertThat(reconciliation.qualify(t.id(),epoch).completeAtObservation()).isTrue();
        var beforeTransfer=calendar.listManaged(actor,t.id(),early,10,null);
        assertThat(beforeTransfer.items()).isEmpty();
        indexedShadow(beforeTransfer,t.id(),supervisor,10,null,true,true);
        assertThat(calendar.listManaged(actor,t.id(),filter,1,null).items()).isEmpty();
        hierarchy.setManager(t.owner(),t.id(),t.staff().userId(),supervisor,1);
        assertThatThrownBy(()->tasks.create(t.manager(),t.id(),"Review order",t.staff().userId(),
            Instant.now().plusSeconds(7*86400),"indexed-former-manager"))
            .isInstanceOf(SecurityException.class).hasMessage("TASK_REPORTING_SCOPE_DENIED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_item WHERE tenant_id=? AND created_request_key=?",
            Long.class,t.id(),"indexed-former-manager")).isZero();
        var page=calendar.listManaged(actor,t.id(),filter,1,null);
        assertThat(page.items()).extracting(i->i.timing().taskId()).containsExactly(x.id());
        var shadow=TaskCalendarQueryService.prepareShadow(page.appliedFilter(),page.evaluatedAt(),t.id(),supervisor,1,null,true);
        assertThat(jdbc.query(shadow.sql(),shadow.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(true);
        var earlyPage=calendar.listManaged(actor,t.id(),early,10,null);
        assertThat(earlyPage.items()).extracting(i->i.timing().taskId()).containsExactly(completed);
        indexedShadow(earlyPage,t.id(),supervisor,10,null,true,true);
        var fenced=TaskCalendarQueryService.prepareFencedShadow(earlyPage.appliedFilter(),earlyPage.evaluatedAt(),
            t.id(),supervisor,10,null,true,epoch);
        assertThat(jdbc.query(fenced.sql(),fenced.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(true);
        hierarchy.setManager(t.owner(),t.id(),t.staff().userId(),null,2);
        assertThat(calendar.listManaged(actor,t.id(),filter,1,null).items()).isEmpty();
        var detached=calendar.listManaged(actor,t.id(),early,10,null);
        assertThat(detached.items()).isEmpty();
        indexedShadow(detached,t.id(),supervisor,10,null,true,true);
        assertThat(jdbc.query(fenced.sql(),fenced.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(true);
        assertThat(jdbc.query(shadow.sql(),shadow.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(true);
        jdbc.update("DELETE FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=?",t.id(),x.id());
        assertThat(jdbc.query(shadow.sql(),shadow.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(false);
    }
}
