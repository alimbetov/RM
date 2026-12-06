package kz.rm.tasks;

import jakarta.annotation.PostConstruct;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.ReportingHierarchyService;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Internal calendar/list read model. All membership predicates precede LIMIT.
 * No HTTP token, UI state, mutable task operation or separate timing policy.
 */
@Service
public class TaskCalendarQueryService {
    public enum Perspective { ALL_VISIBLE,MINE_CREATED,MINE_ASSIGNED }
    public enum DateBasis { DUE,COMPLETED }
    public record Filter(Perspective perspective,Set<TaskState> states,
            Set<TaskTimingSnapshot.Timeliness> timeliness,DateBasis dateBasis,
            LocalDate dateFrom,LocalDate dateTo,String zone,boolean undated) {
        public Filter {
            states=copy(states);timeliness=copy(timeliness);
        }
    }
    public record AppliedFilter(Perspective perspective,Set<TaskState> states,
            Set<TaskTimingSnapshot.Timeliness> timeliness,DateBasis dateBasis,
            LocalDate dateFrom,LocalDate dateTo,String zone,boolean undated,
            Instant fromInclusive,Instant toExclusive) {
        public AppliedFilter {states=copy(states);timeliness=copy(timeliness);}
    }
    /** Internal cursor, not an authorization grant or transport format. */
    public record Cursor(UUID tenantId,UUID actorId,AppliedFilter filter,int limit,
                         Instant lastDate,UUID lastTaskId,boolean managed) {
        public Cursor(UUID tenantId,UUID actorId,AppliedFilter filter,int limit,Instant lastDate,UUID lastTaskId){
            this(tenantId,actorId,filter,limit,lastDate,lastTaskId,false);
        }
    }
    public record Item(TaskTimingSnapshot timing,TaskTitlePolicy.TitleCode titleCode,Instant selectedDate) {}
    public record Page(Instant evaluatedAt,AppliedFilter appliedFilter,List<Item> items,
                       boolean hasMore,Cursor nextCursor) {
        public Page {items=List.copyOf(items);}
    }

