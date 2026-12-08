package kz.rm.intelligence;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="RM_TEST_DB_URL",matches="jdbc:postgresql:.*")
@SpringBootTest(properties={
    "rm.mvp.service-mode.enabled=true",
    "rm.currency.commerce-admission.enabled=true"
})
class AnalyticalJobFoundationQualificationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired kz.rm.iam.OrganizationRepository organizations;
    @Autowired kz.rm.iam.WorkspaceRepository workspaces;
    @Autowired kz.rm.iam.UserAccountRepository users;

    UUID tenant() {
        var org=organizations.saveAndFlush(new kz.rm.iam.OrganizationEntity(UUID.randomUUID(),"Scheduler LLP","Scheduler","KZ"));
        UUID t=workspaces.saveAndFlush(kz.rm.iam.WorkspaceEntity.organization(UUID.randomUUID(),org.getId())).getId();
        UUID actor=users.saveAndFlush(new kz.rm.iam.UserAccountEntity(UUID.randomUUID(),"scheduler-"+UUID.randomUUID(),"Owner")).getId();
        jdbc.update("INSERT INTO crm.int_calendar_policy(tenant_id,version,zone_id,effective_from,created_by,created_at) VALUES (?,1,'Asia/Almaty',CURRENT_TIMESTAMP,?,CURRENT_TIMESTAMP)",t,actor);
        return t;
    }
    UUID enqueue(UUID t,String type,int hour,long version) {
        UUID j=UUID.randomUUID();
        var slot=OffsetDateTime.parse("2026-11-26T00:15:00Z").plusHours(hour);
        jdbc.update("""
            INSERT INTO crm.int_analytics_job_run(tenant_id,job_id,job_type,scheduled_slot,scheduled_at,
              business_day,calendar_version,zone_id,from_day,until_day,generation_id,status)
            VALUES (?,?,?,?,?,DATE '2026-11-25',?,'Asia/Almaty',?,?,?,'PENDING')
            """,t,j,type,slot,slot,version,
            type.equals("NIGHT")?java.sql.Date.valueOf("2026-11-01"):null,
            type.equals("NIGHT")?java.sql.Date.valueOf("2026-11-26"):null,
            type.equals("NIGHT")?UUID.randomUUID():null);
        return j;
    }
    void claim(UUID t,UUID j,int slot) {
        jdbc.update("""
            UPDATE crm.int_analytics_job_run SET status='RUNNING',cluster_slot=?,lease_owner=?,
              lease_until=clock_timestamp()+interval '5 minutes',attempt_token=attempt_token+1,attempts=attempts+1
            WHERE tenant_id=? AND job_id=?
            """,slot,UUID.randomUUID(),t,j);
    }
    void release(UUID t,UUID j) {
        jdbc.update("UPDATE crm.int_analytics_job_run SET status='PENDING',cluster_slot=NULL,lease_owner=NULL,lease_until=NULL WHERE tenant_id=? AND job_id=?",t,j);
    }
    @Test void durableJobScheduleIdentityPg() {
        UUID t=tenant(); UUID other=tenant();
        enqueue(t,"NIGHT",0,1);
        assertThatThrownBy(()->enqueue(t,"NIGHT",0,1)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->enqueue(t,"NIGHT",1,1)).isInstanceOf(DataIntegrityViolationException.class);
        enqueue(other,"NIGHT",0,1);
        assertThatThrownBy(()->enqueue(t,"INTRADAY",3,2)).isInstanceOf(DataIntegrityViolationException.class);
    }
    @Test void durableJobSlotAndTenantFencesPg() {
        UUID t=tenant(), other=tenant();
        UUID first=enqueue(t,"NIGHT",0,1), second=enqueue(t,"INTRADAY",3,1), third=enqueue(other,"NIGHT",0,1);
        claim(t,first,1);
        try {
            assertThatThrownBy(()->claim(t,second,2)).isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(()->claim(other,third,1)).isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(()->claim(other,third,5)).isInstanceOf(DataIntegrityViolationException.class);
            claim(other,third,2);
            release(other,third);
        } finally { release(t,first); }
    }
    @Test void durableJobScopeAndAttemptFencesPg() {
        UUID t=tenant(), j=enqueue(t,"NIGHT",0,1);
        assertThatThrownBy(()->jdbc.update("UPDATE crm.int_analytics_job_run SET generation_id=? WHERE tenant_id=? AND job_id=?",UUID.randomUUID(),t,j)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE crm.int_analytics_job_run SET status='RUNNING' WHERE tenant_id=? AND job_id=?",t,j)).isInstanceOf(DataIntegrityViolationException.class);
        claim(t,j,1);
        try {
            assertThatThrownBy(()->jdbc.update("UPDATE crm.int_analytics_job_run SET attempt_token=0 WHERE tenant_id=? AND job_id=?",t,j)).isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(()->jdbc.update("UPDATE crm.int_analytics_job_run SET lease_owner=? WHERE tenant_id=? AND job_id=?",UUID.randomUUID(),t,j)).isInstanceOf(DataIntegrityViolationException.class);
        } finally { release(t,j); }
        assertThat(jdbc.queryForObject("SELECT attempt_token FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",Long.class,t,j)).isEqualTo(1L);
    }
    @Test void durableJobPublicPrivilegesPg() {
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
            CROSS JOIN LATERAL aclexplode(coalesce(c.relacl,acldefault('r',c.relowner))) a
            WHERE n.nspname='crm' AND c.relname='int_analytics_job_run' AND a.grantee=0
            """,Integer.class)).isZero();
    }

    @Autowired AnalyticalJobRepository jobs;
    @Autowired org.springframework.context.ApplicationContext context;

    private AnalyticalJobRepository.NightSpec spec(UUID t, int hour, LocalDate from) {
        var slot=java.time.Instant.parse("2026-11-26T00:15:00Z").plusSeconds(hour*3600L);
        return new AnalyticalJobRepository.NightSpec(t,UUID.randomUUID(),UUID.randomUUID(),
            slot,slot,LocalDate.of(2026,11,25),1,"Asia/Almaty",from,
            LocalDate.of(2026,11,26),null);
    }

    @Test void repositoryAdoptsWinningImmutableScopePg() {
        UUID t=tenant();
        var from=LocalDate.of(2026,11,1);
        var first=spec(t,0,from);
        var saved=jobs.enqueueNight(first);
        assertThat(saved.outcome()).isEqualTo(AnalyticalJobRepository.Outcome.INSERTED);
        var replay=jobs.enqueueNight(spec(t,0,from));
        assertThat(replay.outcome()).isEqualTo(AnalyticalJobRepository.Outcome.EXISTING);
        assertThat(replay.job()).isEqualTo(first.job());
        assertThat(replay.generation()).isEqualTo(first.generation());
        assertThat(jobs.enqueueNight(spec(t,0,from.plusDays(1))).outcome())
            .isEqualTo(AnalyticalJobRepository.Outcome.CONFLICT);
        assertThat(jobs.enqueueNight(spec(t,1,from)).outcome())
            .isEqualTo(AnalyticalJobRepository.Outcome.CONFLICT);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id=?",
            Integer.class,t)).isEqualTo(1);
        assertThat(jobs.enqueueNight(spec(tenant(),0,from)).outcome())
            .isEqualTo(AnalyticalJobRepository.Outcome.INSERTED);
    }

    @Test void repositoryConcurrentEnqueuePg() throws Exception {
        UUID t=tenant();
        var from=LocalDate.of(2026,11,1);
        var start=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->{start.await();return jobs.enqueueNight(spec(t,0,from));});
            var b=pool.submit(()->{start.await();return jobs.enqueueNight(spec(t,0,from));});
            start.countDown();
            var x=a.get(20,java.util.concurrent.TimeUnit.SECONDS);
            var y=b.get(20,java.util.concurrent.TimeUnit.SECONDS);
            assertThat(java.util.List.of(x.outcome(),y.outcome())).containsExactlyInAnyOrder(
                AnalyticalJobRepository.Outcome.INSERTED,AnalyticalJobRepository.Outcome.EXISTING);
            assertThat(x.job()).isEqualTo(y.job());
            assertThat(x.generation()).isEqualTo(y.generation());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id=?",
                Integer.class,t)).isEqualTo(1);
        } finally {pool.shutdownNow();}
    }

    @Test void repositoryRejectsUnknownCalendarScopePg() {
        UUID t=tenant();
        var valid=spec(t,0,LocalDate.of(2026,11,1));
        var unknownVersion=new AnalyticalJobRepository.NightSpec(t,UUID.randomUUID(),UUID.randomUUID(),
            valid.slot(),valid.scheduledAt(),valid.businessDay(),2,"Asia/Almaty",
            valid.fromDay(),valid.untilDay(),null);
        var wrongZone=new AnalyticalJobRepository.NightSpec(t,UUID.randomUUID(),UUID.randomUUID(),
            valid.slot(),valid.scheduledAt(),valid.businessDay(),1,"UTC",
            valid.fromDay(),valid.untilDay(),null);
        assertThat(jobs.enqueueNight(unknownVersion).outcome())
            .isEqualTo(AnalyticalJobRepository.Outcome.CONFLICT);
        assertThat(jobs.enqueueNight(wrongZone).outcome())
            .isEqualTo(AnalyticalJobRepository.Outcome.CONFLICT);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id=?",
            Integer.class,t)).isZero();
        assertThat(jobs.enqueueNight(valid).outcome())
            .isEqualTo(AnalyticalJobRepository.Outcome.INSERTED);
    }


    private UUID activeTenant() {
        UUID t=tenant();
        jdbc.update("UPDATE public.org_organization SET status='ACTIVE' WHERE id=(SELECT organization_id FROM public.iam_workspace WHERE id=?)",t);
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?",t);
        return t;
    }

    @Test void schedulerNightSlotsRespectCalendar() {
        var almaty=new PeriodResolver.Policy(java.time.ZoneId.of("Asia/Almaty"),1);
        var berlin=new PeriodResolver.Policy(java.time.ZoneId.of("Europe/Berlin"),2);
        var now=java.time.Instant.parse("2026-11-26T19:14:59Z");
        assertThat(AnalyticalJobService.latestNight(now,almaty).until()).isEqualTo(LocalDate.of(2026,11,26));
        var due=AnalyticalJobService.latestNight(now.plusSeconds(1),almaty);
        assertThat(due.until()).isEqualTo(LocalDate.of(2026,11,27));
        assertThat(due.slot()).isEqualTo(java.time.Instant.parse("2026-11-26T19:15:00Z"));
        assertThat(AnalyticalJobService.latestNight(now.plusSeconds(1),berlin).until())
            .isEqualTo(LocalDate.of(2026,11,26));
        var havana=new PeriodResolver.Policy(java.time.ZoneId.of("America/Havana"),1);
        // Midnight overlap: choose the earlier offset; repeated hour cannot create a new slot.
        var early=AnalyticalJobService.latestNight(java.time.Instant.parse("2026-11-01T04:20:00Z"),havana);
        var late=AnalyticalJobService.latestNight(java.time.Instant.parse("2026-11-01T05:20:00Z"),havana);
        assertThat(early).isEqualTo(late);
        assertThat(early.slot()).isEqualTo(java.time.Instant.parse("2026-11-01T04:15:00Z"));
    }

    @Test void schedulerPlansOnlyActivePilotAndEffectiveCalendarPg() {
        UUID t=activeTenant(),inactive=tenant();
        var now=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant();
        var due=AnalyticalJobService.latestNight(now,new PeriodResolver.Policy(java.time.ZoneId.of("Asia/Almaty"),1));
        LocalDate from=due.until().minusDays(10);
        assertThat(jobs.planNight(inactive,from).state()).isEqualTo(AnalyticalJobRepository.PlanState.INELIGIBLE);
        jdbc.update("""
            INSERT INTO crm.int_calendar_policy(tenant_id,version,zone_id,effective_from,created_by,created_at)
            SELECT tenant_id,2,'Europe/Berlin',effective_from+interval '2 days',created_by,created_at+interval '2 days'
            FROM crm.int_calendar_policy WHERE tenant_id=? AND version=1
            """,t);
        var first=jobs.planNight(t,from);
        assertThat(first.state()).isEqualTo(AnalyticalJobRepository.PlanState.INSERTED);
        var replay=jobs.planNight(t,from);
        assertThat(replay.state()).isEqualTo(AnalyticalJobRepository.PlanState.EXISTING);
        assertThat(replay.job()).isEqualTo(first.job());
        assertThat(replay.generation()).isEqualTo(first.generation());
        assertThat(jdbc.queryForObject("SELECT calendar_version FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",
            Long.class,t,first.job())).isEqualTo(1L);
        assertThat(jobs.planNight(t,from.minusDays(32)).state()).isEqualTo(AnalyticalJobRepository.PlanState.OUTSIDE_PILOT);
    }

    @Test void schedulerConcurrentClaimsAndExpiredTakeoverPg() throws Exception {
        UUID t=activeTenant(),other=activeTenant(),a=UUID.randomUUID(),b=UUID.randomUUID();
        enqueue(t,"NIGHT",0,1);enqueue(other,"NIGHT",0,1);
        // Existing fixture slots are historically dated; use DB clock for claim eligibility.
        var tenants=java.util.Map.of(t,LocalDate.of(2026,11,1),other,LocalDate.of(2026,11,1));
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        var start=new java.util.concurrent.CountDownLatch(1);
        try {
            var x=pool.submit(()->{start.await();return jobs.claimNext(a,tenants,2,30);});
            var y=pool.submit(()->{start.await();return jobs.claimNext(b,tenants,2,30);});
            start.countDown();
            var first=x.get(20,java.util.concurrent.TimeUnit.SECONDS).orElseThrow();
            var second=y.get(20,java.util.concurrent.TimeUnit.SECONDS).orElseGet(()->jobs.claimNext(b,tenants,2,30).orElseThrow());
            assertThat(first.tenant()).isNotEqualTo(second.tenant());
            assertThat(first.slot()).isNotEqualTo(second.slot());
            assertThat(jobs.claimNext(UUID.randomUUID(),tenants,2,30)).isEmpty();
            assertThat(jobs.yieldProgress(first)).isTrue();
            assertThat(jobs.yieldProgress(second)).isTrue();
        } finally {pool.shutdownNow();}
        // Separate tenant, cap 1: expired claim must be reclaimed even with no free slot.
        UUID recovery=activeTenant();enqueue(recovery,"NIGHT",0,1);
        var scope=java.util.Map.of(recovery,LocalDate.of(2026,11,1));
        var old=jobs.claimNext(a,scope,1,1).orElseThrow();
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while(Boolean.TRUE.equals(jdbc.queryForObject("SELECT lease_until>clock_timestamp() FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",Boolean.class,recovery,old.job()))){
            if(System.nanoTime()>deadline)throw new AssertionError("lease did not expire");
            Thread.sleep(25);
        }
        var next=jobs.claimNext(b,scope,1,30).orElseThrow();
        assertThat(next.job()).isEqualTo(old.job());
        assertThat(next.generation()).isEqualTo(old.generation());
        assertThat(next.slot()).isEqualTo(old.slot());
        assertThat(next.token()).isEqualTo(old.token()+1);
        assertThat(jobs.renew(old,30)).isEmpty();
        assertThat(jobs.yieldProgress(old)).isFalse();
        assertThat(jobs.retry(old,AnalyticalJobRepository.Failure.TRANSIENT)).isFalse();
        assertThat(jobs.renew(next,30)).isPresent();
        assertThat(jobs.yieldProgress(next)).isTrue();
    }

    @Test void schedulerRetryBudgetAndPolicyDriftPg() {
        UUID t=activeTenant();enqueue(t,"NIGHT",0,1);
        var scope=java.util.Map.of(t,LocalDate.of(2026,11,1));
        UUID worker=UUID.randomUUID();
        for(int i=0;i<4;i++){
            var c=jobs.claimNext(worker,scope,1,30).orElseThrow();
            assertThat(jobs.retry(c,AnalyticalJobRepository.Failure.TRANSIENT)).isTrue();
            assertThat(jdbc.queryForObject("SELECT consecutive_failures FROM crm.int_analytics_job_run WHERE tenant_id=?",Integer.class,t)).isEqualTo(i+1);
            if(i<3)jdbc.update("UPDATE crm.int_analytics_job_run SET next_attempt_at=clock_timestamp() WHERE tenant_id=?",t);
        }
        assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=?",String.class,t)).isEqualTo("FAILED");
        assertThat(jobs.claimNext(worker,scope,1,30)).isEmpty();
        UUID other=activeTenant();enqueue(other,"NIGHT",0,1);
        jdbc.update("UPDATE public.iam_workspace SET status='SUSPENDED' WHERE id=?",other);
        assertThat(jobs.claimNext(worker,java.util.Map.of(other,LocalDate.of(2026,11,1)),1,30)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=?",String.class,other)).isEqualTo("BLOCKED");
    }


    @Test void schedulerRejectsWrongPilotAndForgedClaimPg() {
        UUID t=activeTenant();enqueue(t,"NIGHT",0,1);
        UUID worker=UUID.randomUUID();
        LocalDate from=LocalDate.of(2026,11,1);
        var c=jobs.claimNext(worker,java.util.Map.of(t,from),1,30).orElseThrow();
        var forged=new AnalyticalJobRepository.Claim(c.tenant(),c.job(),UUID.randomUUID(),
            c.worker(),c.token(),c.slot(),c.leaseUntil(),c.calendar(),c.from(),c.until(),c.expectedPrevious());
        try {
            assertThat(jobs.renew(forged,30)).isEmpty();
            assertThat(jobs.yieldProgress(forged)).isFalse();
            assertThat(jobs.retry(forged,AnalyticalJobRepository.Failure.TRANSIENT)).isFalse();
            assertThat(jobs.block(forged,AnalyticalJobRepository.Failure.SOURCE_INCOMPLETE)).isFalse();
            assertThat(jobs.renew(c,30)).isPresent();
            jdbc.update("UPDATE public.iam_workspace SET status='SUSPENDED' WHERE id=?",t);
            assertThat(jobs.renew(c,30)).isEmpty();
            assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=?",String.class,t))
                .isEqualTo("BLOCKED");
        } finally {jobs.yieldProgress(c);}
        UUID other=activeTenant();enqueue(other,"NIGHT",0,1);
        assertThat(jobs.claimNext(worker,java.util.Map.of(other,from.plusDays(1)),1,30)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=?",String.class,other))
            .isEqualTo("BLOCKED");
    }

    @Test void schedulerDefaultOffAndMissingCalendarPg() {
        assertThat(context.getBeansOfType(AnalyticalLifecycleScheduler.class)).isEmpty();
        var org=organizations.saveAndFlush(new kz.rm.iam.OrganizationEntity(UUID.randomUUID(),"No calendar LLP","No calendar","KZ"));
        UUID t=workspaces.saveAndFlush(kz.rm.iam.WorkspaceEntity.organization(UUID.randomUUID(),org.getId())).getId();
        jdbc.update("UPDATE public.org_organization SET status='ACTIVE' WHERE id=?",org.getId());
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?",t);
        assertThat(jobs.planNight(t,LocalDate.of(2026,11,1)).state()).isEqualTo(AnalyticalJobRepository.PlanState.NO_CALENDAR);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id=?",Integer.class,t)).isZero();
    }

    @Test void schedulerNightGapShiftsForward() {
        var policy=new PeriodResolver.Policy(java.time.ZoneId.of("America/Havana"),1);
        var before=AnalyticalJobService.latestNight(java.time.Instant.parse("2026-03-08T05:14:59Z"),policy);
        var after=AnalyticalJobService.latestNight(java.time.Instant.parse("2026-03-08T05:15:00Z"),policy);
        assertThat(before.until()).isEqualTo(LocalDate.of(2026,3,7));
        assertThat(after.until()).isEqualTo(LocalDate.of(2026,3,8));
        assertThat(after.slot()).isEqualTo(java.time.Instant.parse("2026-03-08T05:15:00Z"));
    }


    @Autowired GenerationRebuildService rebuild;
    @Autowired MultidimensionalCoverageService coverage;
    @Autowired AnalyticalJobService jobService;
    @Autowired L1ProjectionService l1;

    private UUID ready(AnalyticalJobRepository.Claim c){
        var request=new GenerationRebuildService.Request(c.tenant(),c.generation(),c.calendar(),c.from(),c.until());
        for(int i=0;i<10;i++){
            var p=rebuild.step(request,100,128);
            if(p.state()==GenerationRebuildService.State.READY)return p.proof();
            assertThat(p.state()).isIn(GenerationRebuildService.State.REPLAY_PENDING,GenerationRebuildService.State.ROLLUP_PENDING);
        }
        throw new AssertionError("generation never ready");
    }

    @Test void schedulerAtomicActivationAndCompletionRollbackPg() {
        UUID t=activeTenant();enqueue(t,"NIGHT",0,1);
        var pilot=java.util.Map.of(t,LocalDate.of(2026,11,1));
        var c=jobs.claimNext(UUID.randomUUID(),pilot,1,300).orElseThrow();
        UUID proof=ready(c);
        String fault="sched_completion_"+c.job().toString().replace("-","");
        jdbc.execute("CREATE FUNCTION crm."+fault+"() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.job_id='"
            +c.job()+"'::uuid AND NEW.status='COMPLETED' THEN RAISE EXCEPTION 'SCHED_COMPLETION_FAULT'; END IF; RETURN NEW; END; $$");
        jdbc.execute("CREATE TRIGGER "+fault+" BEFORE UPDATE ON crm.int_analytics_job_run FOR EACH ROW EXECUTE FUNCTION crm."+fault+"()");
        try{
            assertThatThrownBy(()->coverage.activateScheduled(c,proof,jobs)).hasStackTraceContaining("SCHED_COMPLETION_FAULT");
            assertThat(l1.lifecycle(t,c.generation()).state()).isEqualTo("BUILDING");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_active_generation WHERE tenant_id=?",Integer.class,t)).isZero();
            assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=?",String.class,t)).isEqualTo("RUNNING");
            assertThat(coverage.status(t,c.generation(),proof)).isEqualTo(MultidimensionalCoverageService.Status.CURRENT);
        }finally{
            jdbc.execute("DROP TRIGGER "+fault+" ON crm.int_analytics_job_run");
            jdbc.execute("DROP FUNCTION crm."+fault+"()");
        }
        var activated=coverage.activateScheduled(c,proof,jobs);
        assertThat(activated.generation()).isEqualTo(c.generation());
        assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=?",String.class,t)).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT active_proof_id FROM crm.int_analytics_job_run WHERE tenant_id=?",UUID.class,t))
            .isEqualTo(activated.activeProof());
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.int_analytics_job_run j JOIN crm.int_dim_coverage_proof p
              ON (p.tenant_id,p.generation_id,p.proof_id)=(j.tenant_id,j.generation_id,j.active_proof_id)
            WHERE j.tenant_id=? AND j.actual_as_of=p.observed_at AND j.source_revision=p.source_revision
              AND j.lease_owner IS NULL AND j.cluster_slot IS NULL AND j.lease_until IS NULL
            """,Integer.class,t)).isEqualTo(1);
        assertThatThrownBy(()->coverage.activateScheduled(c,proof,jobs)).hasMessage("INT_JOB_LEASE_LOST");
    }

    @Test void schedulerWorkerResumesBoundedGenerationPg() {
        UUID t=activeTenant();
        var now=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant();
        var due=AnalyticalJobService.latestNight(now,new PeriodResolver.Policy(java.time.ZoneId.of("Asia/Almaty"),1));
        LocalDate from=due.until().minusDays(7);
        var plan=jobs.planNight(t,from);
        assertThat(plan.state()).isEqualTo(AnalyticalJobRepository.PlanState.INSERTED);
        var pilot=java.util.Map.of(t,from);
        var limits=new AnalyticalJobService.Limits(1,300,100,2);
        // First bounded step leaves durable period stamps; no pointer.
        assertThat(jobService.runNext(UUID.randomUUID(),pilot,limits)).isEqualTo(AnalyticalJobService.RunResult.YIELDED);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_l3_period WHERE tenant_id=? AND generation_id=?",
            Integer.class,t,plan.generation())).isPositive();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_active_generation WHERE tenant_id=?",Integer.class,t)).isZero();
        AnalyticalJobService.RunResult outcome=AnalyticalJobService.RunResult.YIELDED;
        for(int i=0;i<20&&outcome==AnalyticalJobService.RunResult.YIELDED;i++){
            jdbc.update("UPDATE crm.int_analytics_job_run SET next_attempt_at=clock_timestamp() WHERE tenant_id=? AND status='PENDING'",t);
            outcome=jobService.runNext(UUID.randomUUID(),pilot,limits);
        }
        assertThat(outcome).isEqualTo(AnalyticalJobService.RunResult.COMPLETED);
        assertThat(jdbc.queryForObject("SELECT generation_id FROM crm.int_active_generation WHERE tenant_id=? AND projection_code='L3'",UUID.class,t))
            .isEqualTo(plan.generation());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_projection_generation WHERE tenant_id=?",Integer.class,t)).isEqualTo(1);
        assertThat(jobs.planNight(t,from).state()).isEqualTo(AnalyticalJobRepository.PlanState.EXISTING);
        assertThat(jobService.runNext(UUID.randomUUID(),pilot,limits)).isEqualTo(AnalyticalJobService.RunResult.NO_WORK);
    }

    @Test void schedulerActivationRejectsCalendarDriftAndLostLeasePg() {
        UUID t=activeTenant();enqueue(t,"NIGHT",0,1);
        var pilot=java.util.Map.of(t,LocalDate.of(2026,11,1));
        var c=jobs.claimNext(UUID.randomUUID(),pilot,1,300).orElseThrow();
        UUID proof=ready(c);
        jdbc.update("""
            INSERT INTO crm.int_calendar_policy(tenant_id,version,zone_id,effective_from,created_by,created_at)
            SELECT tenant_id,2,'Europe/Berlin',effective_from,created_by,created_at
            FROM crm.int_calendar_policy WHERE tenant_id=? AND version=1
            """,t);
        assertThatThrownBy(()->coverage.activateScheduled(c,proof,jobs)).hasMessage("INT_JOB_POLICY_CHANGED");
        assertThat(jobs.renew(c,300)).isEmpty();
        assertThatThrownBy(()->coverage.activateScheduled(c,proof,jobs)).hasMessage("INT_JOB_LEASE_LOST");
        assertThat(l1.lifecycle(t,c.generation()).state()).isEqualTo("BUILDING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_active_generation WHERE tenant_id=?",Integer.class,t)).isZero();
    }


    @Test void schedulerLeaseExpiryDuringActivationRollsBackPg() {
        UUID t=activeTenant();enqueue(t,"NIGHT",0,1);
        var pilot=java.util.Map.of(t,LocalDate.of(2026,11,1));
        var prepared=jobs.claimNext(UUID.randomUUID(),pilot,1,300).orElseThrow();
        UUID proof=ready(prepared);
        assertThat(jobs.yieldProgress(prepared)).isTrue();
        jdbc.update("UPDATE crm.int_analytics_job_run SET next_attempt_at=clock_timestamp() WHERE tenant_id=?",t);
        var old=jobs.claimNext(UUID.randomUUID(),pilot,1,5).orElseThrow();
        String fault="sched_expiry_"+old.job().toString().replace("-","");
        // The existing activation writes the pointer before completing the job.
        // Wait against the persisted DB deadline, not the test JVM clock.
        jdbc.execute("CREATE FUNCTION crm."+fault+"() RETURNS trigger LANGUAGE plpgsql AS $$ "
            +"DECLARE deadline timestamptz; BEGIN IF NEW.tenant_id='"+t+"'::uuid "
            +"AND NEW.generation_id='"+old.generation()+"'::uuid THEN "
            +"SELECT lease_until INTO deadline FROM crm.int_analytics_job_run "
            +"WHERE tenant_id=NEW.tenant_id AND job_id='"+old.job()+"'::uuid; "
            +"PERFORM pg_sleep(greatest(0,extract(epoch FROM deadline-clock_timestamp())+0.1)); "
            +"END IF; RETURN NEW; END; $$");
        jdbc.execute("CREATE TRIGGER "+fault+" BEFORE INSERT ON crm.int_active_generation FOR EACH ROW EXECUTE FUNCTION crm."+fault+"()");
        try{
            assertThatThrownBy(()->coverage.activateScheduled(old,proof,jobs))
                .hasMessage("INT_JOB_COMPLETION_FENCE");
            assertThat(l1.lifecycle(t,old.generation()).state()).isEqualTo("BUILDING");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_active_generation WHERE tenant_id=?",Integer.class,t)).isZero();
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_dim_coverage_proof WHERE tenant_id=? AND generation_id=? AND lifecycle_revision=1
                """,Integer.class,t,old.generation())).isZero();
            assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=?",String.class,t)).isEqualTo("RUNNING");
        }finally{
            jdbc.execute("DROP TRIGGER "+fault+" ON crm.int_active_generation");
            jdbc.execute("DROP FUNCTION crm."+fault+"()");
        }
        var takeover=jobs.claimNext(UUID.randomUUID(),pilot,1,300).orElseThrow();
        assertThat(takeover.job()).isEqualTo(old.job());
        assertThat(takeover.generation()).isEqualTo(old.generation());
        assertThat(takeover.slot()).isEqualTo(old.slot());
        assertThat(takeover.token()).isEqualTo(old.token()+1);
        assertThatThrownBy(()->coverage.activateScheduled(old,proof,jobs)).hasMessage("INT_JOB_LEASE_LOST");
        var active=coverage.activateScheduled(takeover,proof,jobs);
        assertThat(active.generation()).isEqualTo(old.generation());
        assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=?",String.class,t)).isEqualTo("COMPLETED");
    }


    @Test void schedulerReplacementRollbackPreservesActiveGenerationPg() {
        UUID t=activeTenant();
        LocalDate from=LocalDate.of(2026,11,1),until=LocalDate.of(2026,11,26);
        UUID previous=UUID.randomUUID();
        var request=new GenerationRebuildService.Request(t,previous,1,from,until.minusDays(1));
        UUID admission=null;
        for(int i=0;i<10;i++){
            var p=rebuild.step(request,100,128);
            if(p.state()==GenerationRebuildService.State.READY){admission=p.proof();break;}
        }
        assertThat(admission).isNotNull();
        var prior=coverage.activate(t,previous,admission,null);
        var slot=java.time.Instant.parse("2026-11-26T00:15:00Z");
        var spec=new AnalyticalJobRepository.NightSpec(t,UUID.randomUUID(),UUID.randomUUID(),slot,slot,
            until.minusDays(1),1,"Asia/Almaty",from,until,previous);
        assertThat(jobs.enqueueNight(spec).outcome()).isEqualTo(AnalyticalJobRepository.Outcome.INSERTED);
        var c=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(t,from),1,300).orElseThrow();
        UUID proof=ready(c);
        String fault="sched_replace_"+c.job().toString().replace("-","");
        jdbc.execute("CREATE FUNCTION crm."+fault+"() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.job_id='"
            +c.job()+"'::uuid AND NEW.status='COMPLETED' THEN RAISE EXCEPTION 'SCHED_REPLACEMENT_FAULT'; END IF; RETURN NEW; END; $$");
        jdbc.execute("CREATE TRIGGER "+fault+" BEFORE UPDATE ON crm.int_analytics_job_run FOR EACH ROW EXECUTE FUNCTION crm."+fault+"()");
        try{
            assertThatThrownBy(()->coverage.activateScheduled(c,proof,jobs)).hasStackTraceContaining("SCHED_REPLACEMENT_FAULT");
            assertThat(l1.lifecycle(t,previous)).isEqualTo(new L1ProjectionService.Lifecycle("ACTIVE",1));
            assertThat(l1.lifecycle(t,c.generation())).isEqualTo(new L1ProjectionService.Lifecycle("BUILDING",0));
            assertThat(jdbc.queryForObject("SELECT generation_id FROM crm.int_active_generation WHERE tenant_id=? AND projection_code='L3'",UUID.class,t))
                .isEqualTo(previous);
            assertThat(jdbc.queryForObject("SELECT dim_proof_id FROM crm.int_active_generation WHERE tenant_id=? AND projection_code='L3'",UUID.class,t))
                .isEqualTo(prior.activeProof());
            assertThat(coverage.status(t,previous,prior.activeProof())).isEqualTo(MultidimensionalCoverageService.Status.CURRENT);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_dim_coverage_proof WHERE tenant_id=? AND generation_id=? AND lifecycle_revision=1",Integer.class,t,c.generation())).isZero();
        }finally{
            jdbc.execute("DROP TRIGGER "+fault+" ON crm.int_analytics_job_run");
            jdbc.execute("DROP FUNCTION crm."+fault+"()");
        }
        var replaced=coverage.activateScheduled(c,proof,jobs);
        assertThat(l1.lifecycle(t,previous)).isEqualTo(new L1ProjectionService.Lifecycle("RETIRED",2));
        assertThat(l1.lifecycle(t,replaced.generation())).isEqualTo(new L1ProjectionService.Lifecycle("ACTIVE",1));
        assertThat(jdbc.queryForObject("SELECT generation_id FROM crm.int_active_generation WHERE tenant_id=? AND projection_code='L3'",UUID.class,t))
            .isEqualTo(c.generation());
        assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=?",String.class,t)).isEqualTo("COMPLETED");
    }

    @Test void schedulerRemovedPilotDoesNotStrandExpiredSlotPg() throws Exception {
        UUID removed=activeTenant(),remaining=activeTenant();
        enqueue(removed,"NIGHT",0,1);enqueue(remaining,"NIGHT",0,1);
        LocalDate from=LocalDate.of(2026,11,1);
        var old=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(removed,from),1,1).orElseThrow();
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while(Boolean.TRUE.equals(jdbc.queryForObject("SELECT lease_until>clock_timestamp() FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",Boolean.class,removed,old.job()))){
            if(System.nanoTime()>deadline)throw new AssertionError("lease did not expire");
            Thread.sleep(25);
        }
        var remainingScope=java.util.Map.of(remaining,from);
        UUID worker=UUID.randomUUID();
        assertThat(jobs.claimNext(worker,remainingScope,1,30)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=?",String.class,removed)).isEqualTo("BLOCKED");
        assertThat(jdbc.queryForObject("SELECT attempt_token FROM crm.int_analytics_job_run WHERE tenant_id=?",Long.class,removed)).isEqualTo(old.token()+1);
        assertThat(jobs.renew(old,30)).isEmpty();
        assertThat(jobs.yieldProgress(old)).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_projection_generation WHERE tenant_id=?",Integer.class,removed)).isZero();
        var next=jobs.claimNext(worker,remainingScope,1,30).orElseThrow();
        assertThat(next.tenant()).isEqualTo(remaining);
        assertThat(next.slot()).isEqualTo(old.slot());
        assertThat(jobs.yieldProgress(next)).isTrue();
    }


    private record OwnerFacts(UUID tenant,UUID warehouse,UUID sku,String slug,UUID offer,
                              kz.rm.iam.VerifiedActor staff) {}

    // Same actual owner commands and signed actor/email fixtures as BUS-MVP.
    // No direct mutation of SALES, INVENTORY, facts, receipts or projection rows.
    private OwnerFacts ownerFacts() throws Exception {return ownerFacts("Etc/UTC");}
    private OwnerFacts ownerFacts(String zone) throws Exception {return ownerFacts(zone,true);}
    private OwnerFacts ownerFacts(String zone,boolean createOrders) throws Exception {
        try(var issuer=new kz.rm.iam.JourneySignedActorFixture()){
            UUID ownerId=users.saveAndFlush(new kz.rm.iam.UserAccountEntity(UUID.randomUUID(),
                "night-owner-"+UUID.randomUUID(),"Owner")).getId();
            UUID staffId=users.saveAndFlush(new kz.rm.iam.UserAccountEntity(UUID.randomUUID(),
                "night-staff-"+UUID.randomUUID(),"Staff")).getId();
            var owner=issuer.resolve(jdbc,users,ownerId);
            var staff=issuer.resolve(jdbc,users,staffId);
            kz.rm.iam.VerifiedBuyerEmailFixture.registerAndVerify(
                context.getBean(kz.rm.iam.EmailIdentityService.class),
                context.getBean(kz.rm.iam.EmailIdentityCrypto.class),jdbc,owner,
                "night-owner-"+UUID.randomUUID()+"@example.kz");
            UUID t=UUID.randomUUID();
            var onboarding=context.getBean(kz.rm.iam.SelfServiceTenantOnboardingService.class);
            assertThat(onboarding.createFirstTenant(owner,t,"Scheduler recovery LLP","Scheduler recovery","KZ").tenantId()).isEqualTo(t);
            onboarding.selectTenant(owner,t);
            var enrollment=context.getBean(kz.rm.iam.TenantMemberEnrollmentService.class);
            enrollment.invite(owner,t,staffId);enrollment.accept(staff,t);
            var roles=context.getBean(kz.rm.iam.VerifiedTenantRoleCommands.class);
            var role=roles.createRole(owner,t,"SCH_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(java.util.Locale.ROOT),
                "Scheduler owner facts fixture");
            for(String permission:java.util.List.of("ORGANIZATION_LOCATION_WRITE","ORGANIZATION_LOCATION_READ","CATALOG_WRITE",
                    "CATALOG_PRICE_MANAGE","CATALOG_PUBLISH","STOREFRONT_OFFER_MANAGE",
                    "STOREFRONT_OFFER_PUBLISH","INVENTORY_RECEIVE","INVENTORY_STOCK_READ",
                    "SALES_ORDER_CONFIRM","INVENTORY_RESERVE","SALES_ORDER_FULFILL",
                    "INVENTORY_FULFILL","SALES_ORDER_READ","SALES_ORDER_CANCEL","INVENTORY_RELEASE","REPORT_GENERATE"))
                roles.grant(owner,t,role.id(),kz.rm.iam.DomainPermission.valueOf(permission));
            roles.assign(owner,t,staffId,role.id());roles.enable(owner,t);
            context.getBean(kz.rm.organization.TenantCurrencyPolicyService.class).initialize(owner,t);
            context.getBean(kz.rm.security.kms.TenantKeyService.class).provision(t);
            String kato=jdbc.queryForObject("""
                SELECT code FROM public.ref_kato_territory
                WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
                """,String.class);
            var warehouse=context.getBean(kz.rm.organization.AuthenticatedOrganizationLocations.class)
                .create(staff,t,kz.rm.organization.OrganizationLocationEntity.Type.WAREHOUSE,"Night stock",kato,"Night warehouse");
            context.getBean(kz.rm.iam.WarehouseStaffScopeService.class).assign(owner,t,warehouse.id(),staffId);
            var catalog=context.getBean(kz.rm.catalog.CatalogItemService.class);
            var draft=catalog.createDraft(staff,t,"SCH-"+UUID.randomUUID(),kz.rm.catalog.CatalogItem.Kind.PRODUCT,"ru","Night product",null);
            var priced=catalog.addPriceRevision(staff,t,draft.id(),new java.math.BigDecimal("50.0000"),"KZT",
                java.time.Instant.now().minusSeconds(100),draft.rowVersion());
            var sku=catalog.publish(staff,t,priced.id(),priced.rowVersion());
            var stores=context.getBean(kz.rm.storefront.StorefrontManagementService.class);
            var storeDraft=stores.createDraft(staff,t,"night-"+UUID.randomUUID());
            var store=stores.publish(staff,t,storeDraft.id(),storeDraft.rowVersion());
            var offers=context.getBean(kz.rm.storefront.StorefrontOfferService.class);
            var offerDraft=offers.createDraft(staff,t,sku.id(),"Night product",new java.math.BigDecimal("75.0000"),"KZT");
            var offer=offers.publish(staff,t,offerDraft.id(),offerDraft.rowVersion());
            context.getBean(kz.rm.inventory.AuthenticatedInventoryCommands.class).receive(staff,t,warehouse.id(),sku.id(),
                "night-receipt-"+UUID.randomUUID(),new java.math.BigDecimal("10"));
            if(!createOrders){
                context.getBean(CalendarPolicyService.class).append(owner,t,zone,0);
                return new OwnerFacts(t,warehouse.id(),sku.id(),store.slug(),offer.id(),staff);
            }
            var checkout=context.getBean(kz.rm.autoorder.AutoOrderService.class);
            var sales=context.getBean(kz.rm.sales.AuthenticatedSalesCommands.class);
            UUID first=checkout.checkout(store.slug(),"night-buyer-"+UUID.randomUUID()+"@example.kz",
                "night-order-"+UUID.randomUUID(),java.util.List.of(new kz.rm.autoorder.AutoOrderService.Line(offer.id(),3))).order().orderId();
            assertThat(sales.confirm(staff,t,first,warehouse.id()).status()).isEqualTo("CONFIRMED");
            assertThat(sales.fulfill(staff,t,first).status()).isEqualTo("COMPLETED");
            UUID second=checkout.checkout(store.slug(),"night-buyer-"+UUID.randomUUID()+"@example.kz",
                "night-cancel-"+UUID.randomUUID(),java.util.List.of(new kz.rm.autoorder.AutoOrderService.Line(offer.id(),2))).order().orderId();
            assertThat(sales.confirm(staff,t,second,warehouse.id()).status()).isEqualTo("CONFIRMED");
            assertThat(sales.cancel(staff,t,second).status()).isEqualTo("CANCELLED");
            context.getBean(CalendarPolicyService.class).append(owner,t,zone,0);
            kz.rm.iam.IntelligenceSourceOracle.assertTenantFacts(jdbc,t,warehouse.id(),sku.id(),
                2,"375",2,1,1,"10","3","7");
            return new OwnerFacts(t,warehouse.id(),sku.id(),store.slug(),offer.id(),staff);
        }
    }

    @Test void schedulerRealOwnerFactsResumeAfterCrashPg() throws Exception {
        String zone=currentIntradayZone();
        var f=ownerFacts(zone);UUID t=f.tenant();
        var tz=java.time.ZoneId.of(zone);
        LocalDate day=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).atZoneSameInstant(tz).toLocalDate();
        IntradayResultStore.Stored intraday;
        try(var issuer=new kz.rm.iam.JourneySignedActorFixture()){
            UUID account=serviceMember(t,issuer);
            var actor=issuer.resolveService(jdbc,users,account,kz.rm.iam.JourneySignedActorFixture.ServiceToken.VALID);
            var scope=new IntradayResultStore.Scope(t,account,1,day,7);
            UUID job=intradayStore.plan(scope).orElseThrow();
            var claim=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(),java.util.Set.of(t),1,300).orElseThrow();
            assertThat(claim.job()).isEqualTo(job);
            assertThat(intradayStore.execute(claim,scope,actor)).isEqualTo(AnalyticalJobService.RunResult.COMPLETED);
            intraday=intradayStore.completed(claim,scope,actor).orElseThrow();
        }
        assertThat(intraday.value()).isEqualTo(2L);
        assertThat(intraday.quality()).isEqualTo("PARTIAL");
        // This tenant has no further business writes. Assert the entire day
        // contains exactly the orders visible at the persisted intraday cutoff.
        var bounds=new Object[]{t,day.atStartOfDay(tz).toOffsetDateTime(),day.plusDays(1).atStartOfDay(tz).toOffsetDateTime()};
        Long oracle=jdbc.queryForObject("""
            SELECT count(DISTINCT order_id) FROM crm.sales_order_status_event
            WHERE tenant_id=? AND event_type='PLACED' AND occurred_at>=? AND occurred_at<?
            """,Long.class,bounds);
        assertThat(oracle).isEqualTo(intraday.value());
        long facts=jdbc.queryForObject("SELECT count(*) FROM crm.int_canonical_fact WHERE tenant_id=?",Long.class,t);
        assertThat(facts).isGreaterThan(2);
        var now=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant();
        LocalDate first=jdbc.queryForObject("SELECT min(occurred_at) FROM crm.int_canonical_fact WHERE tenant_id=?",
            OffsetDateTime.class,t).atZoneSameInstant(tz).toLocalDate();
        LocalDate last=jdbc.queryForObject("SELECT max(occurred_at) FROM crm.int_canonical_fact WHERE tenant_id=?",
            OffsetDateTime.class,t).atZoneSameInstant(tz).toLocalDate();
        LocalDate from=first.minusDays(6),until=last.plusDays(1);
        // Test-only explicit job scope includes the day of freshly generated
        // service facts; this is NOT evidence of automatic closed-day planning.
        var slot=now.minusSeconds(1);
        var spec=new AnalyticalJobRepository.NightSpec(t,UUID.randomUUID(),UUID.randomUUID(),slot,slot,
            until.minusDays(1),1,zone,from,until,null);
        assertThat(jobs.enqueueNight(spec).outcome()).isEqualTo(AnalyticalJobRepository.Outcome.INSERTED);
        var pilot=java.util.Map.of(t,from);
        var abandoned=jobs.claimNext(UUID.randomUUID(),pilot,1,1).orElseThrow();
        var req=new GenerationRebuildService.Request(t,abandoned.generation(),1,from,until);
        var firstStep=rebuild.step(req,1,2);
        assertThat(firstStep.state()).isEqualTo(GenerationRebuildService.State.REPLAY_PENDING);
        var receipts=jdbc.queryForList("""
            SELECT consumer_code,owner_module,source_kind,source_id,digest FROM crm.int_fact_consumer_receipt
            WHERE tenant_id=? ORDER BY consumer_code,owner_module,source_kind,source_id
            """,t);
        assertThat(receipts).hasSize(2);
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while(Boolean.TRUE.equals(jdbc.queryForObject("SELECT lease_until>clock_timestamp() FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",
                Boolean.class,t,abandoned.job()))){
            if(System.nanoTime()>deadline)throw new AssertionError("lease did not expire");
            Thread.sleep(25);
        }
        var resumed=jobs.claimNext(UUID.randomUUID(),pilot,1,300).orElseThrow();
        assertThat(resumed.job()).isEqualTo(abandoned.job());
        assertThat(resumed.generation()).isEqualTo(abandoned.generation());
        assertThat(resumed.token()).isEqualTo(abandoned.token()+1);
        var limits=new AnalyticalJobService.Limits(1,300,1,2);
        assertThat(jobService.runNight(abandoned,limits)).isEqualTo(AnalyticalJobService.RunResult.LEASE_LOST);
        assertThat(jdbc.queryForList("""
            SELECT consumer_code,owner_module,source_kind,source_id,digest FROM crm.int_fact_consumer_receipt
            WHERE tenant_id=? ORDER BY consumer_code,owner_module,source_kind,source_id
            """,t)).isEqualTo(receipts);
        var outcome=jobService.runNight(resumed,limits);
        for(int i=0;i<40&&outcome==AnalyticalJobService.RunResult.YIELDED;i++){
            jdbc.update("UPDATE crm.int_analytics_job_run SET next_attempt_at=clock_timestamp() WHERE tenant_id=? AND status='PENDING'",t);
            outcome=jobService.runNext(UUID.randomUUID(),pilot,limits);
        }
        assertThat(outcome).isEqualTo(AnalyticalJobService.RunResult.COMPLETED);
        UUID gen=resumed.generation();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_projection_generation WHERE tenant_id=?",Integer.class,t)).isEqualTo(1);
        var finalReceipts=jdbc.queryForList("""
            SELECT consumer_code,owner_module,source_kind,source_id,digest FROM crm.int_fact_consumer_receipt
            WHERE tenant_id=? ORDER BY consumer_code,owner_module,source_kind,source_id
            """,t);
        assertThat(finalReceipts).containsAll(receipts);
        assertThat(finalReceipts).hasSize(Math.toIntExact(2*facts));
        var delivery=context.getBean(CanonicalFactDeliveryService.class);
        String l2Code=jdbc.queryForObject("SELECT consumer_code FROM crm.int_l2_consumer WHERE tenant_id=? AND generation_id=?",String.class,t,gen);
        assertThat(delivery.consumerCoverage(t,"l1:"+gen).caughtUp()).isTrue();
        assertThat(delivery.consumerCoverage(t,l2Code).caughtUp()).isTrue();
        var totals=new java.util.EnumMap<MetricRegistry.Code,java.math.BigDecimal>(MetricRegistry.Code.class);
        for(LocalDate d=from;d.isBefore(until);d=d.plusDays(1))
            for(var b:l1.buckets(t,gen,d))totals.merge(b.metric(),b.amount(),java.math.BigDecimal::add);
        var expected=java.util.Map.of(MetricRegistry.Code.PLACED_ORDERS,"2",MetricRegistry.Code.BOOKED_ORDER_AMOUNT,"375",
            MetricRegistry.Code.CONFIRMED_ORDERS,"2",MetricRegistry.Code.FULFILLED_ORDERS,"1",MetricRegistry.Code.CANCELLED_ORDERS,"1",
            MetricRegistry.Code.STOCK_IN_QTY,"10",MetricRegistry.Code.STOCK_OUT_QTY,"3");
        for(var entry:expected.entrySet())assertThat(totals.get(entry.getKey())).as(entry.getKey().name()).isEqualByComparingTo(entry.getValue());
        assertThat(jdbc.queryForObject("SELECT sum(amount) FROM crm.int_l2_contribution WHERE tenant_id=? AND generation_id=? AND stream_code='BOOKED'",
            java.math.BigDecimal.class,t,gen)).isEqualByComparingTo("375");
        assertThat(jdbc.queryForObject("""
            SELECT sum(amount) FROM crm.int_l3_cell WHERE tenant_id=? AND generation_id=? AND period_code='D' AND stream_code='BOOKED'
            """,java.math.BigDecimal.class,t,gen)).isEqualByComparingTo("375");
        assertThat(jdbc.queryForObject("""
            SELECT count(DISTINCT o.order_id) FROM crm.int_l3_cell_order o
              JOIN crm.int_l3_cell x USING(tenant_id,generation_id,period_code,from_day,cell_id)
            WHERE o.tenant_id=? AND o.generation_id=? AND o.period_code='D' AND x.stream_code='BOOKED'
            """,Long.class,t,gen)).isEqualTo(2L);
        UUID activeProof=jdbc.queryForObject("SELECT dim_proof_id FROM crm.int_active_generation WHERE tenant_id=? AND generation_id=? AND projection_code='L3'",UUID.class,t,gen);
        assertThat(coverage.status(t,gen,activeProof)).isEqualTo(MultidimensionalCoverageService.Status.CURRENT);
        // Compare exactly one civil day, and reject a changed source revision.
        assertThat(jdbc.queryForObject("""
            SELECT source_revision FROM crm.int_dim_coverage_proof
            WHERE tenant_id=? AND generation_id=? AND proof_id=?
            """,Long.class,t,gen,activeProof)).isEqualTo(intraday.revision());
        assertThat(jdbc.queryForObject("""
            SELECT count(DISTINCT o.order_id) FROM crm.int_l3_cell_order o
            JOIN crm.int_l3_cell x USING(tenant_id,generation_id,period_code,from_day,cell_id)
            WHERE o.tenant_id=? AND o.generation_id=? AND o.period_code='D'
              AND o.from_day=? AND x.stream_code='BOOKED'
            """,Long.class,t,gen,day)).isEqualTo(oracle);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.sales_order_status_event
            WHERE tenant_id=? AND event_type='PLACED' AND occurred_at>=? AND occurred_at<?
            """,Long.class,t,intraday.cutoff().atOffset(java.time.ZoneOffset.UTC),
            day.plusDays(1).atStartOfDay(tz).toOffsetDateTime())).isZero();

        kz.rm.iam.IntelligenceSourceOracle.assertTenantFacts(jdbc,t,f.warehouse(),f.sku(),2,"375",2,1,1,"10","3","7");
        verifyQualifiedReadBoundary(f, day);
        assertThat(jobService.runNext(UUID.randomUUID(),pilot,limits)).isEqualTo(AnalyticalJobService.RunResult.NO_WORK);
    }

    @Test void schedulerUntrustedRoleCannotAccessRegistryPg(){
        var tx=new org.springframework.transaction.support.TransactionTemplate(
            context.getBean(org.springframework.transaction.PlatformTransactionManager.class));
        // Test-only NOLOGIN roles; all creation/grants are rolled back.
        // This is negative evidence, not an approved production scheduler role.
        for(String statement:java.util.List.of(
            "SELECT count(*) FROM crm.int_analytics_job_run",
            "UPDATE crm.int_analytics_job_run SET status='COMPLETED' WHERE false",
            "INSERT INTO crm.int_analytics_job_run(tenant_id) VALUES (NULL)",
            "DELETE FROM crm.int_analytics_job_run WHERE false",
            "TRUNCATE crm.int_analytics_job_run")){
            String role="rm_sch_denied_"+UUID.randomUUID().toString().replace("-","");
            assertThatThrownBy(()->tx.executeWithoutResult(status->{
                jdbc.execute("CREATE ROLE "+role+" NOLOGIN");
                jdbc.execute("GRANT USAGE ON SCHEMA crm TO "+role);
                jdbc.execute("SET LOCAL ROLE "+role);
                for(String privilege:java.util.List.of("SELECT","INSERT","UPDATE","DELETE","TRUNCATE"))
                    assertThat(jdbc.queryForObject("SELECT has_table_privilege(current_user,'crm.int_analytics_job_run',?)",
                        Boolean.class,privilege)).isFalse();
                jdbc.execute(statement);
            })).isInstanceOf(org.springframework.dao.DataAccessException.class).hasStackTraceContaining("permission denied");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname=?",Integer.class,role)).isZero();
        }
    }

    @Test void abcXyzClosedWindowWithLiveOwnerFactsDoesNotInventHistoricalZeroPg() throws Exception {
        var source=ownerFacts("Etc/UTC");
        var other=ownerFacts("Etc/UTC",false);
        LocalDate end=LocalDate.now(java.time.ZoneOffset.UTC)
            .with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        var service=context.getBean(AuthorizedAbcXyzService.class);
        var result=service.read(source.staff(),source.tenant(),source.warehouse(),"KZT",end);
        // Actual checkout, confirm, fulfillment and cancellation took place after
        // this closed window. SQL owner-source population must be empty.
        Long observed=jdbc.queryForObject("""
            SELECT count(*) FROM crm.int_l2_expected_source
            WHERE tenant_id=? AND warehouse_id=? AND currency='KZT' AND stream_code='FULFILLED'
              AND item_kind='PRODUCT' AND event_at>=? AND event_at<?
            """,Long.class,source.tenant(),source.warehouse(),
                java.sql.Timestamp.from(result.fromInclusive()),java.sql.Timestamp.from(result.toExclusive()));
        assertThat(observed).isZero();
        assertFulfillmentOwnerParity(source,result.fromInclusive(),result.toExclusive(),0,null,null);
        // A genuinely populated source slice: live operations are not moved
        // into the closed window and the cancelled order must not contribute.
        var liveFrom=result.toExclusive();
        var liveUntil=java.time.Instant.now().plusSeconds(86400);
        assertFulfillmentOwnerParity(source,liveFrom,liveUntil,1,"225","3");
        assertFulfillmentOwnerParity(other,liveFrom,liveUntil,0,null,null);
        assertThat(result.quality()).isEqualTo(DataQuality.MISSING);
        assertThat(result.items()).isEmpty();assertThat(result.matrix()).isEmpty();
        assertThatThrownBy(()->service.read(source.staff(),other.tenant(),other.warehouse(),"KZT",end))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->service.read(source.staff(),source.tenant(),other.warehouse(),"KZT",end))
            .isInstanceOf(SecurityException.class);
        byte[] bytes=context.getBean(ReportTemplateOwnerBindings.class)
            .abcXyz(source.staff(),source.tenant(),source.warehouse(),"KZT",end);
        try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bytes))){
            assertThat(book.getSheet("ObservedEvidence").getLastRowNum()).isZero();
            assertThat(book.getSheet("Dashboard").getRow(2).getCell(0).getStringCellValue()).contains("MISSING");
        }
    }

    /**
     * Independent owner-table FULFILLED oracle. Compare exact movement identity,
     * business timestamp, SKU, line currency, amount and quantity, not merely
     * aggregates. Parity is necessary but never proves historical continuity.
     */
    private void assertFulfillmentOwnerParity(OwnerFacts source,java.time.Instant from,java.time.Instant until,
                                              long expectedRows,String expectedAmount,String expectedUnits){
        var tx=new org.springframework.transaction.support.TransactionTemplate(
            context.getBean(org.springframework.transaction.PlatformTransactionManager.class));
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        tx.setReadOnly(true);
        tx.executeWithoutResult(status->{
            var oracle=jdbc.queryForMap("""
                WITH scope AS (SELECT CAST(? AS uuid) tenant,CAST(? AS uuid) warehouse,
                    CAST(? AS timestamptz) lo,CAST(? AS timestamptz) hi),
                owner_rows AS (
                    SELECT m.id movement_id,l.id line_id,l.order_id,m.item_id sku_id,
                           e.occurred_at event_at,trim(l.currency)::varchar currency,
                           abs(m.delta_quantity)*l.unit_price_snapshot amount,
                           -m.delta_quantity units
                    FROM crm.inv_stock_movement m
                    JOIN crm.inv_stock_reservation r ON r.tenant_id=m.tenant_id AND r.id=m.reservation_id
                        AND r.location_id=m.location_id AND r.item_id=m.item_id
                    JOIN crm.sales_order_line l ON l.tenant_id=r.tenant_id AND l.id=r.order_line_id
                        AND l.order_id=r.order_id
                    JOIN crm.sales_order_status_event e ON e.tenant_id=l.tenant_id AND e.order_id=l.order_id
                        AND e.event_type='COMPLETED'
                    JOIN crm.int_sales_line_dimension d ON d.tenant_id=l.tenant_id AND d.line_id=l.id
                    CROSS JOIN scope p
                    WHERE m.tenant_id=p.tenant AND m.location_id=p.warehouse
                        AND m.movement_kind='FULFILLMENT' AND d.item_kind='PRODUCT' AND trim(l.currency)='KZT'
                        AND e.occurred_at>=p.lo AND e.occurred_at<p.hi
                        AND NOT EXISTS (SELECT 1 FROM crm.sales_order_status_event duplicate
                            WHERE duplicate.tenant_id=e.tenant_id AND duplicate.order_id=e.order_id
                              AND duplicate.event_type='COMPLETED' AND duplicate.id<>e.id)
                ), source_rows AS (
                    SELECT s.movement_id,s.line_id,s.order_id,s.sku_id,s.event_at,trim(s.currency)::varchar,
                           s.amount,s.product_order_units
                    FROM crm.int_l2_expected_source s CROSS JOIN scope p
                    WHERE s.tenant_id=p.tenant AND s.warehouse_id=p.warehouse AND s.currency='KZT'
                        AND s.stream_code='FULFILLED' AND s.item_kind='PRODUCT'
                        AND s.event_at>=p.lo AND s.event_at<p.hi
                ), differences AS (
                    (SELECT * FROM owner_rows EXCEPT ALL SELECT * FROM source_rows)
                    UNION ALL
                    (SELECT * FROM source_rows EXCEPT ALL SELECT * FROM owner_rows)
                )
                SELECT (SELECT count(*) FROM differences) mismatches,
                       count(*) observed,sum(amount) amount,sum(units) units
                FROM owner_rows
                """,source.tenant(),source.warehouse(),java.sql.Timestamp.from(from),java.sql.Timestamp.from(until));
            assertThat(((Number)oracle.get("mismatches")).longValue()).isZero();
            assertThat(((Number)oracle.get("observed")).longValue()).isEqualTo(expectedRows);
            if(expectedAmount==null)assertThat(oracle.get("amount")).isNull();
            else assertThat((BigDecimal)oracle.get("amount")).isEqualByComparingTo(expectedAmount);
            if(expectedUnits==null)assertThat(oracle.get("units")).isNull();
            else assertThat((BigDecimal)oracle.get("units")).isEqualByComparingTo(expectedUnits);
        });
    }

    @Test void virtualEnterpriseReplaysTwoClosedMonthsFromHistoricalOwnerFactsPg() throws Exception {
        var source = ownerFacts("Etc/UTC");
        UUID tenant = source.tenant();
        UUID template = jdbc.queryForObject("""
                SELECT id FROM crm.sales_order WHERE tenant_id = ? ORDER BY created_at, id LIMIT 1
                """, UUID.class, tenant);
        LocalDate currentMonth = LocalDate.now(java.time.ZoneOffset.UTC).withDayOfMonth(1);
        LocalDate firstMonth = currentMonth.minusMonths(2);
        LocalDate secondMonth = currentMonth.minusMonths(1);
        var transactionManager = context.getBean(org.springframework.transaction.PlatformTransactionManager.class);
        var history = new SalesReportMaterializationEvidence(context, jdbc, transactionManager);

        // Seed legacy owner records with their own historical dates. The fixture appends canonical
        // facts through the production appender. Live sale timestamps are preserved.
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            history.historicalOrder(tenant, template, firstMonth.plusDays(2), "KZT", "40", "60");
            history.historicalOrder(tenant, template, firstMonth.plusDays(3), "KZT", "200");
            history.historicalOrder(tenant, template, secondMonth.plusDays(5), "KZT", "150");
        });

        UUID generation = UUID.randomUUID();
        var request = new GenerationRebuildService.Request(tenant, generation, 1, firstMonth, currentMonth);
        GenerationRebuildService.Progress progress = null;
        for (int i = 0; i < 100; i++) {
            progress = rebuild.step(request, 500, 8);
            if (progress.state() == GenerationRebuildService.State.READY) break;
            assertThat(progress.state()).as("historical replay %s", progress.reason())
                    .isIn(GenerationRebuildService.State.REPLAY_PENDING, GenerationRebuildService.State.ROLLUP_PENDING);
        }
        assertThat(progress).isNotNull();
        assertThat(progress.state()).isEqualTo(GenerationRebuildService.State.READY);
        assertThat(coverage.status(tenant, generation, progress.proof()))
                .isEqualTo(MultidimensionalCoverageService.Status.CURRENT);
        assertHistoricalMonth(tenant, generation, firstMonth, "300", 2);
        assertHistoricalMonth(tenant, generation, secondMonth, "150", 1);
        assertThat(l1.buckets(tenant, generation, firstMonth)).isEmpty();
        assertThat(rebuild.step(request, 500, 8).proof()).isEqualTo(progress.proof());
    }

    private void assertHistoricalMonth(UUID tenant, UUID generation, LocalDate month,
                                       String expectedAmount, int expectedOrders) {
        LocalDate until = month.plusMonths(1);
        BigDecimal booked = month.datesUntil(until).flatMap(day -> l1.buckets(tenant, generation, day).stream())
                .filter(bucket -> bucket.metric() == MetricRegistry.Code.BOOKED_ORDER_AMOUNT)
                .map(L1ProjectionService.Bucket::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(booked).isEqualByComparingTo(expectedAmount);
        assertThat(jdbc.queryForObject("""
                SELECT SUM(amount) FROM crm.int_l2_contribution
                WHERE tenant_id = ? AND generation_id = ? AND stream_code = 'BOOKED'
                  AND local_day >= ? AND local_day < ?
                """, BigDecimal.class, tenant, generation, month, until)).isEqualByComparingTo(expectedAmount);
        assertThat(jdbc.queryForObject("""
                SELECT SUM(amount) FROM crm.int_l3_cell
                WHERE tenant_id = ? AND generation_id = ? AND stream_code = 'BOOKED'
                  AND period_code = 'M' AND from_day = ?
                """, BigDecimal.class, tenant, generation, month)).isEqualByComparingTo(expectedAmount);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(DISTINCT o.order_id) FROM crm.int_l3_cell_order o
                JOIN crm.int_l3_cell x USING (tenant_id, generation_id, period_code, from_day, cell_id)
                WHERE o.tenant_id = ? AND o.generation_id = ? AND x.stream_code = 'BOOKED'
                  AND x.period_code = 'M' AND x.from_day = ?
                """, Integer.class, tenant, generation, month)).isEqualTo(expectedOrders);
    }

    private void verifyQualifiedReadBoundary(OwnerFacts source, LocalDate day) throws Exception {
        var reader = context.getBean(AuthorizedAnalyticalReadService.class);
        var days = List.of(day.minusDays(1), day);
        var query = new AuthorizedAnalyticalReadService.Query(AuthorizedAnalyticalReadService.Metric.BOOKED_AMOUNT,
                1, PeriodResolver.Code.D, day, null, null, null, List.of(), "KZT");
        var results = reader.readWindow(source.staff(), source.tenant(), query, days);
        var historical = results.getFirst();
        assertThat(historical.quality()).isEqualTo(DataQuality.MISSING);
        assertThat(historical.value()).isNull();
        var current = results.getLast();
        assertThat(current.route()).isEqualTo(AuthorizedAnalyticalReadService.Route.L0);
        assertThat(current.reason()).isEqualTo("OPEN_PERIOD");
        assertThat(current.value()).isEqualByComparingTo("375");
        assertThat(current.quality()).isEqualTo(DataQuality.PARTIAL);
        assertThat(historical.period().endExclusive()).isEqualTo(current.period().startInclusive());

        var conclusion = context.getBean(BusinessConclusionService.class).concludePattern(
                source.staff(), source.tenant(), query, days, 1, BigDecimal.ONE, new BigDecimal("0.05"),
                1, BigDecimal.valueOf(3), new BigDecimal("0.5"));
        assertThat(conclusion.evidence().getFirst().points()).extracting(AuthorizedAnalyticalReadService.Result::quality)
                .containsExactly(DataQuality.MISSING, DataQuality.PARTIAL);
        assertThat(conclusion.findings()).allMatch(finding -> finding.disposition()
                == BusinessConclusionService.Disposition.ABSTAINED);
        assertThat(conclusion.decisionEligibility()).isEqualTo(BusinessConclusionService.DecisionEligibility.BLOCKED);

        byte[] gated = context.getBean(ReportTemplateOwnerBindings.class).gated(source.staff(), source.tenant(), "RM-R08");
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(gated))) {
            assertThat(workbook.getSheet("Dashboard").getRow(2).getCell(0).getStringCellValue())
                    .contains("MISSING / HOLD");
            var metadata = workbook.getSheet("Metadata");
            assertThat(metadata).anySatisfy(row -> {
                assertThat(row.getCell(0).getStringCellValue()).isEqualTo("Limits");
                assertThat(row.getCell(1).getStringCellValue()).contains("METHOD_GATED: W3 ABC/XYZ");
            });
        }
    }

    @Test void schedulerShutdownReleasesClaimBeforeStartingStepPg() throws Exception {
        var service=org.mockito.Mockito.mock(AnalyticalJobService.class);
        UUID tenant=UUID.randomUUID();
        var from=LocalDate.of(2026,11,1);
        var fake=new AnalyticalJobRepository.Claim(tenant,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),1,1,
            java.time.Instant.now().plusSeconds(300),1,from,from.plusDays(7),null);
        var entered=new java.util.concurrent.CountDownLatch(1);
        var finish=new java.util.concurrent.CountDownLatch(1);
        org.mockito.Mockito.when(service.planNight(tenant,from)).thenReturn(new AnalyticalJobRepository.Plan(
            AnalyticalJobRepository.PlanState.EXISTING,fake.job(),fake.generation()));
        org.mockito.Mockito.when(service.claimNext(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyMap(),
            org.mockito.ArgumentMatchers.any())).thenAnswer(inv->{
                entered.countDown();
                if(!finish.await(5,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("claim gate timeout");
                return java.util.Optional.of(fake);
            });
        var scheduler=new AnalyticalLifecycleScheduler(service,tenant+"="+from,true,1,300,100,16);
        var stopper=new Thread(scheduler::stop,"test-scheduler-stop");
        try{
            scheduler.tick();
            assertThat(entered.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            stopper.start();
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while(stopper.getState()!=Thread.State.BLOCKED){
                if(System.nanoTime()>deadline)throw new AssertionError("shutdown did not wait for admitted claim");
                Thread.sleep(10);
            }
            finish.countDown();
            stopper.join(5000);
            assertThat(stopper.isAlive()).isFalse();
            org.mockito.Mockito.verify(service).releaseUnstarted(fake);
            org.mockito.Mockito.verify(service,org.mockito.Mockito.never()).runNight(
                org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any());
            scheduler.tick();
            org.mockito.Mockito.verify(service,org.mockito.Mockito.times(1)).claimNext(
                org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyMap(),org.mockito.ArgumentMatchers.any());
        }finally{
            finish.countDown();scheduler.stop();stopper.join(5000);
        }
    }


    @Autowired IntradayResultStore intradayStore;

    private String currentIntradayZone(){
        var now=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant();
        for(String zone:java.util.List.of("Etc/UTC","Asia/Kathmandu","Asia/Almaty","Pacific/Kiritimati","America/Los_Angeles")){
            var due=AnalyticalJobService.latestIntraday(now,new PeriodResolver.Policy(java.time.ZoneId.of(zone),1));
            if(due.isPresent()&&due.get().deadline().isAfter(now.plusSeconds(600)))return zone;
        }
        throw new AssertionError("No safe fixture slot");
    }
    private UUID serviceMember(UUID tenant,kz.rm.iam.JourneySignedActorFixture issuer) {
        UUID account=users.saveAndFlush(new kz.rm.iam.UserAccountEntity(UUID.randomUUID(),
            "scheduler-service-"+UUID.randomUUID(),"Test service")).getId();
        UUID ownerId=jdbc.queryForObject("""
            SELECT m.user_id FROM public.iam_org_membership m JOIN public.iam_workspace w ON w.organization_id=m.organization_id
            WHERE w.id=? AND m.role='OWNER' AND m.status='ACTIVE'
            """,UUID.class,tenant);
        var owner=issuer.resolve(jdbc,users,ownerId);
        var humanFixture=issuer.resolve(jdbc,users,account);
        var members=context.getBean(kz.rm.iam.TenantMemberEnrollmentService.class);
        members.invite(owner,tenant,account);members.accept(humanFixture,tenant);
        var roles=context.getBean(kz.rm.iam.VerifiedTenantRoleCommands.class);
        var role=roles.createRole(owner,tenant,"INT_SERVICE_"+UUID.randomUUID().toString().substring(0,8).toUpperCase(java.util.Locale.ROOT),
            "Intraday qualification");
        roles.grant(owner,tenant,role.id(),kz.rm.iam.DomainPermission.SALES_ORDER_READ);
        roles.assign(owner,tenant,account,role.id());
        // Controlled test fixture only. No production provisioning or credentials.
        jdbc.update("UPDATE public.iam_user_account SET principal_kind='SERVICE' WHERE id=?",account);
        return account;
    }

    @Test void schedulerIntradayCalendarSlotsPg(){
        var p=new PeriodResolver.Policy(java.time.ZoneId.of("Asia/Almaty"),1);
        var d=LocalDate.of(2026,11,27);
        assertThat(AnalyticalJobService.latestIntraday(d.atTime(2,59).atZone(p.zone()).toInstant(),p)).isEmpty();
        for(int h=3;h<=21;h+=3){
            var due=AnalyticalJobService.latestIntraday(d.atTime(h,17).atZone(p.zone()).toInstant(),p).orElseThrow();
            assertThat(due.slot()).isEqualTo(d.atTime(h,0).atZone(p.zone()).toInstant());
            assertThat(due.day()).isEqualTo(d);
            assertThat(due.deadline()).isEqualTo(h==21?d.plusDays(1).atStartOfDay(p.zone()).toInstant():
                d.atTime(h+3,0).atZone(p.zone()).toInstant());
        }
        var berlin=new PeriodResolver.Policy(java.time.ZoneId.of("Europe/Berlin"),1);
        var spring=AnalyticalJobService.latestIntraday(java.time.Instant.parse("2026-03-29T01:00:01Z"),berlin).orElseThrow();
        assertThat(java.time.Duration.between(spring.period().startInclusive(),spring.period().endExclusive()).toHours()).isEqualTo(23);
        var autumn=AnalyticalJobService.latestIntraday(java.time.Instant.parse("2026-10-25T02:00:01Z"),berlin).orElseThrow();
        assertThat(java.time.Duration.between(autumn.period().startInclusive(),autumn.period().endExclusive()).toHours()).isEqualTo(25);
    }

    @Test void schedulerIntradaySignedIdentityAndAtomicResultPg() throws Exception {
        String zone=currentIntradayZone();
        var facts=ownerFacts(zone);UUID t=facts.tenant();
        try(var issuer=new kz.rm.iam.JourneySignedActorFixture()){
            UUID account=serviceMember(t,issuer);
            var tokenKind=kz.rm.iam.JourneySignedActorFixture.ServiceToken.VALID;
            var actor=issuer.resolveService(jdbc,users,account,tokenKind);
            for(var invalid:kz.rm.iam.JourneySignedActorFixture.ServiceToken.values()){
                if(invalid==tokenKind)continue;
                assertThatThrownBy(()->issuer.resolveService(jdbc,users,account,invalid)).isInstanceOf(SecurityException.class);
            }
            assertThatThrownBy(()->issuer.resolve(jdbc,users,account)).isInstanceOf(SecurityException.class);
            assertThatThrownBy(()->jdbc.update("UPDATE public.iam_user_account SET principal_kind='HUMAN' WHERE id=?",account))
                .isInstanceOf(DataIntegrityViolationException.class);
            LocalDate day=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).atZoneSameInstant(java.time.ZoneId.of(zone)).toLocalDate();
            var scope=new IntradayResultStore.Scope(t,account,1,day,7);
            UUID job=intradayStore.plan(scope).orElseThrow();
            assertThat(intradayStore.plan(scope)).contains(job);
            var c=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(),java.util.Set.of(t),1,300).orElseThrow();
            assertThat(c.type()).isEqualTo("INTRADAY");
            assertThat(c.job()).isEqualTo(job);
            assertThat(c.generation()).isNull();
            var foreign=new IntradayResultStore.Scope(UUID.randomUUID(),account,1,day,7);
            assertThatThrownBy(()->intradayStore.execute(c,foreign,actor)).isInstanceOf(SecurityException.class);
            String fault="intraday_fault_"+job.toString().replace("-","");
            jdbc.execute("CREATE FUNCTION crm."+fault+"() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.job_id='"
                +job+"'::uuid AND NEW.status='COMPLETED' THEN RAISE EXCEPTION 'INTRADAY_COMPLETION_FAULT'; END IF; RETURN NEW; END; $$");
            jdbc.execute("CREATE TRIGGER "+fault+" BEFORE UPDATE ON crm.int_analytics_job_run FOR EACH ROW EXECUTE FUNCTION crm."+fault+"()");
            try{
                assertThatThrownBy(()->intradayStore.execute(c,scope,actor)).hasStackTraceContaining("INTRADAY_COMPLETION_FAULT");
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_intraday_result WHERE tenant_id=? AND acknowledged_at IS NOT NULL",Integer.class,t)).isZero();
                assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",String.class,t,job)).isEqualTo("RUNNING");
            }finally{
                jdbc.execute("DROP TRIGGER "+fault+" ON crm.int_analytics_job_run");
                jdbc.execute("DROP FUNCTION crm."+fault+"()");
            }
            assertThat(intradayStore.execute(c,scope,actor)).isEqualTo(AnalyticalJobService.RunResult.COMPLETED);
            var stored=intradayStore.completed(c,scope,actor).orElseThrow();
            assertThat(stored.value()).isEqualTo(2L);
            assertThat(stored.quality()).isEqualTo("PARTIAL");
            var oracle=jdbc.queryForObject("""
                SELECT count(DISTINCT l.order_id) FROM crm.sales_order_line l
                JOIN (SELECT tenant_id,order_id,min(occurred_at) AS event_at
                      FROM crm.sales_order_status_event WHERE tenant_id=? AND event_type='PLACED'
                      GROUP BY tenant_id,order_id HAVING count(*)=1) e
                  ON (e.tenant_id,e.order_id)=(l.tenant_id,l.order_id)
                WHERE l.tenant_id=? AND e.event_at>=? AND e.event_at<?
                """,Long.class,t,t,day.atStartOfDay(java.time.ZoneId.of(zone)).toOffsetDateTime(),stored.cutoff().atOffset(java.time.ZoneOffset.UTC));
            assertThat(stored.value()).isEqualTo(oracle);
            assertThat(intradayStore.completed(c,scope,actor)).contains(stored);
            assertThat(intradayStore.latest(scope,actor)).contains(stored);
            assertThat(intradayStore.latest(new IntradayResultStore.Scope(t,account,2,day,7),actor)).isEmpty();
            assertThat(intradayStore.latest(new IntradayResultStore.Scope(t,account,1,day.plusDays(31),7),actor)).isEmpty();
            assertThatThrownBy(()->intradayStore.execute(c,scope,actor)).hasMessage("INT_JOB_LEASE_LOST");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_active_generation WHERE tenant_id=?",Integer.class,t)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_projection_generation WHERE tenant_id=?",Integer.class,t)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_fact_consumer_receipt WHERE tenant_id=?",Integer.class,t)).isZero();
            assertThatThrownBy(()->jdbc.update("UPDATE crm.int_intraday_result SET metric_value=3 WHERE tenant_id=? AND job_id=?",t,job))
                .isInstanceOf(DataIntegrityViolationException.class);
            jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",account);
            assertThatThrownBy(()->intradayStore.completed(c,scope,actor)).isInstanceOf(SecurityException.class);
        }
    }

    @Test void schedulerIntradayDirectCompletionRequiresAckPg(){
        UUID t=activeTenant();UUID job=enqueue(t,"INTRADAY",3,1);
        claim(t,job,1);
        try{
            assertThatThrownBy(()->jdbc.update("""
                UPDATE crm.int_analytics_job_run SET status='COMPLETED',actual_as_of=clock_timestamp(),source_revision=0,
                  lease_owner=NULL,lease_until=NULL,cluster_slot=NULL WHERE tenant_id=? AND job_id=?
                """,t,job)).hasStackTraceContaining("INT_INTRADAY_ATOMIC_PAIR");
            assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",String.class,t,job)).isEqualTo("RUNNING");
        }finally{release(t,job);}
    }


    @Test void schedulerIntradayMissingAndSharedNightFencePg() throws Exception {
        String zone=currentIntradayZone();UUID t=ownerFacts(zone,false).tenant();
        try(var issuer=new kz.rm.iam.JourneySignedActorFixture()){
            UUID account=serviceMember(t,issuer);
            var actor=issuer.resolveService(jdbc,users,account,kz.rm.iam.JourneySignedActorFixture.ServiceToken.VALID);
            LocalDate day=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).atZoneSameInstant(java.time.ZoneId.of(zone)).toLocalDate();
            var scope=new IntradayResultStore.Scope(t,account,1,day,1);
            UUID job=intradayStore.plan(scope).orElseThrow();
            // Fill the bounded pilot with this one current-slot result, then
            // verify that the same request remains idempotent at the limit.
            UUID night=enqueue(t,"NIGHT",0,1);
            claim(t,night,1);
            try{
                assertThat(jobs.claimNext(UUID.randomUUID(),java.util.Map.of(),java.util.Set.of(t),2,300)).isEmpty();
                // A terminal failure is not permission to bypass the NIGHT fence.
                jdbc.update("""
                    UPDATE crm.int_analytics_job_run SET status='BLOCKED',last_error_code='SOURCE_INCOMPLETE',
                      lease_owner=NULL,lease_until=NULL,cluster_slot=NULL
                    WHERE tenant_id=? AND job_id=?
                    """,t,night);
                assertThat(jobs.claimNext(UUID.randomUUID(),java.util.Map.of(),java.util.Set.of(t),2,300)).isEmpty();
                jdbc.update("UPDATE crm.int_analytics_job_run SET status='FAILED' WHERE tenant_id=? AND job_id=?",t,night);
                assertThat(jobs.claimNext(UUID.randomUUID(),java.util.Map.of(),java.util.Set.of(t),2,300)).isEmpty();
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.int_intraday_result WHERE tenant_id=? AND acknowledged_at IS NOT NULL
                    """,Long.class,t)).isZero();
            }finally{
                // Explicit test-only operator disposition, not automatic recovery.
                jdbc.update("""
                    UPDATE crm.int_analytics_job_run SET status='SKIPPED',lease_owner=NULL,lease_until=NULL,cluster_slot=NULL
                    WHERE tenant_id=? AND job_id=?
                    """,t,night);
            }
            var c=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(),java.util.Set.of(t),1,300).orElseThrow();
            assertThat(c.job()).isEqualTo(job);
            assertThat(intradayStore.execute(c,scope,actor)).isEqualTo(AnalyticalJobService.RunResult.COMPLETED);
            var result=intradayStore.completed(c,scope,actor).orElseThrow();
            assertThat(result.value()).isNull();
            assertThat(result.quality()).isEqualTo("MISSING");
            assertThat(result.reason()).isEqualTo("NO_QUALIFIED_OBSERVATION");
            assertThat(intradayStore.latest(scope,actor)).contains(result);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_active_generation WHERE tenant_id=?",Integer.class,t)).isZero();
            // An expired or reduced scope must not allocate another request,
            // mutate the acknowledged result or make MISSING into a zero.
            assertThat(intradayStore.plan(new IntradayResultStore.Scope(t,account,2,day.minusDays(1),1))).isEmpty();
            assertThat(intradayStore.plan(scope)).contains(job);
            assertThat(intradayStore.latest(scope,actor)).contains(result);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_intraday_result WHERE tenant_id=?",Long.class,t)).isEqualTo(1L);
        }
    }

    @Test void schedulerIntradayUntrustedRoleDeniedPg(){
        var tx=new org.springframework.transaction.support.TransactionTemplate(
            context.getBean(org.springframework.transaction.PlatformTransactionManager.class));
        String role="rm_intra_denied_"+UUID.randomUUID().toString().replace("-","");
        assertThatThrownBy(()->tx.executeWithoutResult(status->{
            jdbc.execute("CREATE ROLE "+role+" NOLOGIN");
            jdbc.execute("GRANT USAGE ON SCHEMA crm TO "+role);
            jdbc.execute("SET LOCAL ROLE "+role);
            for(String privilege:java.util.List.of("SELECT","INSERT","UPDATE","DELETE","TRUNCATE"))
                assertThat(jdbc.queryForObject("SELECT has_table_privilege(current_user,'crm.int_intraday_result',?)",Boolean.class,privilege)).isFalse();
            assertThat(jdbc.queryForObject("""
                SELECT has_function_privilege(current_user,
                  'crm.int_intraday_register(uuid,uuid,uuid,bigint,text,timestamptz,timestamptz)','EXECUTE')
                """,Boolean.class)).isFalse();
            assertThat(jdbc.queryForObject("""
                SELECT has_function_privilege(current_user,
                  'crm.int_intraday_ack(uuid,uuid,uuid,bigint,integer,uuid,text,timestamptz,timestamptz,bigint,bigint,text,text,text,timestamptz,timestamptz)','EXECUTE')
                """,Boolean.class)).isFalse();
            jdbc.execute("SELECT count(*) FROM crm.int_intraday_result");
        })).hasStackTraceContaining("permission denied");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname=?",Integer.class,role)).isZero();
    }


    @Test void schedulerIntradayAmbiguousSourceOutsideCutoffPg() throws Exception {
        String zone=currentIntradayZone();UUID t=ownerFacts(zone).tenant();
        try(var issuer=new kz.rm.iam.JourneySignedActorFixture()){
            UUID account=serviceMember(t,issuer);
            var actor=issuer.resolveService(jdbc,users,account,kz.rm.iam.JourneySignedActorFixture.ServiceToken.VALID);
            LocalDate day=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class)
                .atZoneSameInstant(java.time.ZoneId.of(zone)).toLocalDate();
            var scope=new IntradayResultStore.Scope(t,account,1,day,7);
            UUID job=intradayStore.plan(scope).orElseThrow();
            // Deliberate corrupt-source fixture, not an owner operation:
            // duplicate PLACED visible in RR but event time beyond cutoff.
            UUID order=jdbc.queryForObject("""
                SELECT order_id FROM crm.sales_order_status_event WHERE tenant_id=? AND event_type='PLACED'
                ORDER BY order_id LIMIT 1
                """,UUID.class,t);
            jdbc.update("""
                INSERT INTO crm.sales_order_status_event(tenant_id,id,order_id,event_type,occurred_at)
                VALUES (?,?,?,'PLACED',clock_timestamp()+interval '2 days')
                """,t,UUID.randomUUID(),order);
            var claim=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(),java.util.Set.of(t),1,300).orElseThrow();
            try{
                assertThatThrownBy(()->intradayStore.execute(claim,scope,actor)).hasMessage("INT_INTRADAY_SOURCE_AMBIGUOUS");
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_intraday_result WHERE tenant_id=? AND acknowledged_at IS NOT NULL",Integer.class,t)).isZero();
                assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",String.class,t,job)).isEqualTo("RUNNING");
            }finally{
                assertThat(jobs.block(claim,AnalyticalJobRepository.Failure.SOURCE_INCOMPLETE)).isTrue();
            }
        }
    }


    @Test void schedulerIntradayLateVisibilityAndDistinctOraclePg() throws Exception {
        String zone=currentIntradayZone();var f=ownerFacts(zone);UUID t=f.tenant();
        try(var issuer=new kz.rm.iam.JourneySignedActorFixture()){
            UUID account=serviceMember(t,issuer);
            var actor=issuer.resolveService(jdbc,users,account,kz.rm.iam.JourneySignedActorFixture.ServiceToken.VALID);
            var manager=context.getBean(org.springframework.transaction.PlatformTransactionManager.class);
            var tx=new org.springframework.transaction.support.TransactionTemplate(manager);
            tx.setTimeout(30);
            var auth=context.getBean(kz.rm.iam.TenantAuthorization.class);
            var reader=context.getBean(AuthorizedAnalyticalReadService.class);
            LocalDate day=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class)
                .atZoneSameInstant(java.time.ZoneId.of(zone)).toLocalDate();
            var checkout=context.getBean(kz.rm.autoorder.AutoOrderService.class);
            var before=tx.execute(status->reader.readIntraday(auth.requireIntradayRead(actor,t),t,1,day));
            assertThat(before.result().value()).isEqualByComparingTo("2");
            assertThat(before.result().quality()).isEqualTo(DataQuality.PARTIAL);
            var written=new java.util.concurrent.CountDownLatch(1);
            var allowCommit=new java.util.concurrent.CountDownLatch(1);
            var executor=java.util.concurrent.Executors.newSingleThreadExecutor();
            var pending=executor.submit(()->tx.execute(status->{
                UUID order=checkout.checkout(f.slug(),"late-"+UUID.randomUUID()+"@example.kz",
                    "late-"+UUID.randomUUID(),java.util.List.of(new kz.rm.autoorder.AutoOrderService.Line(f.offer(),1))).order().orderId();
                written.countDown();
                try{
                    if(!allowCommit.await(20,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("late visibility timeout");
                }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException(ex);}
                return order;
            }));
            try{
                assertThat(written.await(15,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                // Checkout holds workspace FOR UPDATE. An admitted service
                // read must wait, not bypass that fence. The independent
                // read-only RR oracle observes MVCC visibility separately.
                var rr=new org.springframework.transaction.support.TransactionTemplate(manager);
                rr.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
                rr.setReadOnly(true);rr.setTimeout(10);
                var hiddenCutoff=rr.execute(status->{
                    var cutoff=jdbc.queryForObject("SELECT transaction_timestamp()",OffsetDateTime.class);
                    assertThat(jdbc.queryForObject("""
                        SELECT count(DISTINCT l.order_id) FROM crm.sales_order_line l
                        JOIN (SELECT tenant_id,order_id,min(occurred_at) AS event_at
                            FROM crm.sales_order_status_event WHERE tenant_id=? AND event_type='PLACED'
                            GROUP BY tenant_id,order_id HAVING count(*)=1) e
                        ON (e.tenant_id,e.order_id)=(l.tenant_id,l.order_id)
                        WHERE l.tenant_id=? AND e.event_at>=? AND e.event_at<?
                        """,Long.class,t,t,day.atStartOfDay(java.time.ZoneId.of(zone)).toOffsetDateTime(),cutoff)).isEqualTo(2L);
                    return cutoff.toInstant();
                });
                allowCommit.countDown();
                UUID late=pending.get(15,java.util.concurrent.TimeUnit.SECONDS);
                var after=tx.execute(status->reader.readIntraday(auth.requireIntradayRead(actor,t),t,1,day));
                assertThat(after.result().value()).isEqualByComparingTo("3");
                assertThat(after.result().sourceRevision()).isGreaterThan(before.result().sourceRevision());
                assertThat(after.result().observedAt()).isAfterOrEqualTo(before.result().observedAt());
                var eventAt=jdbc.queryForObject("""
                    SELECT occurred_at FROM crm.sales_order_status_event WHERE tenant_id=? AND order_id=? AND event_type='PLACED'
                    """,OffsetDateTime.class,t,late).toInstant();
                assertThat(eventAt).isBefore(hiddenCutoff);
                Long actualInterval=jdbc.queryForObject("""
                    SELECT count(DISTINCT order_id) FROM crm.sales_order_status_event
                    WHERE tenant_id=? AND event_type='PLACED' AND occurred_at>=? AND occurred_at<?
                    """,Long.class,t,hiddenCutoff.atOffset(java.time.ZoneOffset.UTC),
                    after.result().observedAt().atOffset(java.time.ZoneOffset.UTC));
                assertThat(actualInterval).isZero();
                assertThat(after.result().value().subtract(before.result().value())).isEqualByComparingTo("1");
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_projection_generation WHERE tenant_id=?",Integer.class,t)).isZero();
            }finally{
                allowCommit.countDown();executor.shutdownNow();
                executor.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS);
            }
        }
    }


    @Test void schedulerIntradayTwoRealTenantsIsolationPg() throws Exception {
        String zone=currentIntradayZone();
        var first=ownerFacts(zone);var second=ownerFacts(zone,false);
        UUID a=first.tenant(),b=second.tenant();
        assertThat(a).isNotEqualTo(b);
        context.getBean(kz.rm.autoorder.AutoOrderService.class).checkout(
            second.slug(),"isolation-"+UUID.randomUUID()+"@example.kz",
            "isolation-"+UUID.randomUUID(),java.util.List.of(
                new kz.rm.autoorder.AutoOrderService.Line(second.offer(),1)));
        try(var issuer=new kz.rm.iam.JourneySignedActorFixture()){
            UUID aa=serviceMember(a,issuer),bb=serviceMember(b,issuer);
            var valid=kz.rm.iam.JourneySignedActorFixture.ServiceToken.VALID;
            var actorA=issuer.resolveService(jdbc,users,aa,valid);
            var actorB=issuer.resolveService(jdbc,users,bb,valid);
            LocalDate day=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class)
                .atZoneSameInstant(java.time.ZoneId.of(zone)).toLocalDate();
            var scopeA=new IntradayResultStore.Scope(a,aa,1,day,7);
            var scopeB=new IntradayResultStore.Scope(b,bb,1,day,7);
            var forged=new IntradayResultStore.Scope(b,aa,1,day,7);
            // Existing real tenant, not a random nonexistent tenant. The
            // planner transaction must roll back both parent and request.
            assertThatThrownBy(()->intradayStore.plan(forged))
                .hasStackTraceContaining("INT_INTRADAY_SERVICE_ACCOUNT");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_type='INTRADAY'",Integer.class,b)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_intraday_result WHERE tenant_id=?",Integer.class,b)).isZero();
            UUID ja=intradayStore.plan(scopeA).orElseThrow();
            UUID jb=intradayStore.plan(scopeB).orElseThrow();
            var ca=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(),java.util.Set.of(a),2,300).orElseThrow();
            var cb=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(),java.util.Set.of(b),2,300).orElseThrow();
            try{
                assertThat(ca.job()).isEqualTo(ja);assertThat(cb.job()).isEqualTo(jb);
                assertThat(ca.slot()).isNotEqualTo(cb.slot());
                assertThatThrownBy(()->intradayStore.execute(cb,forged,actorA)).isInstanceOf(SecurityException.class);
                assertThatThrownBy(()->intradayStore.execute(ca,scopeA,actorB)).isInstanceOf(SecurityException.class);
                assertThatThrownBy(()->intradayStore.latest(forged,actorA)).isInstanceOf(SecurityException.class);
                var tx=new org.springframework.transaction.support.TransactionTemplate(
                    context.getBean(org.springframework.transaction.PlatformTransactionManager.class));
                var auth=context.getBean(kz.rm.iam.TenantAuthorization.class);
                var reader=context.getBean(AuthorizedAnalyticalReadService.class);
                assertThatThrownBy(()->tx.execute(status->reader.readIntraday(auth.requireIntradayRead(actorA,a),b,1,day)))
                    .isInstanceOf(SecurityException.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_intraday_result WHERE tenant_id IN (?,?) AND acknowledged_at IS NOT NULL",Integer.class,a,b)).isZero();
                // Independent worker identities and transactions, started together.
                var workers=java.util.concurrent.Executors.newFixedThreadPool(2);
                var start=new java.util.concurrent.CountDownLatch(1);
                try {
                    var fa=workers.submit(()->{start.await();return intradayStore.execute(ca,scopeA,actorA);});
                    var fb=workers.submit(()->{start.await();return intradayStore.execute(cb,scopeB,actorB);});
                    start.countDown();
                    assertThat(fa.get(60,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(AnalyticalJobService.RunResult.COMPLETED);
                    assertThat(fb.get(60,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(AnalyticalJobService.RunResult.COMPLETED);
                } finally {
                    workers.shutdownNow();
                    assertThat(workers.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                }
                var ra=intradayStore.latest(scopeA,actorA).orElseThrow();
                var rb=intradayStore.latest(scopeB,actorB).orElseThrow();
                assertThat(ra.job()).isEqualTo(ja);assertThat(ra.value()).isEqualTo(2L);
                assertThat(rb.job()).isEqualTo(jb);assertThat(rb.value()).isEqualTo(1L);
                // Independent owner-event oracle, without production projection or view.
                for(var entry:java.util.Map.of(a,ra,b,rb).entrySet()){
                    var observed=entry.getValue();
                    Long expected=jdbc.queryForObject("""
                        SELECT count(*) FROM (
                          SELECT e.order_id FROM crm.sales_order_status_event e
                          WHERE e.tenant_id=? AND e.event_type='PLACED'
                            AND e.occurred_at>=? AND e.occurred_at<?
                            AND EXISTS(SELECT 1 FROM crm.sales_order_line l
                              WHERE l.tenant_id=e.tenant_id AND l.order_id=e.order_id)
                          GROUP BY e.order_id
                        ) orders
                        """,Long.class,entry.getKey(),day.atStartOfDay(java.time.ZoneId.of(zone)).toOffsetDateTime(),
                        observed.cutoff().atOffset(java.time.ZoneOffset.UTC));
                    assertThat(observed.value()).isEqualTo(expected);
                    assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM crm.int_intraday_result
                        WHERE tenant_id=? AND job_id=? AND acknowledged_at IS NOT NULL
                        """,Long.class,entry.getKey(),observed.job())).isEqualTo(1L);
                }
                assertThat(ra.digest()).isNotEqualTo(rb.digest());
                assertThatThrownBy(()->intradayStore.completed(cb,forged,actorA)).isInstanceOf(SecurityException.class);
                assertThatThrownBy(()->intradayStore.latest(scopeA,actorB)).isInstanceOf(SecurityException.class);
                assertThat(intradayStore.latest(scopeA,actorA)).contains(ra);
                assertThat(intradayStore.latest(scopeB,actorB)).contains(rb);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_active_generation WHERE tenant_id IN (?,?)",Integer.class,a,b)).isZero();
            }finally{
                // Fenced release is harmless for already completed jobs.
                jobs.yieldProgress(ca);jobs.yieldProgress(cb);
            }
        }
    }


    // FAS Q1.1: production scheduler admission and execution (manual tick
    // trigger, real worker, real PostgreSQL and historical owner replay).
    @Test void schedulerAutomaticClosedDayOwnerReplayPg() throws Exception {
        var instant=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant();
        // Do not straddle the nominal UTC midnight slot during this fixture.
        var next=AnalyticalJobService.latestNight(instant,new PeriodResolver.Policy(java.time.ZoneId.of("Etc/UTC"),1))
            .slot().plusSeconds(86400);
        String zone=next.isBefore(instant.plusSeconds(600))?"Asia/Almaty":"Etc/UTC";
        var source=ownerFacts(zone);
        UUID t=source.tenant();
        var tz=java.time.ZoneId.of(zone);
        var due=AnalyticalJobService.latestNight(
            jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant(),
            new PeriodResolver.Policy(tz,1));
        LocalDate until=due.until(),from=until.minusDays(10),historical=until.minusDays(2);
        UUID template=jdbc.queryForObject("SELECT id FROM crm.sales_order WHERE tenant_id=? ORDER BY created_at,id LIMIT 1",UUID.class,t);
        var manager=context.getBean(org.springframework.transaction.PlatformTransactionManager.class);
        var history=new SalesReportMaterializationEvidence(context,jdbc,manager);
        // Existing legacy-owner replay fixture; current live owner commands
        // retain their actual timestamps and must not be pulled into closed days.
        new org.springframework.transaction.support.TransactionTemplate(manager).executeWithoutResult(status->{
            history.historicalOrder(t,template,historical,"KZT","40","60");
            history.historicalOrder(t,template,historical,"KZT","200");
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id=?",Integer.class,t)).isZero();
        var scheduler=new AnalyticalLifecycleScheduler(jobService,t+"="+from,true,1,300,100,128);
        try {
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(120);
            for(;;){
                scheduler.tick();
                if(Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM crm.int_analytics_job_run
                        WHERE tenant_id=? AND job_type='NIGHT' AND status='COMPLETED')
                    """,Boolean.class,t)))break;
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id=? AND status IN ('BLOCKED','FAILED')
                    """,Integer.class,t)).isZero();
                if(System.nanoTime()>deadline)throw new AssertionError("automatic NIGHT completion timed out");
                Thread.sleep(250);
            }
        } finally {scheduler.stop();}
        UUID job=jdbc.queryForObject("SELECT job_id FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_type='NIGHT'",UUID.class,t);
        UUID generation=jdbc.queryForObject("SELECT generation_id FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",UUID.class,t,job);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.int_analytics_job_run j JOIN crm.int_active_generation a
              ON a.tenant_id=j.tenant_id AND a.generation_id=j.generation_id AND a.dim_proof_id=j.active_proof_id
            WHERE j.tenant_id=? AND j.job_id=? AND j.status='COMPLETED' AND a.projection_code='L3'
              AND j.from_day=? AND j.until_day=? AND j.scheduled_slot=? AND j.lease_owner IS NULL AND j.cluster_slot IS NULL
            """,Integer.class,t,job,from,until,due.slot().atOffset(java.time.ZoneOffset.UTC))).isEqualTo(1);
        var lo=from.atStartOfDay(tz).toOffsetDateTime();
        var hi=until.atStartOfDay(tz).toOffsetDateTime();
        BigDecimal oracle=jdbc.queryForObject("""
            SELECT sum(l.quantity*l.unit_price_snapshot)
            FROM crm.sales_order_line l JOIN crm.sales_order_status_event e
              ON e.tenant_id=l.tenant_id AND e.order_id=l.order_id
            WHERE l.tenant_id=? AND e.event_type='PLACED' AND e.occurred_at>=? AND e.occurred_at<?
            """,BigDecimal.class,t,lo,hi);
        assertThat(oracle).isEqualByComparingTo("300");
        assertThat(jdbc.queryForObject("""
            SELECT count(DISTINCT order_id) FROM crm.sales_order_status_event
            WHERE tenant_id=? AND event_type='PLACED' AND occurred_at>=? AND occurred_at<?
            """,Integer.class,t,lo,hi)).isEqualTo(2);
        BigDecimal l1Total=from.datesUntil(until).flatMap(d->l1.buckets(t,generation,d).stream())
            .filter(bucket->bucket.metric()==MetricRegistry.Code.BOOKED_ORDER_AMOUNT)
            .map(L1ProjectionService.Bucket::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
        assertThat(l1Total).isEqualByComparingTo(oracle);
        assertThat(jdbc.queryForObject("""
            SELECT sum(amount) FROM crm.int_l2_contribution WHERE tenant_id=? AND generation_id=? AND stream_code='BOOKED'
            """,BigDecimal.class,t,generation)).isEqualByComparingTo(oracle);
        assertThat(jdbc.queryForObject("""
            SELECT sum(amount) FROM crm.int_l3_cell WHERE tenant_id=? AND generation_id=? AND stream_code='BOOKED' AND period_code='D'
            """,BigDecimal.class,t,generation)).isEqualByComparingTo(oracle);
        assertThat(jobs.planNight(t,from).job()).isEqualTo(job);
        assertThat(jobService.runNext(UUID.randomUUID(),java.util.Map.of(t,from),
            new AnalyticalJobService.Limits(1,300,100,128))).isEqualTo(AnalyticalJobService.RunResult.NO_WORK);
    }

    @Test void schedulerIndependentJvmActivationCrashPg() throws Exception {
        UUID t=activeTenant();
        var now=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant();
        LocalDate from=AnalyticalJobService.latestNight(now,new PeriodResolver.Policy(java.time.ZoneId.of("Asia/Almaty"),1))
            .until().minusDays(7);
        var plan=jobs.planNight(t,from);
        assertThat(plan.state()).isEqualTo(AnalyticalJobRepository.PlanState.INSERTED);
        var pilot=java.util.Map.of(t,from);
        var prepared=jobs.claimNext(UUID.randomUUID(),pilot,1,300).orElseThrow();
        UUID proof=ready(prepared);
        assertThat(jobs.yieldProgress(prepared)).isTrue();
        try{
            SchedulerCrashWorker.run("before",81,t,from,plan.job(),proof);
            assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",
                String.class,t,plan.job())).isEqualTo("RUNNING");
            assertThat(jdbc.queryForObject("SELECT attempt_token FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",
                Long.class,t,plan.job())).isEqualTo(prepared.token()+1);
            assertThat(l1.lifecycle(t,plan.generation()).state()).isEqualTo("BUILDING");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_active_generation WHERE tenant_id=?",Integer.class,t)).isZero();
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_dim_coverage_proof WHERE tenant_id=? AND generation_id=? AND lifecycle_revision=1
                """,Integer.class,t,plan.generation())).isZero();
            // Child 2 waits for expiry using real DB claim primitives, then
            // takes over the same generation and halts only after commit.
            SchedulerCrashWorker.run("after",82,t,from,plan.job(),proof);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_analytics_job_run j JOIN crm.int_active_generation a
                  ON a.tenant_id=j.tenant_id AND a.generation_id=j.generation_id AND a.dim_proof_id=j.active_proof_id
                WHERE j.tenant_id=? AND j.job_id=? AND j.status='COMPLETED' AND j.attempt_token=?
                  AND j.lease_owner IS NULL AND j.lease_until IS NULL AND j.cluster_slot IS NULL
                """,Integer.class,t,plan.job(),prepared.token()+2)).isEqualTo(1);
            assertThat(l1.lifecycle(t,plan.generation()).state()).isEqualTo("ACTIVE");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_projection_generation WHERE tenant_id=?",Integer.class,t)).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_dim_coverage_proof WHERE tenant_id=? AND generation_id=? AND lifecycle_revision=1
                """,Integer.class,t,plan.generation())).isEqualTo(1);
            assertThat(jobs.renew(prepared,300)).isEmpty();
            assertThat(jobs.yieldProgress(prepared)).isFalse();
            assertThat(jobs.claimNext(UUID.randomUUID(),pilot,1,300)).isEmpty();
        }finally{
            // Test-only cleanup of an abandoned fixture after a failed assertion.
            // Never rewrite a completed job or release a live child (run waits).
            jdbc.update("""
                UPDATE crm.int_analytics_job_run SET status='PENDING',cluster_slot=NULL,lease_owner=NULL,lease_until=NULL
                WHERE tenant_id=? AND job_id=? AND status='RUNNING'
                """,t,plan.job());
        }
    }

    @Test void schedulerDownscaleRequiresDrainAndOriginalCapRecoversPg() throws Exception {
        UUID a=activeTenant(),b=activeTenant(),c=activeTenant();
        var now=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant();
        LocalDate from=AnalyticalJobService.latestNight(now,new PeriodResolver.Policy(java.time.ZoneId.of("Asia/Almaty"),1))
            .until().minusDays(7);
        var pa=jobs.planNight(a,from);var pb=jobs.planNight(b,from);var pc=jobs.planNight(c,from);
        assertThat(pa.state()).isEqualTo(AnalyticalJobRepository.PlanState.INSERTED);
        assertThat(pb.state()).isEqualTo(AnalyticalJobRepository.PlanState.INSERTED);
        assertThat(pc.state()).isEqualTo(AnalyticalJobRepository.PlanState.INSERTED);
        var low=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(a,from),2,300).orElseThrow();
        try{
            var high=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(b,from),2,8).orElseThrow();
            try{
                assertThat(low.slot()).isEqualTo(1);assertThat(high.slot()).isEqualTo(2);
                var next=java.util.Map.of(c,from);
                assertThatThrownBy(()->jobs.claimNext(UUID.randomUUID(),next,1,300)).hasMessage("INT_JOB_CLUSTER_DRAIN_REQUIRED");
                long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(15);
                while(Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT lease_until>clock_timestamp() FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?
                    """,Boolean.class,b,high.job()))){
                    if(System.nanoTime()>deadline)throw new AssertionError("high slot did not expire");
                    Thread.sleep(25);
                }
                assertThatThrownBy(()->jobs.claimNext(UUID.randomUUID(),next,1,300)).hasMessage("INT_JOB_CLUSTER_DRAIN_REQUIRED");
                assertThat(jdbc.queryForObject("SELECT attempt_token FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",
                    Long.class,b,high.job())).isEqualTo(high.token());
                assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",
                    String.class,c,pc.job())).isEqualTo("PENDING");
                // Existing operational policy: reconcile at the original cap,
                // then drain before admitting the smaller cap.
                var recovered=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(b,from),2,300).orElseThrow();
                try{
                    assertThat(recovered.job()).isEqualTo(high.job());
                    assertThat(recovered.generation()).isEqualTo(high.generation());
                    assertThat(recovered.slot()).isEqualTo(2);
                    assertThat(recovered.token()).isEqualTo(high.token()+1);
                    assertThat(jobs.renew(high,300)).isEmpty();
                    assertThat(jobs.yieldProgress(high)).isFalse();
                }finally{assertThat(jobs.yieldProgress(recovered)).isTrue();}
                assertThat(jobs.yieldProgress(low)).isTrue();
                var admitted=jobs.claimNext(UUID.randomUUID(),next,1,300).orElseThrow();
                try{
                    assertThat(admitted.job()).isEqualTo(pc.job());
                    assertThat(admitted.slot()).isEqualTo(1);
                }finally{jobs.yieldProgress(admitted);}
            }finally{
                // Isolated fixture cleanup if the original-cap recovery fails.
                jdbc.update("""
                    UPDATE crm.int_analytics_job_run SET status='PENDING',cluster_slot=NULL,lease_owner=NULL,lease_until=NULL
                    WHERE tenant_id=? AND job_id=? AND status='RUNNING'
                    """,b,high.job());
            }
        }finally{jobs.yieldProgress(low);}
    }

    // FAS Q1.4: real TLS token endpoint and JWKS in an isolated JVM.
    @Test void schedulerIntradayActualHttpsFaultRecoveryPg() throws Exception {
        String zone=currentIntradayZone();
        var tz=java.time.ZoneId.of(zone);
        var scopes=new java.util.ArrayList<String>();
        var tenants=new java.util.ArrayList<UUID>();
        try(var issuer=new kz.rm.iam.JourneySignedActorFixture()){
            for(int i=0;i<6;i++){
                UUID tenant=ownerFacts(zone,i==0).tenant();
                UUID account=serviceMember(tenant,issuer);
                LocalDate day=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).atZoneSameInstant(tz).toLocalDate();
                scopes.add(tenant+"="+account+":1:"+day+":7");
                tenants.add(tenant);
            }
        }
        SchedulerOidcTransportWorker.run(String.join(",",scopes));
        for(UUID recovered:List.of(tenants.get(0),tenants.get(2)))assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.int_analytics_job_run j JOIN crm.int_intraday_result r USING(tenant_id,job_id)
            WHERE j.tenant_id=? AND j.job_type='INTRADAY' AND j.status='COMPLETED'
              AND j.attempt_token=3 AND j.consecutive_failures=0 AND r.acknowledged_at IS NOT NULL
            """,Integer.class,recovered)).isEqualTo(1);
        for(UUID denied:List.of(tenants.get(1),tenants.get(3),tenants.get(4))){
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_analytics_job_run j JOIN crm.int_intraday_result r USING(tenant_id,job_id)
                WHERE j.tenant_id=? AND j.status='BLOCKED' AND j.attempt_token=1 AND r.acknowledged_at IS NULL
                """,Integer.class,denied)).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.int_analytics_job_run j JOIN crm.int_intraday_result r USING(tenant_id,job_id)
            WHERE j.tenant_id=? AND j.status='FAILED' AND j.attempt_token=4 AND j.consecutive_failures=4
              AND r.acknowledged_at IS NULL
            """,Integer.class,tenants.get(5))).isEqualTo(1);
        for(UUID tenant:tenants)assertThat(jdbc.queryForObject(
            "SELECT count(*) FROM crm.int_active_generation WHERE tenant_id=?",Integer.class,tenant)).isZero();
    }

    // Q1.3 fairness: an unresolved NIGHT is a tenant-local fence, not a
    // global pause of an unrelated INTRADAY scope.
    @Test void schedulerBlockedNightDoesNotStarveForeignIntradayPg() throws Exception {
        String zone=currentIntradayZone();
        UUID blocked=ownerFacts(zone,false).tenant(),healthy=ownerFacts(zone,false).tenant();
        try(var issuer=new kz.rm.iam.JourneySignedActorFixture()){
            UUID blockedAccount=serviceMember(blocked,issuer),healthyAccount=serviceMember(healthy,issuer);
            var healthyActor=issuer.resolveService(jdbc,users,healthyAccount,kz.rm.iam.JourneySignedActorFixture.ServiceToken.VALID);
            LocalDate day=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class)
                .atZoneSameInstant(java.time.ZoneId.of(zone)).toLocalDate();
            var blockedScope=new IntradayResultStore.Scope(blocked,blockedAccount,1,day,7);
            var healthyScope=new IntradayResultStore.Scope(healthy,healthyAccount,1,day,7);
            UUID blockedJob=intradayStore.plan(blockedScope).orElseThrow(),healthyJob=intradayStore.plan(healthyScope).orElseThrow();
            var due=AnalyticalJobService.latestNight(
                jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant(),
                new PeriodResolver.Policy(java.time.ZoneId.of(zone),1));
            LocalDate from=due.until().minusDays(7);
            var night=jobs.planNight(blocked,from);
            assertThat(night.state()).isEqualTo(AnalyticalJobRepository.PlanState.INSERTED);
            var claimedNight=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(blocked,from),1,300).orElseThrow();
            assertThat(jobs.block(claimedNight,AnalyticalJobRepository.Failure.SOURCE_INCOMPLETE)).isTrue();
            var claim=jobs.claimNext(UUID.randomUUID(),java.util.Map.of(),java.util.Set.of(blocked,healthy),1,300).orElseThrow();
            try{
                assertThat(claim.tenant()).isEqualTo(healthy);
                assertThat(claim.job()).isEqualTo(healthyJob);
                assertThat(intradayStore.execute(claim,healthyScope,healthyActor)).isEqualTo(AnalyticalJobService.RunResult.COMPLETED);
                assertThat(intradayStore.completed(claim,healthyScope,healthyActor).orElseThrow().quality()).isEqualTo("MISSING");
                assertThat(jobs.claimNext(UUID.randomUUID(),java.util.Map.of(),java.util.Set.of(blocked,healthy),1,300)).isEmpty();
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.int_intraday_result r JOIN crm.int_analytics_job_run j USING(tenant_id,job_id)
                    WHERE j.tenant_id=? AND j.job_id=? AND j.status='PENDING' AND r.acknowledged_at IS NULL
                    """,Integer.class,blocked,blockedJob)).isEqualTo(1);
            }finally{jobs.yieldProgress(claim);}
        }
    }

    @Test void schedulerTwoJvmConcurrentNightOraclePg() throws Exception {
        var instant=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant();
        String zone=AnalyticalJobService.latestNight(instant,new PeriodResolver.Policy(java.time.ZoneId.of("Etc/UTC"),1))
            .slot().plusSeconds(86400).isBefore(instant.plusSeconds(900))?"Asia/Almaty":"Etc/UTC";
        var first=ownerFacts(zone);var second=ownerFacts(zone);
        var tz=java.time.ZoneId.of(zone);
        LocalDate until=AnalyticalJobService.latestNight(
            jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant(),
            new PeriodResolver.Policy(tz,1)).until(),from=until.minusDays(10),historical=until.minusDays(2);
        var manager=context.getBean(org.springframework.transaction.PlatformTransactionManager.class);
        var history=new SalesReportMaterializationEvidence(context,jdbc,manager);
        UUID a=first.tenant(),b=second.tenant();
        for(UUID tenant:List.of(a,b)){
            UUID template=jdbc.queryForObject("SELECT id FROM crm.sales_order WHERE tenant_id=? ORDER BY created_at,id LIMIT 1",UUID.class,tenant);
            new org.springframework.transaction.support.TransactionTemplate(manager).executeWithoutResult(status->{
                if(tenant.equals(a)){
                    history.historicalOrder(tenant,template,historical,"KZT","40","60");
                    history.historicalOrder(tenant,template,historical,"KZT","200");
                }else history.historicalOrder(tenant,template,historical,"KZT","125");
            });
        }
        try{
            SchedulerParallelWorker.runPair(a,b,from);
            var lo=from.atStartOfDay(tz).toOffsetDateTime();var hi=until.atStartOfDay(tz).toOffsetDateTime();
            for(UUID tenant:List.of(a,b)){
                UUID generation=jdbc.queryForObject("""
                    SELECT j.generation_id FROM crm.int_analytics_job_run j JOIN crm.int_active_generation p
                        ON p.tenant_id=j.tenant_id AND p.generation_id=j.generation_id AND p.dim_proof_id=j.active_proof_id
                    WHERE j.tenant_id=? AND j.job_type='NIGHT' AND j.status='COMPLETED' AND j.from_day=? AND j.until_day=?
                        AND j.lease_owner IS NULL AND j.lease_until IS NULL AND j.cluster_slot IS NULL
                    """,UUID.class,tenant,from,until);
                BigDecimal oracle=jdbc.queryForObject("""
                    SELECT sum(l.quantity*l.unit_price_snapshot)
                    FROM crm.sales_order_line l JOIN crm.sales_order_status_event e
                        ON e.tenant_id=l.tenant_id AND e.order_id=l.order_id
                    WHERE l.tenant_id=? AND e.event_type='PLACED' AND e.occurred_at>=? AND e.occurred_at<?
                    """,BigDecimal.class,tenant,lo,hi);
                assertThat(oracle).isEqualByComparingTo(tenant.equals(a)?"300":"125");
                assertThat(jdbc.queryForObject("""
                    SELECT count(DISTINCT order_id) FROM crm.sales_order_status_event
                    WHERE tenant_id=? AND event_type='PLACED' AND occurred_at>=? AND occurred_at<?
                    """,Integer.class,tenant,lo,hi)).isEqualTo(tenant.equals(a)?2:1);
                BigDecimal l1Total=from.datesUntil(until).flatMap(d->l1.buckets(tenant,generation,d).stream())
                    .filter(bucket->bucket.metric()==MetricRegistry.Code.BOOKED_ORDER_AMOUNT)
                    .map(L1ProjectionService.Bucket::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
                assertThat(l1Total).isEqualByComparingTo(oracle);
                assertThat(jdbc.queryForObject("""
                    SELECT sum(amount) FROM crm.int_l2_contribution WHERE tenant_id=? AND generation_id=? AND stream_code='BOOKED'
                    """,BigDecimal.class,tenant,generation)).isEqualByComparingTo(oracle);
                assertThat(jdbc.queryForObject("""
                    SELECT sum(amount) FROM crm.int_l3_cell WHERE tenant_id=? AND generation_id=? AND stream_code='BOOKED' AND period_code='D'
                    """,BigDecimal.class,tenant,generation)).isEqualByComparingTo(oracle);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_projection_generation WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(1);
                UUID foreign=tenant.equals(a)?b:a;
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_projection_generation WHERE tenant_id=? AND generation_id=?",
                    Integer.class,foreign,generation)).isZero();
            }
        }finally{
            // Only after both children have exited: isolate a failed fixture.
            jdbc.update("""
                UPDATE crm.int_analytics_job_run SET status='PENDING',cluster_slot=NULL,lease_owner=NULL,lease_until=NULL
                WHERE tenant_id IN (?,?) AND status='RUNNING'
                """,a,b);
        }
    }

    @Test void schedulerIndependentJvmComputeReceiptCrashPg() throws Exception {
        var instant=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant();
        String zone=AnalyticalJobService.latestNight(instant,new PeriodResolver.Policy(java.time.ZoneId.of("Etc/UTC"),1))
            .slot().plusSeconds(86400).isBefore(instant.plusSeconds(900))?"Asia/Almaty":"Etc/UTC";
        var source=ownerFacts(zone);UUID tenant=source.tenant();
        var tz=java.time.ZoneId.of(zone);
        LocalDate until=AnalyticalJobService.latestNight(
            jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant(),
            new PeriodResolver.Policy(tz,1)).until(),from=until.minusDays(7),historical=until.minusDays(2);
        UUID template=jdbc.queryForObject("SELECT id FROM crm.sales_order WHERE tenant_id=? ORDER BY created_at,id LIMIT 1",UUID.class,tenant);
        var manager=context.getBean(org.springframework.transaction.PlatformTransactionManager.class);
        var history=new SalesReportMaterializationEvidence(context,jdbc,manager);
        new org.springframework.transaction.support.TransactionTemplate(manager).executeWithoutResult(status->
            history.historicalOrder(tenant,template,historical,"KZT","200"));
        UUID event=jdbc.queryForObject("""
            SELECT id FROM crm.sales_order_status_event WHERE tenant_id=? AND event_type='PLACED' AND occurred_at=?
            """,UUID.class,tenant,historical.atStartOfDay().plusHours(12).atOffset(java.time.ZoneOffset.UTC));
        UUID order=jdbc.queryForObject("SELECT order_id FROM crm.sales_order_status_event WHERE tenant_id=? AND id=?",UUID.class,tenant,event);
        var plan=jobs.planNight(tenant,from);
        assertThat(plan.state()).isEqualTo(AnalyticalJobRepository.PlanState.INSERTED);
        UUID generation=plan.generation();
        var scope=java.util.Map.of(tenant,from);
        String consumer=ProjectionKind.L1.consumer(generation);
        try{
            SchedulerComputeCrashWorker.run("before",91,tenant,from,plan.job(),event);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_fact_consumer_receipt WHERE tenant_id=? AND consumer_code=?
                  AND owner_module='SALES' AND source_kind='ORDER_PLACED' AND source_id=?
                """,Integer.class,tenant,consumer,event)).isZero();
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_l1_sales_contribution WHERE tenant_id=? AND generation_id=?
                  AND event_kind='ORDER_PLACED' AND order_id=?
                """,Integer.class,tenant,generation,order)).isZero();
            var previousReceipts=jdbc.queryForList("""
                SELECT consumer_code,owner_module,source_kind,source_id,digest FROM crm.int_fact_consumer_receipt
                WHERE tenant_id=? ORDER BY consumer_code,owner_module,source_kind,source_id
                """,tenant);
            assertThat(jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",
                String.class,tenant,plan.job())).isEqualTo("RUNNING");
            assertThat(l1.lifecycle(tenant,generation).state()).isEqualTo("BUILDING");
            SchedulerComputeCrashWorker.run("after",92,tenant,from,plan.job(),event);
            var receipts=jdbc.queryForList("""
                SELECT consumer_code,owner_module,source_kind,source_id,digest FROM crm.int_fact_consumer_receipt
                WHERE tenant_id=? ORDER BY consumer_code,owner_module,source_kind,source_id
                """,tenant);
            assertThat(receipts).containsAll(previousReceipts).hasSize(previousReceipts.size()+1);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_fact_consumer_receipt WHERE tenant_id=? AND consumer_code=?
                  AND owner_module='SALES' AND source_kind='ORDER_PLACED' AND source_id=?
                """,Integer.class,tenant,consumer,event)).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                SELECT booked_amount FROM crm.int_l1_sales_contribution WHERE tenant_id=? AND generation_id=?
                  AND event_kind='ORDER_PLACED' AND order_id=?
                """,BigDecimal.class,tenant,generation,order)).isEqualByComparingTo("200");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_active_generation WHERE tenant_id=?",Integer.class,tenant)).isZero();
            assertThat(jdbc.queryForObject("SELECT attempt_token FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",
                Long.class,tenant,plan.job())).isEqualTo(2L);
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(60);
            AnalyticalJobRepository.Claim resumed;
            for(;;){
                var next=jobs.claimNext(UUID.randomUUID(),scope,1,300);
                if(next.isPresent()){resumed=next.get();break;}
                if(System.nanoTime()>deadline)throw new AssertionError("compute crash takeover timed out");
                Thread.sleep(100);
            }
            assertThat(resumed.job()).isEqualTo(plan.job());
            assertThat(resumed.generation()).isEqualTo(generation);
            assertThat(resumed.token()).isEqualTo(3L);
            var limits=new AnalyticalJobService.Limits(1,300,100,128);
            var outcome=jobService.runNight(resumed,limits);
            for(int i=0;i<40&&outcome==AnalyticalJobService.RunResult.YIELDED;i++){
                Thread.sleep(1100);
                outcome=jobService.runNext(UUID.randomUUID(),scope,limits);
            }
            assertThat(outcome).isEqualTo(AnalyticalJobService.RunResult.COMPLETED);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_fact_consumer_receipt WHERE tenant_id=? AND consumer_code=?
                  AND owner_module='SALES' AND source_kind='ORDER_PLACED' AND source_id=?
                """,Integer.class,tenant,consumer,event)).isEqualTo(1);
            assertThat(jdbc.queryForList("""
                SELECT consumer_code,owner_module,source_kind,source_id,digest FROM crm.int_fact_consumer_receipt
                WHERE tenant_id=? ORDER BY consumer_code,owner_module,source_kind,source_id
                """,tenant)).containsAll(receipts);
            assertThat(jdbc.queryForObject("""
                SELECT sum(amount) FROM crm.int_l3_cell WHERE tenant_id=? AND generation_id=? AND stream_code='BOOKED' AND period_code='D'
                """,BigDecimal.class,tenant,generation)).isEqualByComparingTo("200");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_projection_generation WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_analytics_job_run j JOIN crm.int_active_generation a
                    ON a.tenant_id=j.tenant_id AND a.generation_id=j.generation_id AND a.dim_proof_id=j.active_proof_id
                WHERE j.tenant_id=? AND j.job_id=? AND j.status='COMPLETED'
                """,Integer.class,tenant,plan.job())).isEqualTo(1);
        }finally{
            jdbc.update("""
                UPDATE crm.int_analytics_job_run SET status='PENDING',cluster_slot=NULL,lease_owner=NULL,lease_until=NULL
                WHERE tenant_id=? AND job_id=? AND status='RUNNING'
                """,tenant,plan.job());
        }
    }

    @Test void schedulerMixedNightIntradayBoundedWorkloadPg() throws Exception {
        String zone=currentIntradayZone();
        var tz=java.time.ZoneId.of(zone);
        UUID a=ownerFacts(zone).tenant(),b=ownerFacts(zone).tenant();
        UUID c=ownerFacts(zone).tenant(),d=ownerFacts(zone,false).tenant();
        LocalDate until=AnalyticalJobService.latestNight(
            jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant(),
            new PeriodResolver.Policy(tz,1)).until(),from=until.minusDays(7),historical=until.minusDays(2);
        var manager=context.getBean(org.springframework.transaction.PlatformTransactionManager.class);
        var history=new SalesReportMaterializationEvidence(context,jdbc,manager);
        for(UUID tenant:List.of(a,b)){
            UUID template=jdbc.queryForObject("SELECT id FROM crm.sales_order WHERE tenant_id=? ORDER BY created_at,id LIMIT 1",UUID.class,tenant);
            new org.springframework.transaction.support.TransactionTemplate(manager).executeWithoutResult(status->
                history.historicalOrder(tenant,template,historical,"KZT",tenant.equals(a)?"300":"125"));
        }
        var pilot=java.util.Map.of(a,from,b,from);
        for(UUID tenant:pilot.keySet())
            assertThat(jobs.planNight(tenant,from).state()).isEqualTo(AnalyticalJobRepository.PlanState.INSERTED);
        try(var issuer=new kz.rm.iam.JourneySignedActorFixture()){
            UUID ca=serviceMember(c,issuer),da=serviceMember(d,issuer);
            var actors=java.util.Map.of(c,issuer.resolveService(jdbc,users,ca,kz.rm.iam.JourneySignedActorFixture.ServiceToken.VALID),
                d,issuer.resolveService(jdbc,users,da,kz.rm.iam.JourneySignedActorFixture.ServiceToken.VALID));
            LocalDate day=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).atZoneSameInstant(tz).toLocalDate();
            var intra=java.util.Map.of(c,new IntradayResultStore.Scope(c,ca,1,day,7),
                d,new IntradayResultStore.Scope(d,da,1,day,7));
            for(var scope:intra.values())assertThat(intradayStore.plan(scope)).isPresent();
            var limits=new AnalyticalJobService.Limits(2,300,1,2);
            var start=new java.util.concurrent.CountDownLatch(1);
            var samples=new java.util.concurrent.ConcurrentLinkedQueue<Long>();
            var nightSteps=new java.util.concurrent.atomic.AtomicInteger();
            var intradaySteps=new java.util.concurrent.atomic.AtomicInteger();
            var yields=new java.util.concurrent.atomic.AtomicInteger();
            var completed=new java.util.concurrent.atomic.AtomicInteger();
            var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(180);
            java.util.concurrent.Callable<Void> work=()->{
                UUID worker=UUID.randomUUID();
                start.await();
                while(completed.get()<4){
                    if(System.nanoTime()>deadline)throw new AssertionError("mixed workload timed out");
                    var next=jobService.claimNext(worker,pilot,intra.keySet(),limits);
                    if(next.isEmpty()){Thread.sleep(100);continue;}
                    var claim=next.orElseThrow();
                    assertThat(claim.slot()).isBetween(1,2);
                    long began=System.nanoTime();
                    AnalyticalJobService.RunResult result;
                    if(claim.type().equals("NIGHT")){
                        assertThat(pilot).containsKey(claim.tenant());
                        nightSteps.incrementAndGet();
                        result=jobService.runNight(claim,limits);
                    }else{
                        assertThat(claim.type()).isEqualTo("INTRADAY");
                        assertThat(intra).containsKey(claim.tenant());
                        intradaySteps.incrementAndGet();
                        result=intradayStore.execute(claim,intra.get(claim.tenant()),actors.get(claim.tenant()));
                    }
                    samples.add(java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-began));
                    assertThat(result).isIn(AnalyticalJobService.RunResult.YIELDED,AnalyticalJobService.RunResult.COMPLETED);
                    if(result==AnalyticalJobService.RunResult.COMPLETED)completed.incrementAndGet();
                    else yields.incrementAndGet();
                }
                return null;
            };
            try{
                var first=pool.submit(work);var second=pool.submit(work);start.countDown();
                first.get(190,java.util.concurrent.TimeUnit.SECONDS);
                second.get(190,java.util.concurrent.TimeUnit.SECONDS);
            }finally{
                start.countDown();pool.shutdownNow();
                if(!pool.awaitTermination(30,java.util.concurrent.TimeUnit.SECONDS))
                    throw new AssertionError("mixed workers did not terminate");
            }
            assertThat(completed.get()).isEqualTo(4);
            assertThat(intradaySteps.get()).isEqualTo(2);
            assertThat(yields.get()).isPositive();
            assertThat(nightSteps.get()).isGreaterThan(2);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id IN (?,?,?,?)
                  AND status='COMPLETED' AND lease_owner IS NULL AND lease_until IS NULL AND cluster_slot IS NULL
                """,Integer.class,a,b,c,d)).isEqualTo(4);
            for(UUID tenant:List.of(a,b)){
                UUID gen=jdbc.queryForObject("SELECT generation_id FROM crm.int_active_generation WHERE tenant_id=? AND projection_code='L3'",UUID.class,tenant);
                assertThat(jdbc.queryForObject("""
                    SELECT sum(amount) FROM crm.int_l3_cell WHERE tenant_id=? AND generation_id=? AND stream_code='BOOKED' AND period_code='D'
                    """,BigDecimal.class,tenant,gen)).isEqualByComparingTo(tenant.equals(a)?"300":"125");
            }
            for(UUID tenant:List.of(c,d)){
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_active_generation WHERE tenant_id=?",Integer.class,tenant)).isZero();
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.int_intraday_result WHERE tenant_id=? AND acknowledged_at IS NOT NULL
                    """,Integer.class,tenant)).isEqualTo(1);
            }
            var ordered=samples.stream().sorted().toList();
            System.out.println("RM_SCHEDULER_MIXED_WORKLOAD steps="+ordered.size()+" night="+nightSteps.get()
                +" intraday="+intradaySteps.get()+" yields="+yields.get()+" p95Ms="
                +ordered.get((int)Math.ceil(ordered.size()*0.95)-1)+" maxMs="+ordered.getLast());
        }
    }

    @Test void schedulerIndependentJvmClaimL2L3CrashPg() throws Exception {
        var source=ownerFacts("Etc/UTC");
        UUID tenant=source.tenant();
        var now=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant();
        LocalDate until=AnalyticalJobService.latestNight(now,new PeriodResolver.Policy(java.time.ZoneId.of("Etc/UTC"),1))
            .until(),from=until.minusDays(7),day=until.minusDays(2);
        UUID template=jdbc.queryForObject("SELECT id FROM crm.sales_order WHERE tenant_id=? ORDER BY created_at,id LIMIT 1",UUID.class,tenant);
        var manager=context.getBean(org.springframework.transaction.PlatformTransactionManager.class);
        var history=new SalesReportMaterializationEvidence(context,jdbc,manager);
        new org.springframework.transaction.support.TransactionTemplate(manager).executeWithoutResult(status->
            history.historicalOrder(tenant,template,day,"KZT","225"));
        UUID event=jdbc.queryForObject("""
            SELECT id FROM crm.sales_order_status_event WHERE tenant_id=? AND event_type='PLACED' AND occurred_at=?
            """,UUID.class,tenant,day.atStartOfDay().plusHours(12).atOffset(java.time.ZoneOffset.UTC));
        UUID order=jdbc.queryForObject("SELECT order_id FROM crm.sales_order_status_event WHERE tenant_id=? AND id=?",UUID.class,tenant,event);
        var plan=jobs.planNight(tenant,from);
        assertThat(plan.state()).isEqualTo(AnalyticalJobRepository.PlanState.INSERTED);
        UUID job=plan.job(),gen=plan.generation();
        var pilot=java.util.Map.of(tenant,from);
        try{
            SchedulerPhaseCrashWorker.run("claim",false,tenant,from,job,gen,event,order,day);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=? AND status='PENDING'
                  AND attempt_token=0 AND attempts=0 AND lease_owner IS NULL AND lease_until IS NULL AND cluster_slot IS NULL
                """,Integer.class,tenant,job)).isEqualTo(1);
            SchedulerPhaseCrashWorker.run("claim",true,tenant,from,job,gen,event,order,day);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=? AND status='RUNNING'
                  AND attempt_token=1 AND attempts=1 AND lease_owner IS NOT NULL AND cluster_slot=1
                """,Integer.class,tenant,job)).isEqualTo(1);
            var prepared=awaitSchedulerPhaseClaim(pilot);
            assertThat(prepared.token()).isEqualTo(2L);
            assertThat(prepared.generation()).isEqualTo(gen);
            l1.open(tenant,gen,prepared.calendar(),prepared.from(),prepared.until());
            l1.advance(tenant,gen,100);
            var l2=context.getBean(L2ProjectionService.class);
            l2.open(tenant,gen);
            assertThat(jobs.yieldProgress(prepared)).isTrue();

            SchedulerPhaseCrashWorker.run("l2",false,tenant,from,job,gen,event,order,day);
            assertThat(phaseL2Receipt(tenant,gen,event)).isZero();
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_l2_contribution WHERE tenant_id=? AND generation_id=? AND stream_code='BOOKED' AND order_id=?
                """,Integer.class,tenant,gen,order)).isZero();
            long dirty=jdbc.queryForObject("SELECT dirty_revision FROM crm.int_dim_revision WHERE tenant_id=? AND generation_id=?",Long.class,tenant,gen);
            SchedulerPhaseCrashWorker.run("l2",true,tenant,from,job,gen,event,order,day);
            assertThat(phaseL2Receipt(tenant,gen,event)).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                SELECT sum(amount) FROM crm.int_l2_contribution WHERE tenant_id=? AND generation_id=? AND stream_code='BOOKED' AND order_id=?
                """,BigDecimal.class,tenant,gen,order)).isEqualByComparingTo("225");
            assertThat(jdbc.queryForObject("SELECT dirty_revision FROM crm.int_dim_revision WHERE tenant_id=? AND generation_id=?",Long.class,tenant,gen))
                .isGreaterThan(dirty);
            var rollupClaim=awaitSchedulerPhaseClaim(pilot);
            assertThat(rollupClaim.token()).isEqualTo(5L);
            l2.advance(tenant,gen,100);
            assertThat(jobs.yieldProgress(rollupClaim)).isTrue();

            SchedulerPhaseCrashWorker.run("l3",false,tenant,from,job,gen,event,order,day);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_l3_period WHERE tenant_id=? AND generation_id=? AND period_code='D' AND from_day=?
                """,Integer.class,tenant,gen,day)).isZero();
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_l3_cell WHERE tenant_id=? AND generation_id=? AND period_code='D' AND from_day=?
                """,Integer.class,tenant,gen,day)).isZero();
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_l3_cell_order WHERE tenant_id=? AND generation_id=? AND period_code='D' AND from_day=?
                """,Integer.class,tenant,gen,day)).isZero();
            SchedulerPhaseCrashWorker.run("l3",true,tenant,from,job,gen,event,order,day);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_l3_period p JOIN crm.int_dim_revision r USING(tenant_id,generation_id)
                WHERE p.tenant_id=? AND p.generation_id=? AND p.period_code='D' AND p.from_day=?
                  AND p.refreshed_revision=r.dirty_revision
                """,Integer.class,tenant,gen,day)).isEqualTo(1);
            var cells=jdbc.queryForList("""
                SELECT cell_id,amount,distinct_orders FROM crm.int_l3_cell
                WHERE tenant_id=? AND generation_id=? AND period_code='D' AND from_day=? ORDER BY cell_id
                """,tenant,gen,day);
            assertThat(cells).isNotEmpty();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_active_generation WHERE tenant_id=?",Integer.class,tenant)).isZero();
            var finalClaim=awaitSchedulerPhaseClaim(pilot);
            assertThat(finalClaim.token()).isEqualTo(8L);
            var limits=new AnalyticalJobService.Limits(1,300,100,128);
            var result=jobService.runNight(finalClaim,limits);
            for(int i=0;i<20&&result==AnalyticalJobService.RunResult.YIELDED;i++){
                Thread.sleep(1100);result=jobService.runNext(UUID.randomUUID(),pilot,limits);
            }
            assertThat(result).isEqualTo(AnalyticalJobService.RunResult.COMPLETED);
            assertThat(jdbc.queryForList("""
                SELECT cell_id,amount,distinct_orders FROM crm.int_l3_cell
                WHERE tenant_id=? AND generation_id=? AND period_code='D' AND from_day=? ORDER BY cell_id
                """,tenant,gen,day)).isEqualTo(cells);
            assertThat(phaseL2Receipt(tenant,gen,event)).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                SELECT sum(amount) FROM crm.int_l3_cell WHERE tenant_id=? AND generation_id=? AND stream_code='BOOKED' AND period_code='D'
                """,BigDecimal.class,tenant,gen)).isEqualByComparingTo("225");
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_analytics_job_run j JOIN crm.int_active_generation a
                  ON a.tenant_id=j.tenant_id AND a.generation_id=j.generation_id AND a.dim_proof_id=j.active_proof_id
                WHERE j.tenant_id=? AND j.job_id=? AND j.status='COMPLETED'
                """,Integer.class,tenant,job)).isEqualTo(1);
        }finally{
            jdbc.update("""
                UPDATE crm.int_analytics_job_run SET status='PENDING',cluster_slot=NULL,lease_owner=NULL,lease_until=NULL
                WHERE tenant_id=? AND job_id=? AND status='RUNNING'
                """,tenant,job);
        }
    }
    private int phaseL2Receipt(UUID tenant,UUID generation,UUID event){
        return jdbc.queryForObject("""
            SELECT count(*) FROM crm.int_fact_consumer_receipt WHERE tenant_id=? AND consumer_code=?
              AND owner_module='SALES' AND source_kind='ORDER_PLACED' AND source_id=?
            """,Integer.class,tenant,ProjectionKind.L2.consumer(generation),event);
    }
    private AnalyticalJobRepository.Claim awaitSchedulerPhaseClaim(java.util.Map<UUID,LocalDate> pilot) throws Exception{
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(60);
        UUID worker=UUID.randomUUID();
        for(;;){
            var next=jobs.claimNext(worker,pilot,1,300);
            if(next.isPresent())return next.get();
            if(System.nanoTime()>deadline)throw new AssertionError("phase takeover timeout");
            Thread.sleep(100);
        }
    }

    @Test void schedulerTwoJvmMixedQueuePg() throws Exception {
        String zone=currentIntradayZone();
        var tz=java.time.ZoneId.of(zone);
        UUID a=ownerFacts(zone).tenant(),b=ownerFacts(zone).tenant();
        UUID c=ownerFacts(zone).tenant(),d=ownerFacts(zone,false).tenant();
        LocalDate until=AnalyticalJobService.latestNight(
            jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).toInstant(),
            new PeriodResolver.Policy(tz,1)).until(),from=until.minusDays(7),historical=until.minusDays(2);
        var manager=context.getBean(org.springframework.transaction.PlatformTransactionManager.class);
        var history=new SalesReportMaterializationEvidence(context,jdbc,manager);
        for(UUID tenant:List.of(a,b)){
            UUID template=jdbc.queryForObject("SELECT id FROM crm.sales_order WHERE tenant_id=? ORDER BY created_at,id LIMIT 1",UUID.class,tenant);
            new org.springframework.transaction.support.TransactionTemplate(manager).executeWithoutResult(status->
                history.historicalOrder(tenant,template,historical,"KZT",tenant.equals(a)?"375":"125"));
            assertThat(jobs.planNight(tenant,from).state()).isEqualTo(AnalyticalJobRepository.PlanState.INSERTED);
        }
        UUID ca,da;
        try(var issuer=new kz.rm.iam.JourneySignedActorFixture()){
            ca=serviceMember(c,issuer);da=serviceMember(d,issuer);
        }
        LocalDate day=jdbc.queryForObject("SELECT clock_timestamp()",OffsetDateTime.class).atZoneSameInstant(tz).toLocalDate();
        var cs=new IntradayResultStore.Scope(c,ca,1,day,7);
        var ds=new IntradayResultStore.Scope(d,da,1,day,7);
        assertThat(intradayStore.plan(cs)).isPresent();assertThat(intradayStore.plan(ds)).isPresent();
        try{
            SchedulerMixedProcessWorker.runPair(a,b,from,c,ca,d,da,day);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id IN (?,?,?,?)
                  AND status='COMPLETED' AND lease_owner IS NULL AND lease_until IS NULL AND cluster_slot IS NULL
                """,Integer.class,a,b,c,d)).isEqualTo(4);
            assertThat(jdbc.queryForObject("""
                SELECT min(attempt_token) FROM crm.int_analytics_job_run WHERE tenant_id IN (?,?) AND job_type='NIGHT'
                """,Long.class,a,b)).isGreaterThan(2L);
            for(UUID tenant:List.of(a,b)){
                UUID gen=jdbc.queryForObject("""
                    SELECT j.generation_id FROM crm.int_analytics_job_run j JOIN crm.int_active_generation p
                      ON p.tenant_id=j.tenant_id AND p.generation_id=j.generation_id AND p.dim_proof_id=j.active_proof_id
                    WHERE j.tenant_id=? AND j.status='COMPLETED'
                    """,UUID.class,tenant);
                BigDecimal oracle=jdbc.queryForObject("""
                    SELECT sum(l.quantity*l.unit_price_snapshot) FROM crm.sales_order_line l
                    JOIN crm.sales_order_status_event e ON e.tenant_id=l.tenant_id AND e.order_id=l.order_id
                    WHERE l.tenant_id=? AND e.event_type='PLACED' AND e.occurred_at>=? AND e.occurred_at<?
                    """,BigDecimal.class,tenant,from.atStartOfDay(tz).toOffsetDateTime(),until.atStartOfDay(tz).toOffsetDateTime());
                assertThat(oracle).isEqualByComparingTo(tenant.equals(a)?"375":"125");
                assertThat(jdbc.queryForObject("""
                    SELECT sum(amount) FROM crm.int_l3_cell WHERE tenant_id=? AND generation_id=? AND stream_code='BOOKED' AND period_code='D'
                    """,BigDecimal.class,tenant,gen)).isEqualByComparingTo(oracle);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_projection_generation WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(1);
            }
            for(UUID tenant:List.of(c,d)){
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_active_generation WHERE tenant_id=?",Integer.class,tenant)).isZero();
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.int_intraday_result WHERE tenant_id=? AND acknowledged_at IS NOT NULL
                    """,Integer.class,tenant)).isEqualTo(1);
            }
            try(var issuer=new kz.rm.iam.JourneySignedActorFixture()){
                var actual=intradayStore.latest(cs,issuer.resolveService(jdbc,users,ca,kz.rm.iam.JourneySignedActorFixture.ServiceToken.VALID)).orElseThrow();
                var missing=intradayStore.latest(ds,issuer.resolveService(jdbc,users,da,kz.rm.iam.JourneySignedActorFixture.ServiceToken.VALID)).orElseThrow();
                assertThat(actual.value()).isEqualTo(2L);assertThat(actual.quality()).isEqualTo("PARTIAL");
                assertThat(missing.value()).isNull();assertThat(missing.quality()).isEqualTo("MISSING");
            }
        }finally{
            // Children have exited before isolated fixture cleanup.
            jdbc.update("""
                UPDATE crm.int_analytics_job_run SET status='PENDING',cluster_slot=NULL,lease_owner=NULL,lease_until=NULL
                WHERE tenant_id IN (?,?,?,?) AND status='RUNNING'
                """,a,b,c,d);
        }
    }
}
