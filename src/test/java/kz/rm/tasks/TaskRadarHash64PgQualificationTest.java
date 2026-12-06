package kz.rm.tasks;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.file.*;
import java.sql.SQLException;
import org.springframework.dao.DataAccessException;
import java.time.*;
import org.springframework.jdbc.core.RowMapper;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static kz.rm.tasks.TaskCalendarQueryService.*;
import static kz.rm.tasks.TaskTimingSnapshot.Timeliness.EARLY_50;

/** Physical-layout experiment only. Never switch the production query or write path. */
@SpringBootTest
@EnabledIfSystemProperty(named="rm.radar.hash64.poc", matches="true")
class TaskRadarHash64PgQualificationTest {
    private static final String HEAP="radar_poc_heap", HASH="radar_poc_hash64";
    private static final List<String> TABLES=List.of("task_item","task_event","task_timing_projection");
    private static final Path REPORT=Path.of("target/radar-hash64");
    private static final Instant BASE=Instant.parse("2026-11-01T00:00:00Z"), CUT=BASE.plusSeconds(10*86400);
    private static final UUID STAFF=UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID MANAGER=UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final int HOT=100000, BACKGROUND_TENANTS=64, BACKGROUND_TASKS=1000, SAMPLES=30;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    private static UUID tenant(int n){return new UUID(0x5241444152000000L,n+1L);}
    private static String sql(String schema,String query){
        for(String t:TABLES)query=query.replace("crm."+t,schema+"."+t);
        return query;
    }
    private void layout(String schema,boolean hash){layout(schema,hash?64:0);}
    private void layout(String schema,int buckets){
        boolean hash=buckets>0;
        assertThat(buckets).isIn(0,8,16,32,64);
        for(String t:TABLES){
            jdbc.execute("CREATE TABLE "+schema+"."+t+" (LIKE crm."+t+" INCLUDING ALL)"
                +(hash?" PARTITION BY HASH (tenant_id)":""));
            if(hash)for(int i=0;i<buckets;i++)
                jdbc.execute("CREATE TABLE "+schema+"."+t+"_p"+i+" PARTITION OF "+schema+"."+t
                    +" FOR VALUES WITH (MODULUS "+buckets+", REMAINDER "+i+")");
        }
        // LIKE copies indexes and CHECK constraints, not FKs or triggers.
        // Recreate the internal dependency graph; IAM and external incoming
        // references/triggers are inventoried separately, not claimed migrated.
        jdbc.execute("ALTER TABLE "+schema+".task_event ADD FOREIGN KEY(tenant_id,task_id) REFERENCES "+schema+".task_item(tenant_id,id)");
        jdbc.execute("ALTER TABLE "+schema+".task_timing_projection ADD FOREIGN KEY(tenant_id,task_id) REFERENCES "+schema+".task_item(tenant_id,id)");
        jdbc.execute("ALTER TABLE "+schema+".task_timing_projection ADD FOREIGN KEY(tenant_id,task_id,source_version) REFERENCES "+schema+".task_event(tenant_id,task_id,new_version)");
        if(hash)for(String t:TABLES){
            assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_inherits WHERE inhparent=CAST(? AS regclass)",Integer.class,schema+"."+t)).isEqualTo(buckets);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pg_index i
                WHERE i.indrelid=CAST(? AS regclass) AND
                (SELECT count(*) FROM pg_inherits h WHERE h.inhparent=i.indexrelid)<>?
                """,Integer.class,schema+"."+t,buckets)).isZero();
        }
    }
    private void seed(UUID tenant,int count){
        assertThat(jdbc.update("""
            INSERT INTO radar_poc_heap.task_item
              (tenant_id,id,assignee_user_id,created_by,status,due_at,created_at,row_version,title,created_request_key)
            SELECT ?,md5('task:'||g)::uuid,?,?,CASE WHEN g%5=0 THEN 'COMPLETED' ELSE 'OPEN' END,
                TIMESTAMPTZ '2026-11-03 00:00:00+00'+(g%3600)*INTERVAL '1 second',
                TIMESTAMPTZ '2026-11-01 00:00:00+00',CASE WHEN g%5=0 THEN 2 ELSE 0 END,'Review order',
                'poc-create-'||g
            FROM generate_series(1,?) g
            """,tenant,STAFF,MANAGER,count)).isEqualTo(count);
        jdbc.update("""
            INSERT INTO radar_poc_heap.task_event
              (tenant_id,id,task_id,actor_user_id,action_code,from_state,to_state,previous_version,new_version,occurred_at,request_key)
            SELECT t.tenant_id,md5(t.id::text||':event:'||v)::uuid,t.id,?,
                CASE v WHEN 0 THEN 'CREATED' WHEN 1 THEN 'STARTED' ELSE 'COMPLETED' END,
                CASE v WHEN 0 THEN NULL WHEN 1 THEN 'OPEN' ELSE 'IN_PROGRESS' END,
                CASE v WHEN 0 THEN 'OPEN' WHEN 1 THEN 'IN_PROGRESS' ELSE 'COMPLETED' END,
                CASE WHEN v=0 THEN NULL ELSE v-1 END,v,
                t.created_at+CASE v WHEN 0 THEN INTERVAL '0 seconds' WHEN 1 THEN INTERVAL '1 hour'
                    ELSE CASE WHEN mod(abs(CAST(hashtext(t.id::text) AS bigint)),3)=0
                         THEN INTERVAL '3 days' ELSE INTERVAL '12 hours' END END,
                'poc-event-'||t.id||'-'||v
            FROM radar_poc_heap.task_item t CROSS JOIN LATERAL generate_series(0,t.row_version) v
            WHERE t.tenant_id=?
            """,MANAGER,tenant);
        // Existing canonical SQL computes the projection; no invented timing formulas.
        assertThat(jdbc.update("""
            INSERT INTO radar_poc_heap.task_timing_projection
            (tenant_id,task_id,generation,source_version,policy_version,completion_structural_code,
             completion_candidate_at,original_evidence,original_due_at,deadline_changed)
            SELECT q.tenant_id,q.id,1,q.row_version,'TASK_TIMELINESS_V1',q.structural_code,
                   q.completion_candidate_at,q.original_evidence,q.original_due_at,q.deadline_changed
            FROM (
            """+sql(HEAP,TaskTimingEngine.projectionTenant())+") q",tenant,tenant)).isEqualTo(count);
    }
    private void inventory()throws Exception{
        Files.writeString(REPORT.resolve("source-constraints.txt"),jdbc.queryForList("""
            SELECT conrelid::regclass::text AS relation,conname,pg_get_constraintdef(oid) AS definition
            FROM pg_constraint WHERE conrelid IN ('crm.task_item'::regclass,'crm.task_event'::regclass,'crm.task_timing_projection'::regclass)
               OR confrelid IN ('crm.task_item'::regclass,'crm.task_event'::regclass,'crm.task_timing_projection'::regclass)
            ORDER BY relation,conname
            """).toString());
        Files.writeString(REPORT.resolve("source-triggers.txt"),jdbc.queryForList("""
            SELECT tgrelid::regclass::text AS relation,tgname,pg_get_triggerdef(oid) AS definition FROM pg_trigger
            WHERE NOT tgisinternal AND tgrelid IN ('crm.task_item'::regclass,'crm.task_event'::regclass,'crm.task_timing_projection'::regclass)
            ORDER BY relation,tgname
            """).toString());
        Files.writeString(REPORT.resolve("source-indexes.txt"),jdbc.queryForList("""
            SELECT tablename,indexname,indexdef FROM pg_indexes
            WHERE schemaname='crm' AND tablename IN ('task_item','task_event','task_timing_projection')
            ORDER BY tablename,indexname
            """).toString());
    }
    private void compareLayouts()throws Exception{
        for(String t:TABLES){
            jdbc.update("INSERT INTO "+HASH+"."+t+" SELECT * FROM "+HEAP+"."+t);
            for(String s:List.of(HEAP,HASH))jdbc.execute("ANALYZE "+s+"."+t);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+HASH+"."+t,Long.class))
                .isEqualTo(jdbc.queryForObject("SELECT count(*) FROM "+HEAP+"."+t,Long.class));
            assertThat(jdbc.queryForObject("SELECT EXISTS ((SELECT * FROM "+HASH+"."+t+" EXCEPT ALL SELECT * FROM "+HEAP+"."+t+
                ") UNION ALL (SELECT * FROM "+HEAP+"."+t+" EXCEPT ALL SELECT * FROM "+HASH+"."+t+"))",Boolean.class)).isFalse();
            assertThat(jdbc.queryForObject("SELECT count(DISTINCT tableoid) FROM "+HASH+"."+t+" WHERE tenant_id=?",Integer.class,tenant(0))).isEqualTo(1);
        }
        Files.writeString(REPORT.resolve("layout.txt"),jdbc.queryForList("""
            SELECT n.nspname,c.relname,pg_total_relation_size(c.oid) AS bytes
            FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
            WHERE n.nspname IN ('radar_poc_heap','radar_poc_hash64') AND c.relkind='r'
            ORDER BY n.nspname,c.relname
            """).toString());
        // Same IDs and request keys exist across tenants by design; test
        // each invariant separately, rather than accepting an unrelated CHECK failure.
        for(String s:List.of(HEAP,HASH)){
            String item=s+".task_item",event=s+".task_event",projection=s+".task_timing_projection";
            reject("23505",()->jdbc.update("INSERT INTO "+item+" SELECT * FROM "+item+" WHERE tenant_id=? LIMIT 1",tenant(0)));
            reject("23505",()->jdbc.update("UPDATE "+item+" SET created_request_key='poc-create-1' WHERE tenant_id=? AND id=md5('task:2')::uuid",tenant(0)));
            reject("23505",()->jdbc.update("INSERT INTO "+event+
                " (tenant_id,id,task_id,actor_user_id,action_code,to_state,new_version,occurred_at) VALUES (?,?,?,?,?,?,?,?)",
                tenant(0),UUID.randomUUID(),taskId(1),MANAGER,"CREATED","OPEN",0L,java.sql.Timestamp.from(BASE)));
            reject("23505",()->jdbc.update("INSERT INTO "+event+
                " (tenant_id,id,task_id,actor_user_id,action_code,to_state,new_version,occurred_at,request_key) VALUES (?,?,?,?,?,?,?,?,?)",
                tenant(0),UUID.randomUUID(),taskId(1),MANAGER,"CREATED","OPEN",999L,java.sql.Timestamp.from(BASE),"poc-event-"+taskId(1)+"-0"));
            // Task 100000 is present in the hot tenant but not the background tenant.
            reject("23503",()->jdbc.update("INSERT INTO "+event+
                " (tenant_id,id,task_id,actor_user_id,action_code,to_state,new_version,occurred_at) VALUES (?,?,?,?,?,?,?,?)",
                tenant(1),UUID.randomUUID(),taskId(HOT),MANAGER,"CREATED","OPEN",0L,java.sql.Timestamp.from(BASE)));
            reject("23503",()->jdbc.update("UPDATE "+projection+
                " SET source_version=999 WHERE tenant_id=? AND task_id=?",tenant(0),taskId(1)));
        }
        for(String s:List.of(HEAP,HASH))assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM %s.task_item t LEFT JOIN %s.task_timing_projection p
                ON p.tenant_id=t.tenant_id AND p.task_id=t.id AND p.source_version=t.row_version AND p.generation=1
            WHERE p.task_id IS NULL
            """.formatted(s,s),Long.class)).isZero();
    }
    private UUID taskId(int n){
        return jdbc.queryForObject("SELECT md5(?)::uuid",UUID.class,"task:"+n);
    }
    private void reject(String state,Runnable dml){
        assertThatThrownBy(dml::run).isInstanceOfSatisfying(DataAccessException.class,e->{
            assertThat(e.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class,
                sql->assertThat(sql.getSQLState()).isEqualTo(state));
        });
    }
    private void pruningEvidence()throws Exception{
        for(String table:TABLES){
            String relation=HASH+"."+table;
            String child=jdbc.queryForObject("SELECT tableoid::regclass::text FROM "+relation+" WHERE tenant_id=? LIMIT 1",
                String.class,tenant(0));
            String plan=new TransactionTemplate(transactions).execute(status->{
                jdbc.execute("SET LOCAL plan_cache_mode='force_generic_plan'");
                jdbc.execute("PREPARE radar_hash64_prune(uuid) AS SELECT count(*) FROM "+relation+" WHERE tenant_id=$1");
                try{
                    return jdbc.queryForObject("EXPLAIN (ANALYZE, BUFFERS, WAL, SETTINGS, FORMAT JSON) EXECUTE radar_hash64_prune('"+tenant(0)+"')",String.class);
                }finally{
                    jdbc.execute("DEALLOCATE radar_hash64_prune");
                }
            });
            Files.writeString(REPORT.resolve(table+"-generic-pruning-plan.json"),plan);
            Files.writeString(REPORT.resolve(table+"-expected-child.txt"),child+"\n");
        }
    }
    private AppliedFilter filter(boolean completed){
        return new AppliedFilter(Perspective.MINE_ASSIGNED,
            completed?Set.of(TaskState.COMPLETED,TaskState.ARCHIVED):EnumSet.complementOf(EnumSet.of(TaskState.ARCHIVED)),
            completed?Set.of(EARLY_50):null,completed?DateBasis.COMPLETED:DateBasis.DUE,
            LocalDate.of(2026,11,1),LocalDate.of(2026,12,1),"UTC",false,BASE,BASE.plusSeconds(30*86400));
    }
    private record Arm(String name,String schema,boolean optimize,boolean projection){}
    private static final List<Arm> ARMS=List.of(new Arm("heap-current",HEAP,true,false),
        new Arm("hash64-current",HASH,true,false),new Arm("heap-projection",HEAP,false,true),
        new Arm("hash64-projection",HASH,false,true));
    // Exactly the shared semantic columns in TaskCalendarQueryService.prepareShadow.
    // Reference SQL exposes extra intermediate aggregates not part of the page.
    // Require each named column; never compare an inferred intersection.
    private static final List<String> PAGE_COLUMNS=List.of(
        "id","status","due_at","row_version","created_at","title","assignee_user_id","created_by",
        "tenant_id","evaluated_at","completion_evidence","completed_at","original_due_at",
        "original_evidence","deadline_changed","d","p","e","saved","timeliness","direction",
        "magnitude_micros","severity","original_outcome","selected_date");
    private record Row(UUID id,Instant date,Map<String,Object> values){}
    private QueryPlan query(Arm a,UUID tenant,AppliedFilter f,int limit,Cursor after){
        return prepareQuery(true,a.optimize(),a.projection(),f,CUT,tenant,STAFF,limit,after,false);
    }
    private static RowMapper<Row> rowMapper(){
        return (rs,n)->{
            Map<String,Object> values=new TreeMap<>();
            for(String column:PAGE_COLUMNS){
                Object value=rs.getObject(column);
                // PostgreSQL NUMERIC equality is semantic, not scale equality.
                if(value instanceof java.math.BigDecimal decimal)value=decimal.stripTrailingZeros();
                values.put(column,value);
            }
            return new Row(rs.getObject("id",UUID.class),rs.getTimestamp("selected_date").toInstant(),values);
        };
    }
    private List<Row> read(Arm a,QueryPlan q){
        return jdbc.query(sql(a.schema(),q.sql()),q.bind(),rowMapper());
    }
    private void explain(Arm a,QueryPlan q,String label)throws Exception{
        String plan=jdbc.query("EXPLAIN (ANALYZE, BUFFERS, WAL, SETTINGS, FORMAT JSON) "+sql(a.schema(),q.sql()),q.bind(),
            rs->{if(!rs.next())throw new IllegalStateException("no plan");return rs.getString(1);});
        assertThat(plan).contains("Execution Time","Shared Hit Blocks");
        Files.writeString(REPORT.resolve(label+"-"+a.name()+"-plan.json"),plan);
    }
    private void measure(UUID tenant,AppliedFilter f,int limit,Cursor after,String label)throws Exception{
        Arm reference=new Arm("reference",HEAP,false,false);
        List<Row> expected=read(reference,query(reference,tenant,f,limit,after));
        assertThat(expected).isNotEmpty().allSatisfy(row->assertThat(row.values().get("tenant_id")).isEqualTo(tenant));
        var shadow=prepareShadow(f,CUT,tenant,STAFF,limit,after,false);
        for(String s:List.of(HEAP,HASH)){
            assertThat(jdbc.query(sql(s,shadow.sql()),shadow.bind(),(rs,n)->rs.getBoolean("equal_result"))).containsExactly(true);
        }
        List<QueryPlan> plans=ARMS.stream().map(a->query(a,tenant,f,limit,after)).toList();
        List<List<Long>> samples=new ArrayList<>();
        for(int i=0;i<ARMS.size();i++)samples.add(new ArrayList<>());
        // All arms see identical immutable data. Rotate arm order across samples.
        for(int round=-5;round<SAMPLES;round++)for(int j=0;j<ARMS.size();j++){
            int i=Math.floorMod(round+j,ARMS.size());
            long start=System.nanoTime();
            var observed=read(ARMS.get(i),plans.get(i));
            long nanos=System.nanoTime()-start;
            assertThat(observed).as(label+" / "+ARMS.get(i).name()+" / round "+round).containsExactlyElementsOf(expected);
            if(round>=0)samples.get(i).add(nanos);
        }
        for(int i=0;i<ARMS.size();i++){
            var a=ARMS.get(i);var values=samples.get(i);
            Files.writeString(REPORT.resolve(label+"-"+a.name()+"-samples.csv"),"nanos\n"+
                String.join("\n",values.stream().map(String::valueOf).toList())+"\n");
            var sorted=values.stream().sorted().toList();
            Files.writeString(REPORT.resolve("summary.csv"),String.format(Locale.ROOT,"%s,%s,%d,%.6f,%.6f%n",
                label,a.name(),values.size(),sorted.get(14)/1e6,sorted.get(28)/1e6),StandardOpenOption.APPEND);
            explain(a,plans.get(i),label);
        }
    }
    private static final List<RadarHash64PlannerProbe.Settings> SETTINGS=List.of(
        new RadarHash64PlannerProbe.Settings(true,"auto"),
        new RadarHash64PlannerProbe.Settings(false,"auto"),
        new RadarHash64PlannerProbe.Settings(true,"force_custom_plan"),
        new RadarHash64PlannerProbe.Settings(false,"force_custom_plan"),
        new RadarHash64PlannerProbe.Settings(true,"force_generic_plan"),
        new RadarHash64PlannerProbe.Settings(false,"force_generic_plan"));
    private static final RadarHash64PlannerProbe.Settings COMPARE=new RadarHash64PlannerProbe.Settings(false,"auto");
    private QueryPlan explicitTenant(UUID tenant,AppliedFilter f,int limit,Cursor after){
        var original=prepareQuery(true,true,false,f,CUT,tenant,STAFF,limit,after,false);
        String anchor="WHERE e.tenant_id=ce.tenant_id AND e.task_id=ce.task_id";
        assertThat(original.sql().split(java.util.regex.Pattern.quote(anchor),-1)).hasSize(2);
        String changed=original.sql().replace(anchor,"WHERE e.tenant_id=? AND e.tenant_id=ce.tenant_id AND e.task_id=ce.task_id");
        // LATERAL occurs before the first original placeholder.
        assertThat(original.sql().indexOf(anchor)).isLessThan(original.sql().indexOf('?'));
        return new QueryPlan(changed,(ps,offset)->{
            ps.setObject(offset+1,tenant);original.binder().bind(ps,offset+1);
        });
    }
    private QueryPlan indexedProjection(UUID tenant,AppliedFilter f,int limit,Cursor after){
        // Intentionally limited to the POC's personal EARLY_50 filter.
        // No new activation path: current projection coverage is already proven
        // for this static snapshot and the reference is checked independently.
        assertThat(f.perspective()).isEqualTo(Perspective.MINE_ASSIGNED);
        assertThat(f.dateBasis()).isEqualTo(DateBasis.COMPLETED);
        assertThat(f.timeliness()).containsExactly(EARLY_50);
        assertThat(f.states()).containsExactlyInAnyOrder(TaskState.COMPLETED,TaskState.ARCHIVED);
        String keys="""
            SELECT p.task_id AS id,p.completion_candidate_at AS selected_date
            FROM crm.task_timing_projection p
            JOIN LATERAL (
                SELECT t.* FROM crm.task_item t
                WHERE t.tenant_id=p.tenant_id AND t.id=p.task_id AND t.row_version=p.source_version
                OFFSET 0
            ) t ON TRUE
            WHERE p.tenant_id=? AND p.generation=1 AND p.policy_version='TASK_TIMELINESS_V1'
              AND p.completion_structural_code='VALID'
              AND p.completion_candidate_at>=? AND p.completion_candidate_at<? AND p.completion_candidate_at<=?
              AND t.status IN ('COMPLETED','ARCHIVED')
              AND (t.assignee_user_id=? OR t.created_by=?) AND t.assignee_user_id=?
              AND t.due_at>t.created_at AND p.completion_candidate_at>=t.created_at
              AND 2*(%s)<=(%s)
            """.formatted(TaskTimingEngine.signedMicros(true,"t.created_at","p.completion_candidate_at"),
                          TaskTimingEngine.signedMicros(true,"t.created_at","t.due_at"))
            +(after==null?"":" AND (p.completion_candidate_at,p.task_id)>(?,?) ")
            +" ORDER BY p.completion_candidate_at,p.task_id LIMIT ?";
        String relation=TaskTimingEngine.projectedRelation(false);
        String anchor="WHERE t.tenant_id=? AND ";
        assertThat(relation.split(java.util.regex.Pattern.quote(anchor),-1)).hasSize(2);
        relation=relation.replace(anchor,anchor+"t.id IN (SELECT id FROM page_keys) AND ");
        String statement="WITH page_keys AS MATERIALIZED ("+keys+") SELECT cal.*,k.selected_date FROM ("+
            relation+") cal JOIN page_keys k ON k.id=cal.id ORDER BY k.selected_date,k.id";
        return new QueryPlan(statement,(ps,offset)->{
            int i=offset+1;
            ps.setObject(i++,tenant);
            ps.setObject(i++,f.fromInclusive().atOffset(ZoneOffset.UTC));
            ps.setObject(i++,f.toExclusive().atOffset(ZoneOffset.UTC));
            ps.setObject(i++,CUT.atOffset(ZoneOffset.UTC));
            ps.setObject(i++,STAFF);ps.setObject(i++,STAFF);ps.setObject(i++,STAFF);
            if(after!=null){ps.setObject(i++,after.lastDate().atOffset(ZoneOffset.UTC));ps.setObject(i++,after.lastTaskId());}
            ps.setInt(i++,limit+1);
            ps.setObject(i++,CUT.atOffset(ZoneOffset.UTC));ps.setObject(i++,tenant);
            ps.setObject(i++,STAFF);ps.setObject(i,STAFF);
        });
    }
    private QueryPlan candidate(String kind,UUID tenant,AppliedFilter f,int limit,Cursor after){
        return switch(kind){
            case "current" -> prepareQuery(true,true,false,f,CUT,tenant,STAFF,limit,after,false);
            case "tenant-lateral" -> explicitTenant(tenant,f,limit,after);
            case "indexed-projection" -> indexedProjection(tenant,f,limit,after);
            // DUE stays on current bounded page-key-first SQL.
            case "hybrid" -> f.dateBasis()==DateBasis.DUE?
                prepareQuery(true,true,false,f,CUT,tenant,STAFF,limit,after,false):indexedProjection(tenant,f,limit,after);
            default -> throw new IllegalArgumentException("Unknown test candidate");
        };
    }
    private void plannerCell(String matrix,String label,String schema,String kind,QueryPlan q,
                             RadarHash64PlannerProbe.Settings settings,List<Row> expected)throws Exception{
        var probe=new RadarHash64PlannerProbe(jdbc,transactions);
        assertThat(schema).isIn(HEAP,"radar_poc_hash8","radar_poc_hash16","radar_poc_hash32",HASH);
        String layout=schema.substring("radar_poc_".length());
        String stem=matrix+"-"+label+"-"+layout+"-"+kind+"-"+settings.label();
        var o=probe.run(sql(schema,q.sql()),q,settings,rowMapper(),expected,SAMPLES);
        var sorted=o.nanos().stream().sorted().toList();
        Files.writeString(REPORT.resolve(stem+"-samples.csv"),"nanos\n"+
            String.join("\n",o.nanos().stream().map(String::valueOf).toList())+"\n");
        Files.writeString(REPORT.resolve(stem+"-plan.json"),o.plan());
        Files.writeString(REPORT.resolve(stem+"-settings.txt"),o.environment());
        Files.writeString(REPORT.resolve("planner-summary.csv"),String.format(Locale.ROOT,
            "%s,%s,%s,%s,%s,%s,%d,%.6f,%.6f,%d,%d%n",matrix,label,layout,kind,
            settings.jit()?"on":"off",settings.mode(),SAMPLES,sorted.get(14)/1e6,sorted.get(28)/1e6,o.custom(),o.generic()),
            StandardOpenOption.APPEND);
    }
    private void plannerMatrix()throws Exception{
        Files.writeString(REPORT.resolve("planner-summary.csv"),
            "matrix,variant,layout,query,jit,mode,samples,p50_ms,p95_ms,custom_plans,generic_plans\n");
        Arm reference=new Arm("reference",HEAP,false,false);
        for(int id:List.of(0,1))for(boolean completed:new boolean[]{false,true})for(int limit:List.of(20,100)){
            UUID t=tenant(id);var f=filter(completed);
            String label=(id==0?"hot":"background")+"-"+(completed?"completed-early":"due")+"-"+limit;
            List<Row> first=read(reference,query(reference,t,f,limit,null));
            assertThat(first).hasSize(limit+1);
            Row last=first.get(limit-1);
            Cursor next=new Cursor(t,STAFF,f,limit,last.date(),last.id(),false);
            for(boolean following:new boolean[]{false,true}){
                Cursor after=following?next:null;
                String variant=label+(following?"-next":"-first");
                List<Row> expected=following?read(reference,query(reference,t,f,limit,after)):first;
                // Same fixed settings for full candidate matrix (64 cells).
                // Alternate execution order by page to reduce sequential bias.
                var layouts=following?List.of(HASH,HEAP):List.of(HEAP,HASH);
                var kinds=following?List.of("hybrid","current"):List.of("current","hybrid");
                for(String schema:layouts)for(String kind:kinds)
                    plannerCell("candidate",variant,schema,kind,candidate(kind,t,f,limit,after),COMPARE,expected);
                // Focused factorial: the two hot pages with the largest prior concern.
                if(id==0&&completed&&((limit==20&&!following)||(limit==100&&following))){
                    for(var settings:SETTINGS)for(String schema:layouts)
                        for(String kind:List.of("current","tenant-lateral","indexed-projection"))
                            plannerCell("factorial",variant,schema,kind,candidate(kind,t,f,limit,after),settings,expected);
                }
            }
        }
        Files.writeString(REPORT.resolve("planner-result.txt"),"STATIC_CANDIDATE_PARITY_PASS\nNO_RUNTIME_ACTIVATION\n");
    }
    private void malformedTerminalParity(){
        for(String schema:List.of(HEAP,HASH)){
            new TransactionTemplate(transactions).executeWithoutResult(status->{
                status.setRollbackOnly();
                UUID t=tenant(1);var f=filter(true);
                var reference=new Arm("reference",schema,false,false);
                var first=read(reference,query(reference,t,f,20,null));
                UUID invalid=first.getFirst().id();
                // Conflict outside the requested date interval; full canonical
                // terminal validation must still exclude this task.
                jdbc.update("INSERT INTO "+schema+".task_event (tenant_id,id,task_id,actor_user_id,action_code,from_state,to_state,new_version,occurred_at) VALUES (?,?,?,?,?,?,?,?,?)",
                    t,UUID.randomUUID(),invalid,MANAGER,"CANCELLED","COMPLETED","CANCELLED",99L,java.sql.Timestamp.from(BASE.plusSeconds(40*86400)));
                String canonical=sql(schema,TaskTimingEngine.projectionPoint());
                assertThat(jdbc.update("UPDATE "+schema+".task_timing_projection p SET completion_structural_code=q.structural_code,completion_candidate_at=q.completion_candidate_at,original_evidence=q.original_evidence,original_due_at=q.original_due_at,deadline_changed=q.deadline_changed FROM ("+
                    canonical+") q WHERE p.tenant_id=q.tenant_id AND p.task_id=q.id AND p.generation=1",
                    t,invalid,t,invalid,2L)).isEqualTo(1);
                var expected=read(reference,query(reference,t,f,20,null));
                assertThat(expected).hasSize(21).noneMatch(row->row.id().equals(invalid));
                for(String kind:List.of("tenant-lateral","indexed-projection")){
                    var q=candidate(kind,t,f,20,null);
                    assertThat(jdbc.query(sql(schema,q.sql()),q.bind(),rowMapper())).containsExactlyElementsOf(expected);
                }
            });
        }
    }
    private record CountLayout(String schema,int buckets){
        String label(){return schema.substring("radar_poc_".length());}
    }
    private static final List<CountLayout> COUNT_LAYOUTS=List.of(
        new CountLayout(HEAP,0),new CountLayout("radar_poc_hash8",8),
        new CountLayout("radar_poc_hash16",16),new CountLayout("radar_poc_hash32",32),new CountLayout(HASH,64));

