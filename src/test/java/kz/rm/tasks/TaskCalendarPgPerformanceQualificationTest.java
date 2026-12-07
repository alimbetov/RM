package kz.rm.tasks;

import kz.rm.iam.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;
import java.time.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.assertj.core.api.Assertions.*;
import static kz.rm.tasks.TaskCalendarQueryService.*;
import static kz.rm.tasks.TaskTimingSnapshot.Timeliness.*;

@SpringBootTest
@Import({TaskTimingCompletionQualificationTest.ClockConfig.class,TaskRadarSqlFailureQualificationTest.ProbeConfig.class})
class TaskCalendarPgPerformanceQualificationTest {
    private static final Instant BASE=Instant.parse("2026-11-01T00:00:00Z");
    private static final Instant CUT=BASE.plusSeconds(10*86400);
    private static final boolean R6=Boolean.getBoolean("rm.radar.r6.performance");
    private static final boolean DEBUG=R6&&Boolean.getBoolean("rm.radar.r6.debug");
    private static final boolean BISECT=Boolean.getBoolean("rm.radar.bisect");
    // Owner-approved: ordinary push qualifies bounded/reference paths;
    // full indexed saturation is explicitly requested by manual CI.
    private static final String R6_MODE=System.getProperty("rm.radar.r6.mode","full");
    private static final Path REPORT=Path.of(BISECT?"target/radar-bisect":R6?"target/radar-r6-performance":"target/radar-calendar-performance");
    private static final int COMMANDS_PER_BLOCK=3000, MIN_OVERLAPPING_READS=100;
    // Owner-approved 2026-12-07: indexed R6 only; canonical gate remains 10%.
    private static final double R6_INDEXED_MAX_WRITER_DEGRADATION_PERCENT=15.0;
    @Autowired TaskTimingCompletionQualificationTest.MutableClock clock;
    @Autowired TaskService tasks;
    @Autowired TaskCalendarQueryService calendar;
    @Autowired UserAccountRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired ReportingHierarchyService hierarchy;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired TaskTimingProjectionWriter writer;
    @Autowired TaskTimingProjectionBackfill backfill;
    @Autowired TaskTimingProjectionReconciliation reconciliation;
    @Autowired TenantAuthorization readAuthorization;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    private SignedJwtTestAuthority authority;

    @BeforeEach void startAuthority() throws Exception { authority=SignedJwtTestAuthority.start(); }
    @AfterEach void closeAuthority() { if(authority!=null)authority.close(); }

    // Keep fixture identity IDs separate from expiring, request-scoped
    // principals. Reauthenticate through the real signed-token resolver
    // outside measured service calls; never extend production token TTL.
    private final class Tenant {
        private final UUID id,managerId,staffId;
        private final Principal manager,staff;
        Tenant(UUID id,UUID managerId,UUID staffId){
            this.id=id;this.managerId=managerId;this.staffId=staffId;
            this.manager=new Principal(managerId);this.staff=new Principal(staffId);
        }
        UUID id(){return id;}
        UUID managerId(){return managerId;}
        UUID staffId(){return staffId;}
        VerifiedActor manager(){return manager.current();}
        VerifiedActor staff(){return staff.current();}
    }
    private final class Principal {
        private final UUID id;
        private VerifiedActor actor;
        private Instant refreshAt=Instant.EPOCH;
        Principal(UUID id){this.id=id;}
        synchronized VerifiedActor current(){
            if(actor==null||!Instant.now().isBefore(refreshAt)){
                Instant mintedAt=Instant.now();
                try{actor=verified(id);}
                catch(Exception failure){throw new AssertionError("Signed fixture reauthentication failed",failure);}
                assertThat(actor.userId()).isEqualTo(id);
                refreshAt=mintedAt.plusSeconds(240);
            }
            return actor;
        }
    }
    private VerifiedActor verified(UUID user) throws Exception {
        String subject=jdbc.queryForObject("SELECT external_subject FROM public.iam_user_account WHERE id=?",String.class,user);
        return new OidcActorResolver(authority.decoder(),users).resolve(authority.access(subject));
    }
    private Tenant tenant() throws Exception {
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
        return new Tenant(tenant,manager,staff);
    }


    private TaskService.Task create(Tenant t,Instant due) {
        return tasks.create(t.manager(),t.id(),"Review order",t.staffId(),due,
            "radar-"+UUID.randomUUID());
    }
    private List<UUID> ids(TaskOverdueQueryService.OverdueSignalPage p) {
        return p.items().stream().map(TaskOverdueQueryService.OverdueSignal::taskId).toList();
    }




