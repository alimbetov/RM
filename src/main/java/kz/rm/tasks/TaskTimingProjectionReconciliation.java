package kz.rm.tasks;

import java.util.UUID;
import java.util.Objects;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

/** Qualification-only generation 1 coordinator. Evidence is a snapshot, never an activation grant. */
@Service
class TaskTimingProjectionReconciliation {
    private final JdbcTemplate jdbc;
    private final TaskTimingProjectionWriter writer;
    private final TaskTimingProjectionBackfill backfill;
    TaskTimingProjectionReconciliation(JdbcTemplate jdbc,TaskTimingProjectionWriter writer,
            TaskTimingProjectionBackfill backfill){
        this.jdbc=jdbc;this.writer=writer;this.backfill=backfill;
    }
    record Progress(long epoch,UUID checkpoint,long processed,boolean scanComplete){}
    record Coverage(UUID observationId,long epoch,Instant observedAt,long total,long matched,
                    long missing,long stale,long drift,long sourceGap){
        boolean completeAtObservation(){return total==matched&&missing==0&&stale==0&&drift==0&&sourceGap==0;}
    }
    private void requireEnabled(UUID tenant){
        Objects.requireNonNull(tenant);
        if(!writer.enabled())throw new IllegalStateException("TASK_PROJECTION_WRITER_DISABLED");
    }
    private Progress lock(UUID tenant){
        requireEnabled(tenant);
        jdbc.update("""
            INSERT INTO crm.task_timing_generation(tenant_id,generation,policy_version)
            VALUES (?,1,?) ON CONFLICT (tenant_id,generation) DO NOTHING
            """,tenant,TaskTimingEngine.POLICY_VERSION);
        return jdbc.queryForObject("""
            SELECT scan_epoch,checkpoint,processed,scan_complete FROM crm.task_timing_generation
            WHERE tenant_id=? AND generation=1 FOR UPDATE
            """,(rs,n)->new Progress(rs.getLong(1),rs.getObject(2,UUID.class),rs.getLong(3),rs.getBoolean(4)),tenant);
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public Progress advance(UUID tenant,int limit){
        if(limit<1||limit>100)throw new IllegalArgumentException("TASK_PROJECTION_BATCH_INVALID");
        Progress old=lock(tenant);
        if(old.scanComplete())return old;
        // Registry lock serializes batch workers only. Live owner writer never
        // acquires it. Backfill joins this transaction: checkpoint and rows commit together.
        var batch=backfill.batch(tenant,old.checkpoint(),limit);
        UUID next=batch.processed()==0?old.checkpoint():batch.nextCursor();
        long count=Math.addExact(old.processed(),batch.processed());
        boolean done=batch.processed()<limit;
        jdbc.update("""
            UPDATE crm.task_timing_generation SET checkpoint=?,processed=?,scan_complete=?,
                lifecycle=CASE WHEN ? THEN 'RECONCILING' ELSE 'BUILDING' END
            WHERE tenant_id=? AND generation=1
            """,next,count,done,done,tenant);
        return new Progress(old.epoch(),next,count,done);
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public Progress restart(UUID tenant){
        Progress old=lock(tenant);
        long epoch=Math.addExact(old.epoch(),1);
        jdbc.update("""
            UPDATE crm.task_timing_generation SET checkpoint=NULL,processed=0,scan_complete=FALSE,scan_epoch=?,
                lifecycle='BUILDING',qualified_observation_id=NULL
            WHERE tenant_id=? AND generation=1
            """,epoch,tenant);
        return new Progress(epoch,null,0,false);
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public Coverage observe(UUID tenant){
        return observeLocked(tenant,lock(tenant));
    }

    // Qualification proof and lifecycle change share one registry lock/transaction.
    // This records a snapshot proof, never permission to serve a projection.
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public Coverage qualify(UUID tenant,long expectedEpoch){
        Progress progress=lock(tenant);
        if(progress.epoch()!=expectedEpoch||!progress.scanComplete())
            throw new IllegalStateException("TASK_PROJECTION_QUALIFICATION_FENCE");
        Coverage proof=observeLocked(tenant,progress);
        boolean qualified=proof.total()>0&&proof.completeAtObservation();
        int n=jdbc.update("""
            UPDATE crm.task_timing_generation SET lifecycle=?,qualified_observation_id=?
            WHERE tenant_id=? AND generation=1 AND scan_epoch=? AND scan_complete
            """,qualified?"QUALIFIED":"RECONCILING",qualified?proof.observationId():null,tenant,expectedEpoch);
        if(n!=1)throw new IllegalStateException("TASK_PROJECTION_QUALIFICATION_FENCE");
        return proof;
    }

    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void revokeQualification(UUID tenant,long expectedEpoch){
        Progress progress=lock(tenant);
        if(progress.epoch()!=expectedEpoch)throw new IllegalStateException("TASK_PROJECTION_QUALIFICATION_FENCE");
        jdbc.update("""
            UPDATE crm.task_timing_generation
            SET lifecycle=CASE WHEN scan_complete THEN 'RECONCILING' ELSE 'BUILDING' END,
                qualified_observation_id=NULL
            WHERE tenant_id=? AND generation=1 AND scan_epoch=?
            """,tenant,expectedEpoch);
    }

    /**
     * Qualification-only live fence: a historical QUALIFIED observation
     * is not current coverage. Proof identity and full source parity share
     * one MVCC statement; no registry lock or reusable admission token.
     */
    static String currentFenceSql(){
        return """
            WITH expected AS MATERIALIZED (%s)
            SELECT EXISTS (
                SELECT 1 FROM crm.task_timing_generation g
                JOIN crm.task_timing_reconciliation r
                  ON (r.tenant_id,r.generation,r.observation_id,r.scan_epoch)=
                     (g.tenant_id,g.generation,g.qualified_observation_id,g.scan_epoch)
                WHERE g.tenant_id=? AND g.generation=1 AND g.policy_version=?
                  AND g.scan_epoch=? AND g.scan_complete AND g.lifecycle='QUALIFIED'
                  AND r.total>0 AND r.total=r.matched
                  AND r.missing=0 AND r.stale=0 AND r.drift=0 AND r.source_gap=0
            ) AND EXISTS (SELECT 1 FROM expected)
              AND NOT EXISTS (
                SELECT 1 FROM expected s
                LEFT JOIN crm.task_event e
                  ON e.tenant_id=s.tenant_id AND e.task_id=s.id AND e.new_version=s.row_version
                LEFT JOIN crm.task_timing_projection p
                  ON p.tenant_id=s.tenant_id AND p.task_id=s.id AND p.generation=1
                WHERE e.task_id IS NULL OR p.task_id IS NULL
                  OR p.source_version<>s.row_version OR p.policy_version<>?
                  OR (p.completion_structural_code,p.completion_candidate_at,p.original_evidence,
                      p.original_due_at,p.deadline_changed) IS DISTINCT FROM
                     (s.structural_code,s.completion_candidate_at,s.original_evidence,
                      s.original_due_at,s.deadline_changed)
            ) AS current_coverage
            """.formatted(TaskTimingEngine.projectionTenant());
    }

    static void bindCurrentFence(java.sql.PreparedStatement ps,int offset,UUID tenant,long epoch)
            throws java.sql.SQLException {
        ps.setObject(offset+1,tenant); // canonical event summary
        ps.setObject(offset+2,tenant); // canonical task source
        ps.setObject(offset+3,tenant); // exact registry scope
        ps.setString(offset+4,TaskTimingEngine.POLICY_VERSION);
        ps.setLong(offset+5,epoch);
        ps.setString(offset+6,TaskTimingEngine.POLICY_VERSION);
    }

    boolean currentCoverage(UUID tenant,long epoch){
        requireEnabled(tenant);
        if(epoch<1)throw new IllegalArgumentException("TASK_PROJECTION_EPOCH_INVALID");
        return Boolean.TRUE.equals(jdbc.query(currentFenceSql(),
            ps->bindCurrentFence(ps,0,tenant,epoch),rs->rs.next()&&rs.getBoolean(1)));
    }

    private Coverage observeLocked(UUID tenant,Progress progress){
        UUID observation=UUID.randomUUID();
        // Exact partition of source tasks, with semantic recomputation. All
        // counts and evidence share one statement snapshot; no row-count-only admission.
        String sql="""
            WITH expected AS MATERIALIZED (%s), classified AS (
              SELECT CASE
                WHEN e.task_id IS NULL THEN 'SOURCE_GAP'
                WHEN p.task_id IS NULL THEN 'MISSING'
                WHEN p.source_version<>s.row_version OR p.policy_version<>? THEN 'STALE'
                WHEN (p.completion_structural_code,p.completion_candidate_at,p.original_evidence,
                      p.original_due_at,p.deadline_changed) IS DISTINCT FROM
                     (s.structural_code,s.completion_candidate_at,s.original_evidence,s.original_due_at,s.deadline_changed)
                  THEN 'DRIFT' ELSE 'MATCH' END AS quality
              FROM expected s
              LEFT JOIN crm.task_event e ON e.tenant_id=s.tenant_id AND e.task_id=s.id AND e.new_version=s.row_version
              LEFT JOIN crm.task_timing_projection p ON p.tenant_id=s.tenant_id AND p.task_id=s.id AND p.generation=1
            ), totals AS (
              SELECT count(*) AS total,count(*) FILTER(WHERE quality='MATCH') AS matched,
                 count(*) FILTER(WHERE quality='MISSING') AS missing,count(*) FILTER(WHERE quality='STALE') AS stale,
                 count(*) FILTER(WHERE quality='DRIFT') AS drift,count(*) FILTER(WHERE quality='SOURCE_GAP') AS source_gap
              FROM classified
            )
            INSERT INTO crm.task_timing_reconciliation(tenant_id,generation,observation_id,scan_epoch,observed_at,
                total,matched,missing,stale,drift,source_gap)
            SELECT ?,1,?,?,statement_timestamp(),total,matched,missing,stale,drift,source_gap FROM totals
            RETURNING observed_at,total,matched,missing,stale,drift,source_gap
            """.formatted(TaskTimingEngine.projectionTenant());
        return jdbc.queryForObject(sql,(rs,n)->new Coverage(observation,progress.epoch(),
            TaskTimingQueryService.instant(rs,"observed_at"),rs.getLong("total"),rs.getLong("matched"),
            rs.getLong("missing"),rs.getLong("stale"),rs.getLong("drift"),rs.getLong("source_gap")),
            tenant,tenant,TaskTimingEngine.POLICY_VERSION,tenant,observation,progress.epoch());
    }
}