    private void copyCountLayout(CountLayout l){
        String schema=l.schema();
        for(String t:TABLES){
            String source=HEAP+"."+t,destination=schema+"."+t;
            jdbc.update("INSERT INTO "+destination+" SELECT * FROM "+source);
            jdbc.execute("ANALYZE "+destination);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+destination,Long.class))
                .isEqualTo(jdbc.queryForObject("SELECT count(*) FROM "+source,Long.class));
            assertThat(jdbc.queryForObject("SELECT EXISTS ((SELECT * FROM "+destination+" EXCEPT ALL SELECT * FROM "+source+
                ") UNION ALL (SELECT * FROM "+source+" EXCEPT ALL SELECT * FROM "+destination+"))",Boolean.class)).isFalse();
            assertThat(jdbc.queryForObject("SELECT count(DISTINCT tableoid) FROM "+destination+" WHERE tenant_id=?",Integer.class,tenant(0))).isEqualTo(1);
        }
        String item=schema+".task_item",event=schema+".task_event",projection=schema+".task_timing_projection";
        reject("23505",()->jdbc.update("INSERT INTO "+item+" SELECT * FROM "+item+" WHERE tenant_id=? LIMIT 1",tenant(0)));
        reject("23505",()->jdbc.update("UPDATE "+item+" SET created_request_key='poc-create-1' WHERE tenant_id=? AND id=md5('task:2')::uuid",tenant(0)));
        reject("23505",()->jdbc.update("INSERT INTO "+event+
            " (tenant_id,id,task_id,actor_user_id,action_code,to_state,new_version,occurred_at) VALUES (?,?,?,?,?,?,?,?)",
            tenant(0),UUID.randomUUID(),taskId(1),MANAGER,"CREATED","OPEN",0L,java.sql.Timestamp.from(BASE)));
        reject("23505",()->jdbc.update("INSERT INTO "+event+
            " (tenant_id,id,task_id,actor_user_id,action_code,to_state,new_version,occurred_at,request_key) VALUES (?,?,?,?,?,?,?,?,?)",
            tenant(0),UUID.randomUUID(),taskId(1),MANAGER,"CREATED","OPEN",999L,java.sql.Timestamp.from(BASE),"poc-event-"+taskId(1)+"-0"));
        reject("23503",()->jdbc.update("INSERT INTO "+event+
            " (tenant_id,id,task_id,actor_user_id,action_code,to_state,new_version,occurred_at) VALUES (?,?,?,?,?,?,?,?)",
            tenant(1),UUID.randomUUID(),taskId(HOT),MANAGER,"CREATED","OPEN",0L,java.sql.Timestamp.from(BASE)));
        reject("23503",()->jdbc.update("UPDATE "+projection+
            " SET source_version=999 WHERE tenant_id=? AND task_id=?",tenant(0),taskId(1)));
    }
    private void countStorage(CountLayout l)throws Exception{
        for(String t:TABLES){
            String relation=l.schema()+"."+t;
            // Include all leaf heaps (including empty partitions), indexes
            // and TOAST; a partitioned parent has no physical storage.
            var sizes=jdbc.queryForMap("""
                WITH leaves AS (
                  SELECT CAST(? AS regclass) AS oid WHERE ?=0
                  UNION ALL
                  SELECT relid FROM pg_partition_tree(CAST(? AS regclass)) WHERE isleaf AND ?>0
                )
                SELECT count(*) AS leaves,COALESCE(sum(pg_table_size(oid)),0) AS table_bytes,
                    COALESCE(sum(pg_indexes_size(oid)),0) AS index_bytes,
                    COALESCE(sum(pg_total_relation_size(oid)),0) AS total_bytes FROM leaves
                """,relation,l.buckets(),relation,l.buckets());
            assertThat(((Number)sizes.get("leaves")).intValue()).isEqualTo(Math.max(1,l.buckets()));
            Files.writeString(REPORT.resolve("count-storage.csv"),String.format(Locale.ROOT,"%s,%s,%d,%s,%s,%s%n",
                l.label(),t,Math.max(1,l.buckets()),sizes.get("table_bytes"),sizes.get("index_bytes"),sizes.get("total_bytes")),StandardOpenOption.APPEND);
            var distribution=jdbc.queryForList("SELECT tableoid::regclass::text AS leaf,count(*) AS rows,count(DISTINCT tenant_id) AS tenants FROM "+
                relation+" GROUP BY tableoid ORDER BY leaf");
            long sum=distribution.stream().mapToLong(r->((Number)r.get("rows")).longValue()).sum();
            assertThat(sum).isEqualTo(jdbc.queryForObject("SELECT count(*) FROM "+HEAP+"."+t,Long.class));
            Files.writeString(REPORT.resolve("count-"+l.label()+"-"+t+"-distribution.txt"),distribution.toString());
        }
    }
    private void countPruning(CountLayout l)throws Exception{
        if(l.buckets()==0)return;
        for(String t:TABLES)for(int id:List.of(0,1)){
            String relation=l.schema()+"."+t;
            UUID key=tenant(id);
            String expected=jdbc.queryForObject("SELECT tableoid::regclass::text FROM "+relation+" WHERE tenant_id=? LIMIT 1",String.class,key);
            String plan=new TransactionTemplate(transactions).execute(status->{
                jdbc.execute("SET LOCAL plan_cache_mode='force_generic_plan'");
                jdbc.execute("SET LOCAL jit=off");
                jdbc.execute("PREPARE radar_count_prune(uuid) AS SELECT count(*) FROM "+relation+" WHERE tenant_id=$1");
                try{
                    return jdbc.queryForObject("EXPLAIN (ANALYZE, BUFFERS, WAL, SETTINGS, FORMAT JSON) EXECUTE radar_count_prune('"+key+"')",String.class);
                }finally{jdbc.execute("DEALLOCATE radar_count_prune");}
            });
            String stem="count-"+l.label()+"-"+t+"-"+(id==0?"hot":"background");
            Files.writeString(REPORT.resolve(stem+"-generic-pruning-plan.json"),plan);
            Files.writeString(REPORT.resolve(stem+"-expected-child.txt"),expected+"\n");
        }
    }
    private void countMatrix()throws Exception{
        List<CountLayout> created=new ArrayList<>();
        try{
            for(CountLayout l:COUNT_LAYOUTS)if(l.buckets()>0&&l.buckets()<64){
                jdbc.execute("CREATE SCHEMA "+l.schema());created.add(l);
                layout(l.schema(),l.buckets());
                copyCountLayout(l);
            }
            Files.writeString(REPORT.resolve("count-storage.csv"),"layout,relation,leaves,table_bytes,index_bytes,total_bytes\n");
            for(CountLayout l:COUNT_LAYOUTS){
                countStorage(l);countPruning(l);
                // Existing heap/hash64 write probes are already present.
                if(l.buckets()>0&&l.buckets()<64)writeProbe(l.schema());
            }
            Arm reference=new Arm("reference",HEAP,false,false);
            int variantIndex=0;
            for(int id:List.of(0,1))for(boolean completed:new boolean[]{false,true})for(int limit:List.of(20,100)){
                UUID t=tenant(id);var f=filter(completed);
                String label=(id==0?"hot":"background")+"-"+(completed?"completed-early":"due")+"-"+limit;
                List<Row> first=read(reference,query(reference,t,f,limit,null));
                assertThat(first).hasSize(limit+1);
                Row last=first.get(limit-1);Cursor next=new Cursor(t,STAFF,f,limit,last.date(),last.id(),false);
                for(boolean following:new boolean[]{false,true}){
                    Cursor after=following?next:null;
                    String variant=label+(following?"-next":"-first");
                    List<Row> expected=following?read(reference,query(reference,t,f,limit,after)):first;
                    // Rotate layout and query order rather than always giving
                    // the largest/smallest layout the warmest execution slot.
                    List<CountLayout> order=new ArrayList<>(COUNT_LAYOUTS);
                    Collections.rotate(order,variantIndex%order.size());
                    if(variantIndex%2!=0)Collections.reverse(order);
                    var kinds=variantIndex%2==0?List.of("current","hybrid"):List.of("hybrid","current");
                    for(CountLayout l:order)for(String kind:kinds)
                        plannerCell("partition-count",variant,l.schema(),kind,candidate(kind,t,f,limit,after),COMPARE,expected);
                    if(id==0&&completed&&((limit==20&&!following)||(limit==100&&following))){
                        var normal=new RadarHash64PlannerProbe.Settings(true,"auto");
                        Collections.reverse(order);
                        for(CountLayout l:order)for(String kind:kinds)
                            plannerCell("partition-jit",variant,l.schema(),kind,candidate(kind,t,f,limit,after),normal,expected);
                    }
                    variantIndex++;
                }
            }
            Files.writeString(REPORT.resolve("count-result.txt"),"FIVE_LAYOUT_STATIC_PARITY_PASS\nNO_RUNTIME_ACTIVATION\n");
        }finally{
            Collections.reverse(created);
            for(CountLayout l:created)jdbc.execute("DROP SCHEMA "+l.schema()+" CASCADE");
        }
    }
    private void writeProbe(String schema)throws Exception{
        // EXPLAIN ANALYZE executes UPDATE: rollback is mandatory, no production DML.
        String plan=new TransactionTemplate(transactions).execute(status->{
            status.setRollbackOnly();
            return jdbc.queryForObject("EXPLAIN (ANALYZE, BUFFERS, WAL, SETTINGS, FORMAT JSON) UPDATE "+schema+
                ".task_item SET row_version=row_version+1 WHERE tenant_id=? AND id=md5('task:1')::uuid",String.class,tenant(0));
        });
        assertThat(plan).contains("WAL Records","Execution Time");
        Files.writeString(REPORT.resolve(schema+"-update-rollback-plan.json"),plan);
        assertThat(jdbc.queryForObject("SELECT row_version FROM "+schema+".task_item WHERE tenant_id=? AND id=md5('task:1')::uuid",Long.class,tenant(0))).isZero();
    }
    @Test void identicalSourceHash64IndexesProjectionAndKeyset()throws Exception{
        assertThat(jdbc.queryForObject("SHOW server_version_num",Integer.class)).isBetween(170000,179999);
        Files.createDirectories(REPORT);
        inventory();
        Files.writeString(REPORT.resolve("summary.csv"),"variant,arm,samples,p50_ms,p95_ms\n");
        boolean heap=false,hash=false;
        try{
            jdbc.execute("CREATE SCHEMA "+HEAP);heap=true;
            jdbc.execute("CREATE SCHEMA "+HASH);hash=true;
            layout(HEAP,false);layout(HASH,true);
            seed(tenant(0),HOT);
            for(int i=1;i<=BACKGROUND_TENANTS;i++)seed(tenant(i),BACKGROUND_TASKS);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+HEAP+".task_item",Long.class))
                .isEqualTo((long)HOT+BACKGROUND_TENANTS*BACKGROUND_TASKS);
            compareLayouts();
            pruningEvidence();
            for(int id:List.of(0,1))for(boolean completed:new boolean[]{false,true})for(int limit:List.of(20,100)){
                UUID t=tenant(id);var f=filter(completed);
                String label=(id==0?"hot":"background")+"-"+(completed?"completed-early":"due")+"-"+limit;
                measure(t,f,limit,null,label+"-first");
                Arm a=ARMS.getFirst();
                var first=read(a,query(a,t,f,limit,null));
                assertThat(first).as(label+" must contain a next page in the fixed fixture").hasSize(limit+1);
                var last=first.get(limit-1);
                var cursor=new Cursor(t,STAFF,f,limit,last.date(),last.id(),false);
                measure(t,f,limit,cursor,label+"-next");
            }
            writeProbe(HEAP);writeProbe(HASH);
            malformedTerminalParity();
            Files.writeString(REPORT.resolve("malformed-parity.txt"),"OUT_OF_RANGE_TERMINAL_CONFLICT_PASS_BOTH_LAYOUTS\n");
            plannerMatrix();
            countMatrix();
            Files.writeString(REPORT.resolve("result.txt"),"LAYOUT_AND_STATIC_PARITY_PASS\nPERFORMANCE_OBSERVATION_ONLY\nNO_RUNTIME_ACTIVATION\n");
        }finally{
            if(hash)jdbc.execute("DROP SCHEMA "+HASH+" CASCADE");
            if(heap)jdbc.execute("DROP SCHEMA "+HEAP+" CASCADE");
        }
    }
}