    @BeforeEach void dedicatedPg()throws Exception{
        Assumptions.assumeTrue(Boolean.getBoolean("rm.radar.f2.performance"),"dedicated calendar workload");
        clock.at(CUT);
        assertThat(dataSource).isInstanceOf(RadarSqlProbe.Wrapped.class);
        try(var c=dataSource.getConnection()){
            assertThat(c.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
            assertThat(c.getMetaData().getDatabaseMajorVersion()).isEqualTo(17);
        }
        Files.createDirectories(REPORT);
        Files.writeString(REPORT.resolve("environment.txt"),
            "postgres="+jdbc.queryForObject("SELECT version()",String.class)+"\n"+
            "shared_buffers="+jdbc.queryForObject("SHOW shared_buffers",String.class)+"\n"+
            "work_mem="+jdbc.queryForObject("SHOW work_mem",String.class)+"\n"+
            "processors="+Runtime.getRuntime().availableProcessors()+"\n"+
            "java="+System.getProperty("java.version")+"\n"+
            "warmup=10; samplesPerReadVariant=50; synthetic canonical event chains; warm CI only\n");
    }
    private record Population(Tenant dense,Tenant sparse,int total){}
    private void seed(Tenant t,int count,boolean dense){
        // Stable synthetic histories, not business records. Every visible completed
        // task has CREATED, STARTED, DUE_DATE_CHANGED, COMPLETED; archived adds ARCHIVED.
        // Some tasks are hidden, some have no due, some are legacy missing history.
        int n=jdbc.update("""
            WITH p AS (SELECT CAST(? AS uuid) tenant,CAST(? AS uuid) staff,
                CAST(? AS uuid) manager,CAST(? AS timestamptz) base,CAST(? AS integer) n)
            INSERT INTO crm.task_item(tenant_id,id,assignee_user_id,created_by,status,due_at,created_at,row_version,title)
            SELECT tenant,md5(tenant::text||':'||g::text)::uuid,
                CASE WHEN g%17=0 THEN manager ELSE staff END,manager,
                CASE WHEN g%19=0 THEN 'ARCHIVED' WHEN g%5=0 THEN 'COMPLETED'
                     WHEN g%7=0 THEN 'IN_PROGRESS' ELSE 'OPEN' END,
                CASE WHEN g%23=0 AND g%19<>0 AND g%5<>0 THEN NULL
                     ELSE base+INTERVAL '2 days'+(g%3600)*INTERVAL '1 second' END,
                base,CASE WHEN g%19=0 THEN 4 WHEN g%5=0 THEN 3 WHEN g%7=0 THEN 1 ELSE 0 END,'Review order'
            FROM p CROSS JOIN LATERAL generate_series(1,p.n) AS g
            """,t.id(),t.staffId(),t.managerId(),java.sql.Timestamp.from(BASE),count);
        assertThat(n).isEqualTo(count);
        jdbc.update("""
            WITH p AS (SELECT CAST(? AS uuid) tenant,CAST(? AS timestamptz) base,CAST(? AS integer) n,CAST(? AS boolean) dense),
            rows AS (SELECT t.*,g,p.base,p.dense FROM p CROSS JOIN LATERAL generate_series(1,p.n) AS g
                     JOIN crm.task_item t ON t.tenant_id=p.tenant AND t.id=md5(p.tenant::text||':'||g::text)::uuid)
            INSERT INTO crm.task_event(tenant_id,id,task_id,actor_user_id,action_code,from_state,to_state,
                previous_version,new_version,occurred_at,previous_due_at,next_due_at)
            SELECT r.tenant_id,md5(r.id::text||':event:'||v::text)::uuid,r.id,r.created_by,
                CASE v WHEN 0 THEN 'CREATED' WHEN 1 THEN 'STARTED' WHEN 2 THEN 'DUE_DATE_CHANGED'
                       WHEN 3 THEN 'COMPLETED' ELSE 'ARCHIVED' END,
                CASE v WHEN 0 THEN NULL WHEN 1 THEN 'OPEN' WHEN 4 THEN 'COMPLETED' ELSE 'IN_PROGRESS' END,
                CASE v WHEN 0 THEN 'OPEN' WHEN 3 THEN 'COMPLETED' WHEN 4 THEN 'ARCHIVED' ELSE 'IN_PROGRESS' END,
                CASE WHEN v=0 THEN NULL ELSE v-1 END,v,
                CASE v WHEN 0 THEN r.base WHEN 1 THEN r.base+INTERVAL '1 hour'
                       WHEN 2 THEN r.base+INTERVAL '2 hours'
                       WHEN 3 THEN r.base+CASE WHEN (r.dense AND r.g%3<>0) OR (NOT r.dense AND (r.g%101=1 OR (? AND r.g%37=1)))
                                              THEN INTERVAL '12 hours' ELSE INTERVAL '3 days' END
                       ELSE r.base+INTERVAL '4 days' END,
                CASE WHEN v=2 THEN r.due_at-INTERVAL '1 day' ELSE NULL END,
                CASE WHEN v=2 THEN r.due_at ELSE NULL END
            FROM rows r CROSS JOIN LATERAL generate_series(0,r.row_version) AS v
            WHERE r.g%29<>0 OR ?
            """,t.id(),java.sql.Timestamp.from(BASE),count,dense,R6,R6);
    }
    private Population populate(int n)throws Exception{
        var dense=tenant();var sparse=tenant();seed(dense,n/2,true);seed(sparse,n-n/2,false);
        jdbc.execute("ANALYZE crm.task_item");jdbc.execute("ANALYZE crm.task_event");
        long rows=jdbc.queryForObject("SELECT count(*) FROM crm.task_item WHERE tenant_id IN (?,?)",Long.class,dense.id(),sparse.id());
        long events=jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id IN (?,?)",Long.class,dense.id(),sparse.id());
        assertThat(rows).isEqualTo(n);assertThat(events).isGreaterThan(n);
        Files.writeString(REPORT.resolve("fixture-"+n+".txt"),"tasks="+rows+"; events="+events+"; wholeTableTasks="+
            jdbc.queryForObject("SELECT count(*) FROM crm.task_item",Long.class)+"; wholeTableEvents="+
            jdbc.queryForObject("SELECT count(*) FROM crm.task_event",Long.class)+"\n");
        return new Population(dense,sparse,n);
    }
    private Filter filter(boolean completed){
        return new Filter(Perspective.MINE_ASSIGNED,completed?Set.of(TaskState.COMPLETED,TaskState.ARCHIVED):null,
            completed?Set.of(EARLY_50):null,completed?DateBasis.COMPLETED:DateBasis.DUE,
            LocalDate.of(2026,11,1),LocalDate.of(2026,12,1),"UTC",false);
    }
    private Page page(Tenant t,Filter f,int limit,Cursor c){return calendar.listMine(t.staff(),t.id(),f,limit,c);}
    private record Expected(UUID id,Instant date,long version,String state,Instant original){}
    private List<Expected> oracle(Tenant t,boolean completed,int limit,Cursor cursor){
        // Independent simpler query, for the known canonical fixture distribution.
        String date=completed?"e.occurred_at":"t.due_at";
        String sql="SELECT t.id,"+date+",t.row_version,t.status,"+
            "CASE WHEN d.new_version IS NOT NULL AND c.new_version IS NOT NULL THEN d.previous_due_at "+
            "WHEN c.new_version IS NOT NULL AND t.row_version<2 THEN t.due_at ELSE NULL END "+
            "FROM crm.task_item t LEFT JOIN crm.task_event c ON c.tenant_id=t.tenant_id AND c.task_id=t.id AND c.new_version=0 "+
            "LEFT JOIN crm.task_event d ON d.tenant_id=t.tenant_id AND d.task_id=t.id AND d.action_code='DUE_DATE_CHANGED' "+
            "LEFT JOIN crm.task_event e ON e.tenant_id=t.tenant_id AND e.task_id=t.id AND e.action_code='COMPLETED' "+
            "WHERE t.tenant_id=? AND t.assignee_user_id=? "+
            (completed?"AND t.status IN ('COMPLETED','ARCHIVED') AND e.occurred_at<=t.created_at+(t.due_at-t.created_at)/2 ":"AND t.status<>'ARCHIVED' ")+
            "AND "+date+">=? AND "+date+"<? "+
            (cursor==null?"":"AND ("+date+">? OR ("+date+"=? AND t.id>?)) ")+" ORDER BY "+date+",t.id LIMIT ?";
        List<Object> args=new ArrayList<>(List.of(t.id(),t.staffId(),java.sql.Timestamp.from(BASE),java.sql.Timestamp.from(BASE.plusSeconds(30*86400))));
        if(cursor!=null){args.add(java.sql.Timestamp.from(cursor.lastDate()));args.add(java.sql.Timestamp.from(cursor.lastDate()));args.add(cursor.lastTaskId());}
        args.add(limit+1);
        return jdbc.query(sql,(rs,n)->new Expected(rs.getObject(1,UUID.class),rs.getTimestamp(2).toInstant(),rs.getLong(3),rs.getString(4),
            rs.getTimestamp(5)==null?null:rs.getTimestamp(5).toInstant()),args.toArray());
    }
    private void compare(Tenant t,boolean completed,int limit,Cursor cursor,Page p){
        var expected=oracle(t,completed,limit,cursor);
        assertThat(p.items().stream().map(i->new Expected(i.timing().taskId(),i.selectedDate(),i.timing().sourceVersion(),
            i.timing().state().name(),i.timing().originalDueAt())).toList())
            .containsExactlyElementsOf(expected.subList(0,Math.min(limit,expected.size())));
        assertThat(p.hasMore()).isEqualTo(expected.size()>limit);
        assertThat(p.nextCursor()!=null).isEqualTo(p.hasMore());
    }
    private void explain(Tenant t,Page p,int limit,Cursor cursor,String label)throws Exception{
        var q=TaskCalendarQueryService.prepareQuery(true,p.appliedFilter(),
            p.evaluatedAt(),t.id(),t.staffId(),limit,cursor);
        String plan=jdbc.query("EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) "+q.sql(),q.bind(),
            rs->{if(!rs.next())throw new IllegalStateException("no plan");return rs.getString(1);});
        assertThat(plan).contains("Execution Time","Shared Hit Blocks");
        Files.writeString(REPORT.resolve(label+"-plan.json"),plan);
        if(p.appliedFilter().dateBasis()==DateBasis.COMPLETED){
            var reference=TaskCalendarQueryService.prepareQuery(true,false,p.appliedFilter(),
                p.evaluatedAt(),t.id(),t.staffId(),limit,cursor);
            String referencePlan=jdbc.query("EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) "+reference.sql(),reference.bind(),
                rs->{if(!rs.next())throw new IllegalStateException("no reference plan");return rs.getString(1);});
            assertThat(referencePlan).contains("Execution Time","Shared Hit Blocks");
            Files.writeString(REPORT.resolve(label+"-reference-plan.json"),referencePlan);
        }
    }
    private static double p(List<Long> values,double q){
        assertThat(values).isNotEmpty();var sorted=new ArrayList<>(values);Collections.sort(sorted);
        return sorted.get((int)Math.ceil(q*sorted.size())-1)/1_000_000.0;
    }
    private void save(String label,List<Long> values)throws Exception{
        StringBuilder csv=new StringBuilder("sample,nanos\n");for(int i=0;i<values.size();i++)csv.append(i+1).append(',').append(values.get(i)).append('\n');
        Files.writeString(REPORT.resolve(label+"-samples.csv"),csv);
        String line=String.format(Locale.ROOT,"%s,n=%d,p50Ms=%.3f,p95Ms=%.3f,maxMs=%.3f%n",label,values.size(),p(values,.5),p(values,.95),p(values,1));
        Files.writeString(REPORT.resolve("measurements.txt"),line,StandardOpenOption.CREATE,StandardOpenOption.APPEND);
        System.out.print("RADAR_F2 "+line);
    }
    private double measure(Tenant t,boolean completed,int limit,Cursor cursor,String label)throws Exception{
        var f=filter(completed);Page first;
        try(var trace=RadarSqlProbe.capture(false)){
            first=page(t,f,limit,cursor);
            assertThat(trace.businessStatements()).isEqualTo(1);
            assertThat(trace.taskSelects()).isEqualTo(1);
            assertThat(trace.entries()).allSatisfy(e->{assertThat(e.select()).isTrue();assertThat(e.batch()).isFalse();});
        }
        compare(t,completed,limit,cursor,first);
        for(int i=0;i<10;i++)page(t,f,limit,cursor);
        List<Long> values=new ArrayList<>();
        for(int i=0;i<50;i++){
            var actor=t.staff();
            long start=System.nanoTime();var observed=calendar.listMine(actor,t.id(),f,limit,cursor);values.add(System.nanoTime()-start);
            assertThat(observed.items()).isEqualTo(first.items());
        }
        save(label,values);explain(t,first,limit,cursor,label);
        return p(values,.95);
    }
    private void workload(Population population)throws Exception{
        List<Double> metrics=new ArrayList<>();
        for(var t:List.of(population.dense(),population.sparse()))for(boolean completed:new boolean[]{false,true})for(int limit:new int[]{20,100}){
            String label=population.total()+"-"+(t==population.dense()?"dense":"sparse")+"-"+(completed?"completed-early":"due")+"-limit"+limit;
            metrics.add(measure(t,completed,limit,null,label+"-first"));
            var first=page(t,filter(completed),limit,null);
            if(first.nextCursor()!=null)metrics.add(measure(t,completed,limit,first.nextCursor(),label+"-next"));
            else Files.writeString(REPORT.resolve(label+"-next-not-applicable.txt"),"No additional eligible rows.\n");
        }
        assertThat(metrics).allSatisfy(ms->assertThat(ms).as("calendar warm p95 ms").isLessThanOrEqualTo(200.0));
    }
    private record Block(List<Long> commands,List<Long> reads,long lockSamples,long lockPositive,
                         List<RadarCompetitionIntervals.Span> commandSpans,List<RadarCompetitionIntervals.Span> readSpans,
                         long writerCpuNs,long readerCpuNs,Map<String,Long> waitSamples){}
    private static long threadCpu(){
        if(!DEBUG)return -1;
        var bean=java.lang.management.ManagementFactory.getThreadMXBean();
        return bean.isCurrentThreadCpuTimeSupported()&&bean.isThreadCpuTimeEnabled()?bean.getCurrentThreadCpuTime():-1;
    }
    private static long elapsedCpu(long start){
        long end=threadCpu();
        return start<0||end<0?-1:end-start;
    }
    private void beginDebugBlock(String name)throws Exception{
        if(!DEBUG)return;
        Files.writeString(REPORT.resolve(name+"-before.txt"),debugDb());
        jdbc.execute("SELECT pg_stat_statements_reset()");
    }
    private String debugDb(){
        return "slru="+jdbc.queryForList("SELECT name,blks_zeroed,blks_hit,blks_read,blks_written,flushes FROM pg_stat_slru ORDER BY name")
            +"\nio="+jdbc.queryForList("SELECT backend_type,object,context,reads,writes,extends,hits,evictions,fsyncs FROM pg_stat_io ORDER BY backend_type,object,context")+"\n";
    }
    private void endDebugBlock(String name,Block b)throws Exception{
        if(!DEBUG)return;
        Files.writeString(REPORT.resolve(name+"-after.txt"),debugDb());
        Files.writeString(REPORT.resolve(name+"-thread-waits.txt"),
            "commands="+b.commands().size()+"\nreads="+b.reads().size()+"\nwriterCpuNs="+b.writerCpuNs()
            +"\nreaderCpuNs="+b.readerCpuNs()+"\nwaitSamples="+new TreeMap<>(b.waitSamples())+"\n");
        // Only normalized query IDs/text from the disposable synthetic database;
        // no bound values, request bodies or production data.
        String stats=jdbc.queryForObject("""
            SELECT COALESCE(jsonb_agg(to_jsonb(s) ORDER BY s.total_exec_time DESC),'[]'::jsonb)::text
            FROM (SELECT queryid,query,calls,rows,total_exec_time,total_plan_time,
                         shared_blks_hit,shared_blks_read,shared_blks_dirtied,shared_blks_written,
                         temp_blks_read,temp_blks_written,wal_records,wal_bytes
                  FROM pg_stat_statements
                  WHERE dbid=(SELECT oid FROM pg_database WHERE datname=current_database()) AND calls>0) s
            """,String.class);
        Files.writeString(REPORT.resolve(name+"-statements.json"),stats);
    }
    private Block commands(Tenant t,UUID task,long[] version,int count,boolean mixed)throws Exception{
        return commands(t,task,version,count,mixed,null);
    }
    private Block commands(Tenant t,UUID task,long[] version,int count,boolean mixed,CountDownLatch firstCommand)throws Exception{
        return commands(t,task,version,count,mixed,firstCommand,null,null);
    }
    private Block commands(Tenant t,UUID task,long[] version,int count,boolean mixed,CountDownLatch firstCommand,
            java.util.function.Function<VerifiedActor,List<Item>> candidate,List<Item> expected)throws Exception{
        return commands(t,task,version,count,mixed,firstCommand,candidate,expected,0);
    }
    // Pacing exists only in the separate diagnostic mode. Original R6
    // overload passes zero and still runs its reader without a rate cap.
    private Block commands(Tenant t,UUID task,long[] version,int count,boolean mixed,CountDownLatch firstCommand,
            java.util.function.Function<VerifiedActor,List<Item>> candidate,List<Item> expected,long readPeriodNs)throws Exception{
        if(readPeriodNs<0||(!BISECT&&readPeriodNs!=0))throw new IllegalArgumentException("BISECT_RATE_ONLY");
        AtomicBoolean stop=new AtomicBoolean();CountDownLatch started=new CountDownLatch(1);
        List<Long> times=new ArrayList<>();
        List<RadarCompetitionIntervals.Span> commandSpans=new ArrayList<>(),readSpans=new ArrayList<>();
        long[] readerCpu={-1};
        Map<String,Long> waitSamples=new HashMap<>();
        try(var pool=Executors.newFixedThreadPool(2)){
            var reader=pool.submit(()->{
                List<Long> reads=new ArrayList<>();
                if(!mixed){started.countDown();return reads;}
                long cpuStart=threadCpu();
                long previousStart=0;
                while(!stop.get()){
                    if(readPeriodNs>0&&!reads.isEmpty()){
                        long remaining;
                        while(!stop.get()&&(remaining=readPeriodNs-(System.nanoTime()-previousStart))>0)
                            java.util.concurrent.locks.LockSupport.parkNanos(remaining);
                        if(stop.get())break;
                    }
                    var actor=t.staff();var f=filter(true);
                    long start=System.nanoTime();previousStart=start;
                    var items=candidate==null?calendar.listMine(actor,t.id(),f,100,null).items():candidate.apply(actor);
                    long end=System.nanoTime();reads.add(end-start);readSpans.add(new RadarCompetitionIntervals.Span(start,end));
                    assertThat(items).hasSize(100);
                    if(expected!=null)assertThat(items).containsExactlyElementsOf(expected);
                    started.countDown();
                }
                readerCpu[0]=elapsedCpu(cpuStart);
                return reads;
            });
            var observer=pool.submit(()->{
                long samples=0,positive=0;
                while(!stop.get()){
                    long waits;
                    if(DEBUG){
                        // Keep the original sampler interval and exactly one
                        // observer SQL call. The snapshot distinguishes active
                        // no-wait, IO, LWLock, Lock and client/idle states.
                        var snapshot=jdbc.query("""
                            SELECT COALESCE(state,'unknown') AS state,
                                   COALESCE(wait_event_type,'none') AS kind,
                                   COALESCE(wait_event,'none') AS event,
                                   count(*) AS n
                            FROM pg_stat_activity
                            WHERE datname=current_database() AND pid<>pg_backend_pid()
                            GROUP BY 1,2,3
                            """,(rs,n)->new Object[]{rs.getString(1),rs.getString(2),rs.getString(3),rs.getLong(4)});
                        waits=0;
                        for(var row:snapshot){
                            long n=(Long)row[3];
                            waitSamples.merge(row[0]+"/"+row[1]+"/"+row[2],n,Long::sum);
                            if("Lock".equals(row[1]))waits+=n;
                        }
                    }else{
                        waits=jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND pid<>pg_backend_pid() AND wait_event_type='Lock'",Long.class);
                    }
                    samples++;if(waits>0)positive++;Thread.sleep(25);
                }
                return new long[]{samples,positive};
            });
            long writerCpuStart=-1,writerCpu=-1;
            try{
                assertThat(started.await(30,TimeUnit.SECONDS)).isTrue();
                writerCpuStart=threadCpu();
                for(int i=0;i<count;i++){
                    long v=version[0];Instant due=BASE.plusSeconds(40*86400+(v%2==0?10:20));
                    var actor=t.manager();
                    String request="f2-mix-"+UUID.randomUUID();
                    long start=System.nanoTime();var next=tasks.reschedule(actor,t.id(),task,due,v,request);
                    long end=System.nanoTime();times.add(end-start);commandSpans.add(new RadarCompetitionIntervals.Span(start,end));
                    assertThat(next.version()).isEqualTo(v+1);version[0]=next.version();
                    if(firstCommand!=null)firstCommand.countDown();
                }
            }finally{writerCpu=elapsedCpu(writerCpuStart);stop.set(true);}
            var locks=observer.get(30,TimeUnit.SECONDS);var reads=reader.get(30,TimeUnit.SECONDS);
            assertThat(locks[0]).isPositive();if(mixed)assertThat(reads).isNotEmpty();
            return new Block(times,reads,locks[0],locks[1],commandSpans,readSpans,
                writerCpu,readerCpu[0],Map.copyOf(waitSamples));
        }
    }
    private void mixed(Population population)throws Exception{
        var t=population.dense();var task=create(t,BASE.plusSeconds(40*86400));long[] v={task.version()};
        commands(t,task.id(),v,20,false);commands(t,task.id(),v,20,true);
        List<Long> base=new ArrayList<>(),mixed=new ArrayList<>(),reads=new ArrayList<>();
        int overlapping=0;boolean allMixedOverlap=true;
        Files.writeString(REPORT.resolve("competition-contract.txt"),"commandsPerBlock="+COMMANDS_PER_BLOCK+"\nminOverlappingReads="+MIN_OVERLAPPING_READS+"\n");
        boolean[] order={false,true,true,false,false,true};
        StringBuilder locks=new StringBuilder("block,mixed,samples,positive,reads\n");
        for(int i=0;i<order.length;i++){
            String debugName="debug-canonical-block"+(i+1);
            beginDebugBlock(debugName);
            var b=commands(t,task.id(),v,COMMANDS_PER_BLOCK,order[i]);(order[i]?mixed:base).addAll(b.commands());reads.addAll(b.reads());
            endDebugBlock(debugName,b);
            RadarCompetitionIntervals.write(REPORT,i+1,b.commandSpans(),b.readSpans());
            int overlap=RadarCompetitionIntervals.overlapCount(b.commandSpans(),b.readSpans());
            overlapping+=overlap;if(order[i]&&overlap==0)allMixedOverlap=false;
            save("100000-command-block"+(i+1),b.commands());
            if(R6)Files.writeString(REPORT.resolve("diagnostics-block"+(i+1)+".txt"),diagnostics());
            locks.append(i+1).append(',').append(order[i]).append(',').append(b.lockSamples()).append(',').append(b.lockPositive()).append(',').append(b.reads().size()).append('\n');
        }
        save("100000-command-baseline",base);save("100000-command-mixed",mixed);save("100000-mixed-reader",reads);
        double delta=(p(mixed,.95)/p(base,.95)-1)*100;
        Files.writeString(REPORT.resolve("100000-command-comparison.txt"),String.format(Locale.ROOT,
            "baselineP95Ms=%.3f%n mixedP95Ms=%.3f%n degradationPercent=%.3f%n",p(base,.95),p(mixed,.95),delta));
        Files.writeString(REPORT.resolve("100000-lock-sampling.csv"),locks);
        assertThat(tasks.getMine(t.manager(),t.id(),task.id()).version()).isEqualTo(v[0]);
        if(R6){
            assertThat(projectedVersion(t,task.id())).isEqualTo(v[0]);
            assertThat(reconciliation.observe(t.id()).completeAtObservation()).isTrue();
            explainHotDelta(t,task.id(),v[0],"canonical-mixed");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",Long.class,t.id(),task.id())).isEqualTo(v[0]+1);
        // Report independent evidence failures even if the first SLA is missed.
        final int measuredOverlap=overlapping;final boolean everyMixedBlock=allMixedOverlap;
        org.junit.jupiter.api.Assertions.assertAll(
            ()->assertThat(everyMixedBlock).as("actual overlap in every mixed block").isTrue(),
            ()->assertThat(measuredOverlap).as("overlapping read samples").isGreaterThanOrEqualTo(MIN_OVERLAPPING_READS),
            ()->assertThat(p(reads,.95)).as("calendar mixed p95").isLessThanOrEqualTo(200),
            ()->assertThat(delta).as("command degradation p95 percent").isLessThanOrEqualTo(10));
    }
    // Bulk synthetic setup, not a claim of production backfill throughput.
    private void seedProjection(Tenant t){
        int count=jdbc.update("""
            INSERT INTO crm.task_timing_projection
             (tenant_id,task_id,generation,source_version,policy_version,completion_structural_code,
              completion_candidate_at,original_evidence,original_due_at,deadline_changed)
            SELECT tenant_id,id,1,row_version,'TASK_TIMELINESS_V1',structural_code,
                   completion_candidate_at,original_evidence,original_due_at,deadline_changed
            FROM (%s) canonical
            """.formatted(TaskTimingEngine.projectionTenant()),t.id(),t.id());
        assertThat(count).isEqualTo(50000);
        var proof=reconciliation.observe(t.id());
        assertThat(proof.total()).isEqualTo(50000L);
        assertThat(proof.completeAtObservation()).isTrue();
    }
    private long projectedVersion(Tenant t,UUID id){
        return jdbc.queryForObject("SELECT source_version FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=? AND generation=1",
            Long.class,t.id(),id);
    }
    private List<Item> sqlPage(TaskCalendarQueryService.QueryPlan q){
        return jdbc.query(q.sql(),q.bind(),(rs,n)->new Item(TaskTimingQueryService.map(rs),
            TaskTitlePolicy.calendarCode(rs.getString("title")),TaskTimingQueryService.instant(rs,"selected_date")));
    }
    private void pairedRead(Tenant t,String density,StringBuilder samples)throws Exception{
        for(int limit:new int[]{20,100}){
            var first=page(t,filter(true),limit,null);
            assertThat(first.nextCursor()).isNotNull();
            for(boolean next:new boolean[]{false,true}){
                Cursor cursor=next?first.nextCursor():null;
                var expected=page(t,filter(true),limit,cursor);
                var f=expected.appliedFilter();var cutoff=expected.evaluatedAt();
                var canonical=TaskCalendarQueryService.prepareQuery(true,f,cutoff,t.id(),t.staffId(),limit,cursor);
                var indexed=TaskCalendarQueryService.prepareIndexedProjection(f,cutoff,t.id(),t.staffId(),limit,cursor,false);
                var shadow=TaskCalendarQueryService.prepareShadow(f,cutoff,t.id(),t.staffId(),limit,cursor,false);
                assertThat(jdbc.query(shadow.sql(),shadow.bind(),(rs,n)->rs.getBoolean(1))).containsExactly(true);
                var canonicalTimes=new ArrayList<Long>();var indexedTimes=new ArrayList<Long>();
                for(int i=-10;i<40;i++){
                    boolean indexedFirst=i%2==0;
                    long c,n;List<Item> a,b;
                    if(indexedFirst){
                        long start=System.nanoTime();b=sqlPage(indexed);n=System.nanoTime()-start;
                        start=System.nanoTime();a=sqlPage(canonical);c=System.nanoTime()-start;
                    }else{
                        long start=System.nanoTime();a=sqlPage(canonical);c=System.nanoTime()-start;
                        start=System.nanoTime();b=sqlPage(indexed);n=System.nanoTime()-start;
                    }
                    assertThat(b).containsExactlyElementsOf(a);
                    assertThat(a.subList(0,Math.min(limit,a.size()))).containsExactlyElementsOf(expected.items());
                    if(i>=0){
                        canonicalTimes.add(c);indexedTimes.add(n);
                        samples.append(density).append(',').append(limit).append(',').append(next?"next":"first")
                            .append(',').append(i).append(',').append(indexedFirst?"indexed-first":"canonical-first")
                            .append(',').append(c).append(',').append(n).append(",true\n");
                    }
                }
                for(var arm:List.of("canonical","indexed")){
                    var times=arm.equals("canonical")?canonicalTimes:indexedTimes;
                    System.out.printf(Locale.ROOT,"RADAR_R6_READ %s limit=%d page=%s arm=%s n=%d p50=%.3f p95=%.3f p99=%.3f ms%n",
                        density,limit,next?"next":"first",arm,times.size(),p(times,.5),p(times,.95),p(times,.99));
                    var q=arm.equals("canonical")?canonical:indexed;
                    String plan=jdbc.query("EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) "+q.sql(),q.bind(),
                        rs->{if(!rs.next())throw new IllegalStateException("no R6 plan");return rs.getString(1);});
                    assertThat(plan).contains("Execution Time","Shared Hit Blocks");
                    Files.writeString(REPORT.resolve(density+"-"+limit+"-"+(next?"next":"first")+"-"+arm+"-plan.json"),plan);
                }
            }
        }
    }
    private String diagnostics(){
        var os=java.lang.management.ManagementFactory.getOperatingSystemMXBean();
        long cpu=os instanceof com.sun.management.OperatingSystemMXBean m?m.getProcessCpuTime():-1;
        var gc=java.lang.management.ManagementFactory.getGarbageCollectorMXBeans().stream()
            .map(b->b.getName()+":"+b.getCollectionCount()+":"+b.getCollectionTime()).toList();
        var db=jdbc.queryForMap("SELECT xact_commit,xact_rollback,blks_read,blks_hit,temp_bytes,deadlocks FROM pg_stat_database WHERE datname=current_database()");
        var wal=jdbc.queryForMap("SELECT wal_records,wal_bytes FROM pg_stat_wal");
        var tables=jdbc.queryForList("""
            SELECT relname,n_live_tup,n_dead_tup,n_tup_upd,n_tup_hot_upd,
                   vacuum_count,autovacuum_count,pg_relation_size(relid) AS heap_bytes,
                   pg_indexes_size(relid) AS index_bytes
            FROM pg_stat_user_tables
            WHERE schemaname='crm' AND relname IN ('task_item','task_event','task_timing_projection')
            ORDER BY relname
            """);
        String pool="unavailable";
        if(dataSource instanceof RadarSqlProbe.Wrapped wrapped
                && wrapped.getTargetDataSource() instanceof com.zaxxer.hikari.HikariDataSource hikari){
            var m=hikari.getHikariPoolMXBean();
            if(m!=null)pool="active="+m.getActiveConnections()+",idle="+m.getIdleConnections()
                +",pending="+m.getThreadsAwaitingConnection()+",total="+m.getTotalConnections();
        }
        return "process_cpu_ns="+cpu+"\ngc_count_time_ms="+gc+"\npg_database="+db+"\npg_wal="+wal+"\npg_task_tables="+tables+"\njdbc_pool_snapshot="+pool+"\n";
    }
    // Measure the real SQL on a long reschedule history, after the workload
    // and outside its timed spans. The latest DUE_DATE_CHANGED preserves the
    // prior structural fields after the first reschedule. Rewind only the
    // version within a transaction, run the actual UPDATE, then roll back.
    private void explainHotDelta(Tenant t,UUID id,long version,String label)throws Exception{
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        String plan=tx.execute(status->{
            status.setRollbackOnly();
            assertThat(version).isGreaterThan(1);
            assertThat(jdbc.queryForObject("SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=? FOR UPDATE",
                Long.class,t.id(),id)).isEqualTo(version);
            assertThat(jdbc.update("UPDATE crm.task_timing_projection SET source_version=? WHERE tenant_id=? AND task_id=? AND generation=1 AND source_version=?",
                version-1,t.id(),id,version)).isEqualTo(1);
            String json=jdbc.queryForObject("EXPLAIN (ANALYZE, BUFFERS, WAL, FORMAT JSON) "+TaskTimingProjectionWriter.deltaUpdateSql(),
                String.class,1L,TaskTimingEngine.POLICY_VERSION,t.id(),id,version,t.id(),id,1L,TaskTimingEngine.POLICY_VERSION);
            assertThat(projectedVersion(t,id)).isEqualTo(version);
            return json;
        });
        assertThat(projectedVersion(t,id)).isEqualTo(version);
        assertThat(plan).contains("current_event","previous_event","Index Cond","Execution Time");
        Files.writeString(REPORT.resolve(label+"-writer-delta-plan.json"),plan);
        System.out.println("RADAR_R6_HOT_DELTA "+label+" version="+version+" "+plan.replaceAll("\\s+"," "));
    }

    private void concurrentBackfill(Tenant t)throws Exception{
        var ids=jdbc.queryForList("SELECT id FROM crm.task_item WHERE tenant_id=? ORDER BY id LIMIT 300",UUID.class,t.id());
        assertThat(ids).hasSize(300);
        for(UUID id:ids)assertThat(jdbc.update("DELETE FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=? AND generation=1",t.id(),id)).isEqualTo(1);
        assertThat(reconciliation.observe(t.id()).missing()).isEqualTo(300L);
        var task=create(t,BASE.plusSeconds(40*86400));long[] version={task.version()};
        var firstCommand=new CountDownLatch(1);
        record Repair(long start,long end,int rows){}
        try(var pool=Executors.newSingleThreadExecutor()){
            var repairs=pool.submit(()->{
                assertThat(firstCommand.await(30,TimeUnit.SECONDS)).isTrue();
                List<Repair> batches=new ArrayList<>();UUID cursor=null;
                for(int i=0;i<4;i++){
                    long start=System.nanoTime();var b=backfill.batch(t.id(),cursor,100);
                    batches.add(new Repair(start,System.nanoTime(),b.processed()));
                    assertThat(b.processed()).isEqualTo(100);
                    cursor=b.nextCursor();
                }
                return batches;
            });
            var measured=commands(t,task.id(),version,3000,true,firstCommand);
            var batches=repairs.get(60,TimeUnit.SECONDS);
            var spans=batches.stream().map(b->new RadarCompetitionIntervals.Span(b.start(),b.end())).toList();
            int writes=RadarCompetitionIntervals.overlapCount(spans,measured.commandSpans());
            int reads=RadarCompetitionIntervals.overlapCount(spans,measured.readSpans());
            save("backfill-mixed-commands",measured.commands());save("backfill-mixed-reads",measured.reads());
            var csv=new StringBuilder("batch,rows,start_ns,end_ns\n");
            for(int i=0;i<batches.size();i++){var b=batches.get(i);csv.append(i+1).append(',').append(b.rows()).append(',').append(b.start()).append(',').append(b.end()).append('\n');}
            Files.writeString(REPORT.resolve("backfill-batches.csv"),csv);
            Files.writeString(REPORT.resolve("backfill-overlap.txt"),"commandOverlap="+writes+"\nreaderOverlap="+reads+"\n");
            RadarCompetitionIntervals.write(REPORT,7,measured.commandSpans(),measured.readSpans());
            assertThat(writes).isPositive();assertThat(reads).isPositive();
            assertThat(p(measured.reads(),.95)).isLessThanOrEqualTo(200);
        }
        assertThat(projectedVersion(t,task.id())).isEqualTo(version[0]);
        assertThat(reconciliation.observe(t.id()).completeAtObservation()).isTrue();
        Files.writeString(REPORT.resolve("backfill-coverage.txt"),"missingBefore=300\ncompleteAfter=true\n");
    }
    // Separate qualification-only workload, not a production read switch.
    // The only concurrent mutation is a reschedule of an OPEN task outside
    // the immutable COMPLETED/ARCHIVED benchmark page. Pre/post reconciliation
    // and exact page parity verify this controlled fixture, not a general
    // online coverage proof. Reuse the real live TASK_READ admission in
    // every transaction. Query normalization/binding setup is outside timing.
    private void indexedMixed(Population population)throws Exception{
        var t=population.dense();
        var task=create(t,BASE.plusSeconds(40*86400));long[] version={task.version()};
        assertThat(reconciliation.observe(t.id()).completeAtObservation()).isTrue();
        var reference=page(t,filter(true),100,null);
        assertThat(reference.items()).hasSize(100);
        var q=TaskCalendarQueryService.prepareIndexedProjection(reference.appliedFilter(),
            reference.evaluatedAt(),t.id(),t.staffId(),100,null,false);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        java.util.function.Function<VerifiedActor,List<Item>> candidate=actor->tx.execute(status->{
            UUID user=actor.userId();
            assertThat(user).isEqualTo(t.staffId());
            readAuthorization.requireTaskRead(user,t.id());
            var rows=sqlPage(q);
            actor.userId();
            return List.copyOf(rows.subList(0,Math.min(100,rows.size())));
        });
        assertThat(candidate.apply(t.staff())).containsExactlyElementsOf(reference.items());
        commands(t,task.id(),version,20,false);
        commands(t,task.id(),version,20,true,null,candidate,reference.items());
        Path intervals=REPORT.resolve("indexed-mixed-intervals");
        Files.createDirectories(intervals);
        var base=new ArrayList<Long>();var mixed=new ArrayList<Long>();var reads=new ArrayList<Long>();
        boolean[] order={false,true,true,false,false,true};
        int overlapping=0;boolean each=true;
        var locks=new StringBuilder("block,mixed,samples,positive,reads,overlapping\n");
        for(int i=0;i<order.length;i++){
            String debugName="debug-indexed-block"+(i+1);
            beginDebugBlock(debugName);
            var b=commands(t,task.id(),version,COMMANDS_PER_BLOCK,order[i],null,candidate,reference.items());
            (order[i]?mixed:base).addAll(b.commands());reads.addAll(b.reads());
            endDebugBlock(debugName,b);
            int overlap=RadarCompetitionIntervals.overlapCount(b.commandSpans(),b.readSpans());
            overlapping+=overlap;if(order[i]&&overlap==0)each=false;
            RadarCompetitionIntervals.write(intervals,i+1,b.commandSpans(),b.readSpans());
            save("indexed-command-block"+(i+1),b.commands());
            Files.writeString(REPORT.resolve("indexed-diagnostics-block"+(i+1)+".txt"),diagnostics());
            locks.append(i+1).append(',').append(order[i]).append(',').append(b.lockSamples()).append(',')
                .append(b.lockPositive()).append(',').append(b.reads().size()).append(',').append(overlap).append('\n');
        }
        save("indexed-command-baseline",base);save("indexed-command-mixed",mixed);save("indexed-mixed-reader",reads);
        double degradation=(p(mixed,.95)/p(base,.95)-1)*100;
        Files.writeString(REPORT.resolve("indexed-lock-sampling.csv"),locks);
        Files.writeString(REPORT.resolve("indexed-command-comparison.txt"),String.format(Locale.ROOT,
            "baselineP95Ms=%.6f%nmixedP95Ms=%.6f%ndegradationPercent=%.6f%nreaderP95Ms=%.6f%noverlappingReads=%d%n",
            p(base,.95),p(mixed,.95),degradation,p(reads,.95),overlapping));
        System.out.printf(Locale.ROOT,"RADAR_R6_INDEXED_MIXED degradation=%.6f%% reader_p95_ms=%.6f overlap=%d%n",
            degradation,p(reads,.95),overlapping);
        assertThat(projectedVersion(t,task.id())).isEqualTo(version[0]);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",Long.class,t.id(),task.id())).isEqualTo(version[0]+1);
        assertThat(reconciliation.observe(t.id()).completeAtObservation()).isTrue();
        assertThat(page(t,filter(true),100,null).items()).containsExactlyElementsOf(reference.items());
        explainHotDelta(t,task.id(),version[0],"indexed-mixed");
        int actualOverlap=overlapping;boolean everyMixed=each;
        org.junit.jupiter.api.Assertions.assertAll(
            ()->assertThat(everyMixed).isTrue(),
            ()->assertThat(actualOverlap).isGreaterThanOrEqualTo(MIN_OVERLAPPING_READS),
            ()->assertThat(p(reads,.95)).as("indexed mixed reader p95").isLessThanOrEqualTo(200),
            ()->assertThat(degradation).as("indexed mixed command degradation p95 percent").isLessThanOrEqualTo(R6_INDEXED_MAX_WRITER_DEGRADATION_PERCENT));
    }

    private void r6(Population population)throws Exception{
        assertThat(R6_MODE).isIn("full","operational-only");
        Files.writeString(REPORT.resolve("r6-mode.txt"),R6_MODE+"\n");
        assertThat(writer.enabled()).isTrue();
        assertThat(Boolean.getBoolean("rm.tasks.timing-projection.incremental-enabled")).isTrue();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
            WHERE n.nspname='crm' AND c.relname IN ('task_item','task_event','task_timing_projection') AND c.relkind='r'
            """,Long.class)).isEqualTo(3L);
        seedProjection(population.dense());seedProjection(population.sparse());
        jdbc.execute("ANALYZE crm.task_timing_projection");
        Files.writeString(REPORT.resolve("diagnostics-before.txt"),diagnostics());
        var pairs=new StringBuilder("density,limit,page,pair,order,canonical_ns,indexed_ns,semantic_equal\n");
        pairedRead(population.dense(),"dense",pairs);pairedRead(population.sparse(),"sparse",pairs);
        Files.writeString(REPORT.resolve("paired-read.csv"),pairs);
        try{
            if("operational-only".equals(R6_MODE)){
                System.out.println("RADAR_R6_INDEXED_SATURATION NOT_EXECUTED — manual full qualification required");
                org.junit.jupiter.api.Assertions.assertAll(()->mixed(population),()->concurrentBackfill(population.dense()));
            }else{
                org.junit.jupiter.api.Assertions.assertAll(()->mixed(population),()->concurrentBackfill(population.dense()),()->indexedMixed(population));
            }
        }finally{Files.writeString(REPORT.resolve("diagnostics-after.txt"),diagnostics());}
    }


    // Same runner, tenant, hot task, writer, snapshot-independent completed
    // page and transaction envelope. Two reversed repetitions per rate.
    // IAM_ONLY performs the identical live admission but no business SELECT;
    // the synthetic reference is returned solely to reuse the harness.
    // This is diagnostic attribution, not a qualifying product read.
    private void bisect(Population population)throws Exception{
        assertThat(R6&&DEBUG&&writer.enabled()).isTrue();
        assertThat(Boolean.getBoolean("rm.tasks.timing-projection.incremental-enabled")).isTrue();
        seedProjection(population.dense());seedProjection(population.sparse());
        jdbc.execute("ANALYZE crm.task_timing_projection");
        var t=population.dense();var task=create(t,BASE.plusSeconds(40*86400));long[] version={task.version()};
        var reference=page(t,filter(true),100,null);
        assertThat(reference.items()).hasSize(100);
        var f=reference.appliedFilter();var cutoff=reference.evaluatedAt();
        var canonical=TaskCalendarQueryService.prepareQuery(true,f,cutoff,t.id(),t.staffId(),100,null);
        var indexed=TaskCalendarQueryService.prepareIndexedProjection(f,cutoff,t.id(),t.staffId(),100,null,false);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        java.util.function.Function<String,java.util.function.Function<VerifiedActor,List<Item>>> reader=arm->actor->tx.execute(status->{
            UUID user=actor.userId();
            assertThat(user).isEqualTo(t.staffId());
            readAuthorization.requireTaskRead(user,t.id());
            var rows=switch(arm){
                case "canonical" -> sqlPage(canonical);
                case "indexed" -> sqlPage(indexed);
                case "iam-only" -> reference.items();
                default -> throw new IllegalArgumentException("BISECT_ARM");
            };
            actor.userId();
            return List.copyOf(rows.subList(0,Math.min(100,rows.size())));
        });
        for(String arm:List.of("canonical","indexed","iam-only")){
            var candidate=reader.apply(arm);
            assertThat(candidate.apply(t.staff())).containsExactlyElementsOf(reference.items());
            commands(t,task.id(),version,20,true,null,candidate,reference.items());
        }
        commands(t,task.id(),version,20,false);
        var summary=new StringBuilder("block,rate,repeat,arm,commands,reads,overlap,elapsed_ns,writer_p95_ms,reader_p95_ms\n");
        int block=0;
        for(int rate:new int[]{50,100}){
            for(int repeat=1;repeat<=2;repeat++){
                var order=repeat==1?List.of("baseline","canonical","indexed","iam-only"):
                    List.of("iam-only","indexed","canonical","baseline");
                for(String arm:order){
                    boolean mixed=!arm.equals("baseline");
                    String name="bisect-block"+(++block);
                    beginDebugBlock(name);
                    var b=commands(t,task.id(),version,1500,mixed,null,mixed?reader.apply(arm):null,
                        mixed?reference.items():null,mixed?1_000_000_000L/rate:0);
                    endDebugBlock(name,b);
                    RadarCompetitionIntervals.write(REPORT,block,b.commandSpans(),b.readSpans());
                    int overlap=RadarCompetitionIntervals.overlapCount(b.commandSpans(),b.readSpans());
                    long elapsed=b.commandSpans().getLast().end()-b.commandSpans().getFirst().start();
                    assertThat(b.commands()).hasSize(1500);
                    if(mixed)assertThat(overlap).as(name+" actual overlap").isGreaterThanOrEqualTo(20);
                    else assertThat(b.reads()).isEmpty();
                    summary.append(String.format(Locale.ROOT,"%d,%d,%d,%s,%d,%d,%d,%d,%.9f,%.9f%n",
                        block,rate,repeat,arm,b.commands().size(),b.reads().size(),overlap,elapsed,
                        p(b.commands(),.95),mixed?p(b.reads(),.95):0.0));
                    Files.writeString(REPORT.resolve("blocks.csv"),summary);
                }
            }
        }
        assertThat(projectedVersion(t,task.id())).isEqualTo(version[0]);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",Long.class,t.id(),task.id())).isEqualTo(version[0]+1);
        assertThat(reconciliation.observe(t.id()).completeAtObservation()).isTrue();
        assertThat(page(t,filter(true),100,null).items()).containsExactlyElementsOf(reference.items());
        Files.writeString(REPORT.resolve("parity.txt"),"canonical/indexed=exact; version/event/projection=exact; reconciliation=complete\n");
    }

    @Test void f211OneThousandTasksWithHistory()throws Exception{workload(populate(1000));}
    @Test void f212TenThousandTasksWithHistory()throws Exception{workload(populate(10000));}
    @Test void f213HundredThousandTasksWithHistoryAndMixedCommands()throws Exception{
        var population=populate(100000);
        if(BISECT)bisect(population);
        else if(R6)r6(population);
        else org.junit.jupiter.api.Assertions.assertAll(()->workload(population),()->mixed(population));
    }
}