    private final JdbcTemplate jdbc;
    private final TenantAuthorization auth;
    private final Clock clock;
    private final ReportingHierarchyService hierarchy;
    private boolean pg;
    @org.springframework.beans.factory.annotation.Value("${rm.tasks.timing-projection.shadow-enabled:false}")
    private boolean projectionShadow;
    @org.springframework.beans.factory.annotation.Value("${rm.tasks.timing-projection.writer-enabled:false}")
    private boolean projectionWriterEnabled;
    public TaskCalendarQueryService(JdbcTemplate jdbc,TenantAuthorization auth,Clock clock,ReportingHierarchyService hierarchy){
        this.jdbc=jdbc;this.auth=auth;this.clock=clock;this.hierarchy=hierarchy;
    }
    @PostConstruct void initialize(){
        String db=jdbc.execute((ConnectionCallback<String>) c->c.getMetaData().getDatabaseProductName());
        if(!"PostgreSQL".equals(db)&&!"H2".equals(db))throw new IllegalStateException("TASK_TIMING_UNSUPPORTED_DATABASE");
        pg="PostgreSQL".equals(db);
    }
    private static <E extends Enum<E>> Set<E> copy(Set<E> in){
        if(in==null)return null;
        if(in.isEmpty()||in.stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("TASK_CALENDAR_EMPTY_OR_NULL_SELECTION");
        return Set.copyOf(in);
    }
    private static AppliedFilter normalize(Filter f,Instant cutoff){
        if(f==null)f=new Filter(null,null,null,null,null,null,null,false);
        Perspective perspective=f.perspective()==null?Perspective.ALL_VISIBLE:f.perspective();
        DateBasis basis=f.dateBasis()==null?DateBasis.DUE:f.dateBasis();
        String zone=f.zone()==null?"UTC":f.zone();
        if(!ZoneId.getAvailableZoneIds().contains(zone))
            throw new IllegalArgumentException("TASK_CALENDAR_ZONE_INVALID");
        ZoneId z=ZoneId.of(zone);
        Set<TaskState> states=f.states()==null?EnumSet.complementOf(EnumSet.of(TaskState.ARCHIVED)):f.states();
        LocalDate from=f.dateFrom(),to=f.dateTo();
        if(f.undated()){
            if(basis!=DateBasis.DUE||from!=null||to!=null)
                throw new IllegalArgumentException("TASK_CALENDAR_UNDATED_INVALID");
            return new AppliedFilter(perspective,states,f.timeliness(),basis,null,null,zone,true,null,null);
        }
        if(from==null&&to==null){
            from=cutoff.atZone(z).toLocalDate().withDayOfMonth(1);to=from.plusMonths(1);
        }
        if(from==null||to==null||!from.isBefore(to)||ChronoUnit.DAYS.between(from,to)>93)
            throw new IllegalArgumentException("TASK_CALENDAR_RANGE_INVALID");
        if(from.getYear()<1||to.getYear()>9999)
            throw new IllegalArgumentException("TASK_CALENDAR_RANGE_INVALID");
        Instant start=from.atStartOfDay(z).toInstant(),end=to.atStartOfDay(z).toInstant();
        TaskTimingQueryService.requireSupported(start);TaskTimingQueryService.requireSupported(end);
        // Entirely skipped local dates (e.g. a historic zone date-line jump)
        // may map to an empty instant interval. Return an empty dated page,
        // rather than moving tasks into an invented date.
        if(end.isBefore(start))throw new IllegalArgumentException("TASK_CALENDAR_RANGE_INVALID");
        return new AppliedFilter(perspective,states,f.timeliness(),basis,from,to,zone,false,start,end);
    }
    private static void verifyCursor(Cursor c,UUID user,UUID tenant,AppliedFilter f,int limit){
        if(c==null)return;
        if(!tenant.equals(c.tenantId())||!user.equals(c.actorId())||!f.equals(c.filter())||
            limit!=c.limit()||c.lastTaskId()==null)
            throw new IllegalArgumentException("TASK_CALENDAR_CURSOR_INVALID");
        if(f.undated()){
            if(c.lastDate()!=null)throw new IllegalArgumentException("TASK_CALENDAR_CURSOR_INVALID");
        }else{
            Instant d=c.lastDate();
            if(d==null||d.getNano()%1000!=0||d.isBefore(f.fromInclusive())||!d.isBefore(f.toExclusive()))
                throw new IllegalArgumentException("TASK_CALENDAR_CURSOR_INVALID");
            TaskTimingQueryService.requireSupported(d);
        }
    }
    private static String marks(int count){return String.join(",",Collections.nCopies(count,"?"));}
    private static void timestamp(PreparedStatement ps,int index,Instant instant)throws SQLException{
        ps.setObject(index,instant.atOffset(ZoneOffset.UTC),Types.TIMESTAMP_WITH_TIMEZONE);
    }
    /** Transport keyset coordinates are never accepted as identity or authority. */
    @Transactional
    public Page listMineAfter(VerifiedActor actor,UUID tenant,Filter filter,int limit,Instant afterDate,UUID afterTaskId){
        if(actor==null||tenant==null)throw new SecurityException("TASK_VERIFIED_TENANT_REQUIRED");
        if(afterTaskId==null&&afterDate!=null)throw new IllegalArgumentException("TASK_CALENDAR_CURSOR_INVALID");
        return listScoped(actor,tenant,filter,limit,null,false,afterDate,afterTaskId);
    }

    @Transactional
    public Page listMine(VerifiedActor actor,UUID tenant,Filter filter,int limit,Cursor after){
        return listScoped(actor,tenant,filter,limit,after,false);
    }

    @Transactional
    public Page listManagedAfter(VerifiedActor actor,UUID tenant,Filter filter,int limit,Instant afterDate,UUID afterTaskId){
        if(actor==null||tenant==null)throw new SecurityException("TASK_VERIFIED_TENANT_REQUIRED");
        if(afterTaskId==null&&afterDate!=null)throw new IllegalArgumentException("TASK_CALENDAR_CURSOR_INVALID");
        return listScoped(actor,tenant,filter,limit,null,true,afterDate,afterTaskId);
    }

    @Transactional
    public Page listManaged(VerifiedActor actor,UUID tenant,Filter filter,int limit,Cursor after){
        return listScoped(actor,tenant,filter,limit,after,true);
    }

    private Page listScoped(VerifiedActor actor,UUID tenant,Filter filter,int limit,Cursor after,boolean managed){
        return listScoped(actor,tenant,filter,limit,after,managed,null,null);
    }

    private Page listScoped(VerifiedActor actor,UUID tenant,Filter filter,int limit,Cursor after,boolean managed,
                            Instant afterDate,UUID afterTaskId){
        if(actor==null||tenant==null)throw new SecurityException("TASK_VERIFIED_TENANT_REQUIRED");
        UUID user=actor.userId();
        if(managed)hierarchy.requireManagementScope(actor,tenant);else auth.requireTaskRead(user,tenant);
        if(limit<1||limit>100)throw new IllegalArgumentException("TASK_CALENDAR_LIMIT_INVALID");
        Instant cutoff=clock.instant().truncatedTo(ChronoUnit.MICROS);
        TaskTimingQueryService.requireSupported(cutoff);
        AppliedFilter f=normalize(filter,cutoff);
        // HTTP coordinates are bound to the same admitted cutoff and normalized
        // filter used by the SQL query, including a default-month rollover.
        if(afterTaskId!=null)after=new Cursor(tenant,user,f,limit,afterDate,afterTaskId,managed);
        verifyCursor(after,user,tenant,f,limit);
        if(after!=null&&after.managed()!=managed)throw new IllegalArgumentException("TASK_CALENDAR_CURSOR_INVALID");
        QueryPlan query=prepareQuery(pg,pg,false,f,cutoff,tenant,user,limit,after,managed);
        List<Item> rows=jdbc.query(query.sql(),query.bind(),(rs,n)->new Item(
            TaskTimingQueryService.map(rs),TaskTitlePolicy.calendarCode(rs.getString("title")),
            TaskTimingQueryService.instant(rs,"selected_date")));
        // Qualification only: reference stays authoritative. Both arms execute
        // inside one statement snapshot in the shadow plan. No production switch.
        if(projectionShadow&&projectionWriterEnabled&&pg){
            QueryPlan shadow=prepareShadow(f,cutoff,tenant,user,limit,after,managed);
            var compared=jdbc.query(shadow.sql(),shadow.bind(),(rs,n)->rs.getBoolean("equal_result"));
            if(compared.size()!=1||!compared.getFirst())
                throw new IllegalStateException("TASK_PROJECTION_SHADOW_MISMATCH");
        }
        boolean more=rows.size()>limit;
        List<Item> items=List.copyOf(rows.subList(0,Math.min(rows.size(),limit)));
        Cursor next=null;
        if(more){
            Item last=items.getLast();next=new Cursor(tenant,user,f,limit,last.selectedDate(),last.timing().taskId(),managed);
        }
        actor.userId(); // fail closed if access token expired during query
        return new Page(cutoff,f,items,more,next);
    }
    // Qualification-only comparison of exact page rows, including ordering
    // keys and all mapped evidence. Missing/stale coverage cannot pass.
    static QueryPlan prepareShadow(AppliedFilter f,Instant cutoff,UUID tenant,UUID user,int limit,Cursor after){
        return prepareShadow(f,cutoff,tenant,user,limit,after,false);
    }
    static QueryPlan prepareShadow(AppliedFilter f,Instant cutoff,UUID tenant,UUID user,int limit,Cursor after,boolean managed){
        var reference=prepareQuery(true,false,false,f,cutoff,tenant,user,limit,after,managed);
        var candidate=indexedProjectionEligible(f)
            ?prepareIndexedProjection(f,cutoff,tenant,user,limit,after,managed)
            :prepareQuery(true,false,true,f,cutoff,tenant,user,limit,after,managed);
        String columns="id,status,due_at,row_version,created_at,title,assignee_user_id,created_by,tenant_id,evaluated_at,"+
            "completion_evidence,completed_at,original_due_at,original_evidence,deadline_changed,d,p,e,saved,timeliness,direction,magnitude_micros,severity,original_outcome,selected_date";
        String sql="WITH ref AS MATERIALIZED ("+reference.sql()+"), candidate AS MATERIALIZED ("+candidate.sql()+") "+
            "SELECT NOT EXISTS (SELECT 1 FROM crm.task_item t LEFT JOIN crm.task_timing_projection p "+
            "ON p.tenant_id=t.tenant_id AND p.task_id=t.id AND p.generation=1 AND p.source_version=t.row_version "+
            "AND p.policy_version='TASK_TIMELINESS_V1' WHERE t.tenant_id=? AND p.task_id IS NULL) "+
            "AND NOT EXISTS ((SELECT "+columns+" FROM ref EXCEPT ALL SELECT "+columns+" FROM candidate) "+
            "UNION ALL (SELECT "+columns+" FROM candidate EXCEPT ALL SELECT "+columns+" FROM ref)) AS equal_result";
        return new QueryPlan(sql,(ps,base)->{
            reference.binder().bind(ps,base);
            int offset=(int)reference.sql().chars().filter(c->c=='?').count();
            candidate.binder().bind(ps,base+offset);
            int count=(int)candidate.sql().chars().filter(c->c=='?').count();
            ps.setObject(base+offset+count+1,tenant);
        });
    }

    // Qualification-only same-statement proof and candidate page parity.
    // This is not an authorization decision or a production read route.
    static QueryPlan prepareFencedShadow(AppliedFilter f,Instant cutoff,UUID tenant,UUID user,
            int limit,Cursor after,boolean managed,long epoch){
        if(epoch<1)throw new IllegalArgumentException("TASK_PROJECTION_EPOCH_INVALID");
        var shadow=prepareShadow(f,cutoff,tenant,user,limit,after,managed);
        String fence=TaskTimingProjectionReconciliation.currentFenceSql();
        String sql="WITH coverage AS MATERIALIZED ("+fence+"), comparison AS MATERIALIZED ("+
            shadow.sql()+") SELECT current_coverage AND equal_result AS equal_result FROM coverage CROSS JOIN comparison";
        return new QueryPlan(sql,(ps,offset)->{
            TaskTimingProjectionReconciliation.bindCurrentFence(ps,offset,tenant,epoch);
            shadow.binder().bind(ps,offset+(int)fence.chars().filter(ch->ch=='?').count());
        });
    }

    // Indexed completion candidate, qualification/shadow only. The authoritative
    // online read still uses the reference path. The same-statement coverage
    // check in prepareShadow is mandatory: a missing/stale row cannot be an
    // empty result or a silently skipped task. No activation based on historical
    // reconciliation observations.
    static boolean indexedProjectionEligible(AppliedFilter f){
        return !f.undated()&&f.dateBasis()==DateBasis.COMPLETED
            &&Set.of(TaskTimingSnapshot.Timeliness.EARLY_50).equals(f.timeliness());
    }

    static QueryPlan prepareIndexedProjection(AppliedFilter f,Instant cutoff,UUID tenant,
            UUID user,int limit,Cursor after,boolean managed){
        if(!indexedProjectionEligible(f))throw new IllegalArgumentException("TASK_INDEXED_PROJECTION_FILTER");
        var states=f.states().stream().sorted().toList();
        // The lateral fence retains the ordered projection candidate and
        // live task lookup. Filter membership, date, source version and
        // timing before LIMIT. No cached membership or permission facts.
        String keys="""
            SELECT t.id,t.status,t.due_at,t.row_version,t.created_at,t.title,
                   t.assignee_user_id,t.created_by,t.tenant_id,
                   p.completion_structural_code,p.completion_candidate_at,
                   p.original_due_at,p.original_evidence,p.deadline_changed,
                   p.completion_candidate_at AS selected_date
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
              AND t.status IN (%s)
              AND %s
            """.formatted(marks(states.size()),TaskTimingEngine.calendarVisibility(managed))
            +(f.perspective()==Perspective.MINE_CREATED?" AND t.created_by=?":
                f.perspective()==Perspective.MINE_ASSIGNED?" AND t.assignee_user_id=?":"")
            // PostgreSQL timestamptz subtraction yields exact day/time
            // intervals without months. With completion>=created and due>created,
            // elapsed<=remaining is exactly the original 2*elapsed<=planned
            // microsecond predicate; no NUMERIC conversion on candidate rows.
            +" AND t.due_at>t.created_at AND p.completion_candidate_at>=t.created_at"
            +" AND (p.completion_candidate_at-t.created_at)<=(t.due_at-p.completion_candidate_at)"
            +(after==null?"":" AND (p.completion_candidate_at,p.task_id)>(?,?) ")
            +" ORDER BY p.completion_candidate_at,p.task_id LIMIT ?";
        // Membership, live version, tenant, perspective and timing predicates
        // are all applied before LIMIT above. Retain the admitted payload in
        // the same statement snapshot: no second task or projection lookup.
        String statement="WITH page_keys AS MATERIALIZED ("+keys+") SELECT cal.* FROM ("+
            TaskTimingEngine.indexedPageRelation()+") cal ORDER BY selected_date,id";
        return new QueryPlan(statement,(ps,offset)->{
            int i=offset+1;
            ps.setObject(i++,tenant);
            timestamp(ps,i++,f.fromInclusive());timestamp(ps,i++,f.toExclusive());timestamp(ps,i++,cutoff);
            for(var state:states)ps.setString(i++,state.name());
            ps.setObject(i++,user);ps.setObject(i++,user);if(managed)ps.setObject(i++,user);
            if(f.perspective()!=Perspective.ALL_VISIBLE)ps.setObject(i++,user);
            if(after!=null){timestamp(ps,i++,after.lastDate());ps.setObject(i++,after.lastTaskId());}
            ps.setInt(i++,limit+1);
            timestamp(ps,i,cutoff);
        });
    }

    // Package-private query specification so qualification can EXPLAIN the exact
    // production statement and binds without exposing a public SQL API.
    @FunctionalInterface interface OffsetBinder {void bind(PreparedStatement ps,int offset)throws SQLException;}
    record QueryPlan(String sql,OffsetBinder binder){
        org.springframework.jdbc.core.PreparedStatementSetter bind(){return ps->binder.bind(ps,0);}
    }
    static QueryPlan prepareQuery(boolean pg,AppliedFilter f,Instant cutoff,UUID tenant,
                                  UUID user,int limit,Cursor after){
        return prepareQuery(pg,pg,f,cutoff,tenant,user,limit,after);
    }
    static QueryPlan prepareQuery(boolean pg,boolean optimize,AppliedFilter f,Instant cutoff,UUID tenant,
                                  UUID user,int limit,Cursor after){
        return prepareQuery(pg,optimize,false,f,cutoff,tenant,user,limit,after,false);
    }
    static QueryPlan prepareQuery(boolean pg,boolean optimize,boolean projected,AppliedFilter f,Instant cutoff,UUID tenant,
                                  UUID user,int limit,Cursor after,boolean managed){
        if((optimize||projected)&&!pg)throw new IllegalArgumentException("PG_OPTIMIZATION_ONLY");
        String date=f.dateBasis()==DateBasis.DUE?"due_at":"completed_at";
        // Only closed enum-selected SQL fragments. All values bound.
        var states=f.states().stream().sorted().toList();
        var timing=f.timeliness()==null?List.<TaskTimingSnapshot.Timeliness>of():f.timeliness().stream().sorted().toList();
        // DUE without a timing predicate needs no history for membership.
        boolean simple=optimize&&f.dateBasis()==DateBasis.DUE&&timing.isEmpty();
        // COMPLETED requires a valid terminal history. Limit aggregation to
        // visible terminal task IDs, never to individual events or dates.
        boolean scopedTerminal=optimize&&!projected&&f.dateBasis()==DateBasis.COMPLETED;
        // A valid COMPLETED page must have a COMPLETED event in its date range.
        // This is only a necessary-condition semijoin: do not filter the events
        // used by terminalSummary, because conflicts outside the range matter.
        boolean earlyOnly=scopedTerminal&&timing.equals(List.of(TaskTimingSnapshot.Timeliness.EARLY_50));
        if(earlyOnly)return prepareEarlyCompletionPage(f,cutoff,tenant,user,limit,after,managed,states);
        String completionCandidate=" AND EXISTS (SELECT 1 FROM crm.task_event ce WHERE ce.tenant_id=t.tenant_id AND ce.task_id=t.id"+
            " AND ce.action_code='COMPLETED' AND ce.occurred_at>=? AND ce.occurred_at<? AND ce.occurred_at<=?"+
             (after==null?"":" AND (ce.occurred_at>? OR (ce.occurred_at=? AND t.id>?))")+")";
        String candidates=scopedTerminal?"calendar_candidates AS (SELECT t.tenant_id,t.id FROM crm.task_item t WHERE t.tenant_id=? AND "+
            TaskTimingEngine.calendarVisibility(managed)+" AND t.status IN ('COMPLETED','ARCHIVED') AND t.status IN ("+marks(states.size())+")"+
            (f.perspective()==Perspective.MINE_CREATED?" AND t.created_by=?":f.perspective()==Perspective.MINE_ASSIGNED?" AND t.assignee_user_id=?":"")+
            completionCandidate+"), ":"";
        String relation=projected?TaskTimingEngine.projectedRelation(managed):optimize?(simple?
            "SELECT t.id,t.status,t.due_at,t.created_by,t.assignee_user_id FROM crm.task_item t WHERE tenant_id=? AND "+TaskTimingEngine.calendarVisibility(managed):
            TaskTimingEngine.calendarMembershipRelation(managed,scopedTerminal)):TaskTimingEngine.fullRelation(pg,false,false,managed);
        StringBuilder sql=new StringBuilder("SELECT "+(optimize?"cal.id":"cal.*")+", "+date+
            " AS selected_date FROM ("+relation+") cal WHERE status IN ("+marks(states.size())+")");
        if(f.perspective()==Perspective.MINE_CREATED)sql.append(" AND created_by=?");
        else if(f.perspective()==Perspective.MINE_ASSIGNED)sql.append(" AND assignee_user_id=?");
        if(!timing.isEmpty())sql.append(" AND timeliness IN ("+marks(timing.size())+")");
        if(f.undated()){
            sql.append(" AND due_at IS NULL");
            if(after!=null)sql.append(" AND id>?");
            sql.append(" ORDER BY id ASC");
        }else{
            sql.append(" AND "+date+">=? AND "+date+"<?");
            if(after!=null)sql.append(" AND ("+date+">? OR ("+date+"=? AND id>?))");
            sql.append(" ORDER BY "+date+" ASC,id ASC");
        }
        sql.append(" LIMIT ?");
        // Materialize fully filtered keys, then summarize their immutable
        // event history once. A separate optimization fence prevents a
        // parameterized nested loop from re-executing the aggregate for each
        // task. All CTEs share the same PostgreSQL statement/MVCC snapshot.
        String statement=optimize?
            "SELECT result.* FROM (WITH "+candidates+"page_keys AS MATERIALIZED ("+sql+"), page_history AS MATERIALIZED ("+
                TaskTimingEngine.pageEventSummary()+"), enriched AS MATERIALIZED ("+
                TaskTimingEngine.fullRelation(true,false,true,managed)+") "+
                "SELECT enriched.*,k.selected_date FROM page_keys k JOIN enriched ON enriched.id=k.id) result "+
                (f.undated()?"ORDER BY id ASC":"ORDER BY selected_date ASC,id ASC"):
            sql.toString();
        return new QueryPlan(statement,(ps,offset)->{
            int i=offset+1;
            if(scopedTerminal){
                ps.setObject(i++,tenant);ps.setObject(i++,user);ps.setObject(i++,user);
                if(managed)ps.setObject(i++,user);
                for(var state:states)ps.setString(i++,state.name());
                if(f.perspective()!=Perspective.ALL_VISIBLE)ps.setObject(i++,user);
                timestamp(ps,i++,f.fromInclusive());timestamp(ps,i++,f.toExclusive());timestamp(ps,i++,cutoff);
                if(after!=null){
                    timestamp(ps,i++,after.lastDate());timestamp(ps,i++,after.lastDate());ps.setObject(i++,after.lastTaskId());
                }
            }
            if(!simple){timestamp(ps,i++,cutoff);if(!projected)ps.setObject(i++,tenant);}
            ps.setObject(i++,tenant);ps.setObject(i++,user);ps.setObject(i++,user);
            if(managed)ps.setObject(i++,user);
            for(var state:states)ps.setString(i++,state.name());
            if(f.perspective()!=Perspective.ALL_VISIBLE)ps.setObject(i++,user);
            for(var t:timing)ps.setString(i++,t.name());
            if(f.undated()){
                if(after!=null)ps.setObject(i++,after.lastTaskId());
            }else{
                timestamp(ps,i++,f.fromInclusive());timestamp(ps,i++,f.toExclusive());
                if(after!=null){
                    timestamp(ps,i++,after.lastDate());timestamp(ps,i++,after.lastDate());
                    ps.setObject(i++,after.lastTaskId());
                }
            }
            ps.setInt(i++,limit+1);
            if(optimize){
                ps.setObject(i++,tenant); // page_history event tenant
                timestamp(ps,i++,cutoff);ps.setObject(i++,tenant); // enriched task tenant
                ps.setObject(i++,user);ps.setObject(i++,user);
                if(managed)ps.setObject(i,user);
            }
        });
    }

    /** Ordered completion-event candidates, exact validation before LIMIT.
     * The unique valid terminal completion determines the date and task key.
     * No page truncation before visibility, timing or full terminal evidence.
     * The independent reference and the general COMPLETED path are unchanged.
     */
    private static QueryPlan prepareEarlyCompletionPage(AppliedFilter f,Instant cutoff,UUID tenant,
            UUID user,int limit,Cursor after,boolean managed,List<TaskState> states){
        String keys="SELECT t.id,ce.occurred_at AS selected_date FROM crm.task_event ce "+
            "JOIN crm.task_item t ON t.tenant_id=ce.tenant_id AND t.id=ce.task_id "+
            "JOIN LATERAL ("+TaskTimingEngine.terminalCandidateSummary()+") ev ON TRUE "+
            "WHERE ce.tenant_id=? AND ce.action_code='COMPLETED' "+
            "AND ce.occurred_at>=? AND ce.occurred_at<? AND ce.occurred_at<=? "+
            (after==null?"":"AND (ce.occurred_at,ce.task_id)>(?,?) ")+
            "AND t.status IN ('COMPLETED','ARCHIVED') AND t.status IN ("+marks(states.size())+") "+
            "AND "+TaskTimingEngine.calendarVisibility(managed)+
            (f.perspective()==Perspective.MINE_CREATED?" AND t.created_by=?":f.perspective()==Perspective.MINE_ASSIGNED?" AND t.assignee_user_id=?":"")+
            " AND t.due_at>t.created_at AND ce.occurred_at>=t.created_at AND 2*("+
            TaskTimingEngine.signedMicros(true,"t.created_at","ce.occurred_at")+")<=("+
            TaskTimingEngine.signedMicros(true,"t.created_at","t.due_at")+") "+
            "AND "+TaskTimingEngine.validTerminalCandidate()+" "+
            "ORDER BY ce.occurred_at,ce.task_id LIMIT ?";
        String sql="SELECT result.* FROM (WITH page_keys AS MATERIALIZED ("+keys+
            "), page_history AS MATERIALIZED ("+TaskTimingEngine.pageEventSummary()+
            "), enriched AS MATERIALIZED ("+TaskTimingEngine.fullRelation(true,false,true,managed)+") "+
            "SELECT enriched.*,k.selected_date FROM page_keys k JOIN enriched ON enriched.id=k.id) result "+
            "ORDER BY selected_date ASC,id ASC";
        return new QueryPlan(sql,(ps,offset)->{
            int i=offset+1;
            ps.setObject(i++,tenant);timestamp(ps,i++,f.fromInclusive());timestamp(ps,i++,f.toExclusive());
            timestamp(ps,i++,cutoff);
            if(after!=null){timestamp(ps,i++,after.lastDate());ps.setObject(i++,after.lastTaskId());}
            for(var state:states)ps.setString(i++,state.name());
            ps.setObject(i++,user);ps.setObject(i++,user);if(managed)ps.setObject(i++,user);
            if(f.perspective()!=Perspective.ALL_VISIBLE)ps.setObject(i++,user);
            ps.setInt(i++,limit+1);
            ps.setObject(i++,tenant);timestamp(ps,i++,cutoff);ps.setObject(i++,tenant);
            ps.setObject(i++,user);ps.setObject(i++,user);if(managed)ps.setObject(i,user);
        });
    }
}
