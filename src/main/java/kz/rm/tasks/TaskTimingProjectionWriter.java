package kz.rm.tasks;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Owner-only qualification writer. No read activation or generation coverage claim. */
@Service
class TaskTimingProjectionWriter {
    private final JdbcTemplate jdbc;
    private final boolean enabled;
    private final boolean incrementalEnabled;
    private static final long GENERATION=1;
    TaskTimingProjectionWriter(JdbcTemplate jdbc,
            @Value("${rm.tasks.timing-projection.writer-enabled:false}") boolean enabled,
            @Value("${rm.tasks.timing-projection.incremental-enabled:false}") boolean incrementalEnabled){
        this.jdbc=jdbc;this.enabled=enabled;this.incrementalEnabled=incrementalEnabled;
    }
    boolean enabled(){return enabled;}
    private static OffsetDateTime timestamp(Instant instant){
        return instant==null?null:instant.atOffset(ZoneOffset.UTC);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void refresh(UUID tenant,UUID task,long version){
        refreshInternal(tenant,task,version,false);
    }

    /** Owner event has already been inserted in the same transaction.
     * Returns true only when the bounded incremental candidate was used. */
    @Transactional(propagation=Propagation.MANDATORY)
    public boolean refreshOwner(UUID tenant,UUID task,long version){
        return refreshInternal(tenant,task,version,incrementalEnabled);
    }

    private static final String DELTA_UPDATE_SQL = """
            WITH delta AS MATERIALIZED (%s)
            UPDATE crm.task_timing_projection p SET
                source_version=d.row_version,
                completion_structural_code=d.structural_code,
                completion_candidate_at=d.completion_candidate_at,
                original_evidence=d.original_evidence,
                original_due_at=d.original_due_at,
                deadline_changed=d.deadline_changed,
                refreshed_at=CURRENT_TIMESTAMP
            FROM delta d
            WHERE p.tenant_id=? AND p.task_id=? AND p.generation=?
              AND p.policy_version=? AND p.source_version=d.row_version-1
            """.formatted(TaskTimingEngine.projectionDelta());

    static String deltaUpdateSql(){return DELTA_UPDATE_SQL;}

    private boolean applyDelta(UUID tenant,UUID task,long version){
        int updated=jdbc.update(deltaUpdateSql(),
            GENERATION,TaskTimingEngine.POLICY_VERSION,tenant,task,version,
            tenant,task,GENERATION,TaskTimingEngine.POLICY_VERSION);
        if(updated>1)throw new IllegalStateException("TASK_PROJECTION_DELTA_CARDINALITY");
        return updated==1;
    }

    private boolean refreshInternal(UUID tenant,UUID task,long version,boolean incremental){
        if(!enabled)throw new IllegalStateException("TASK_PROJECTION_WRITER_DISABLED");
        if(tenant==null||task==null||version<0)throw new IllegalArgumentException("TASK_PROJECTION_SCOPE_INVALID");
        // The delta owns a materialized SELECT FOR UPDATE on the exact
        // source version. A successful UPDATE can only consume that locked
        // row. The same lock serializes canonical backfill and owner writes.
        // Do not issue a separate reentrant lock query on the successful path.
        if(incremental&&version>0&&applyDelta(tenant,task,version))return true;
        // A missing delta (including a concurrent source-version change or
        // missing predecessor) is not admission. Acquire the original lock
        // and validate the current source in a fresh statement before
        // canonical fallback. Equal-version replay remains non-mutating.
        Long current=jdbc.query("SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=? FOR UPDATE",
            rs->rs.next()?rs.getLong(1):null,tenant,task);
        if(current==null||current!=version)throw new IllegalStateException("TASK_PROJECTION_SOURCE_VERSION");
        org.springframework.jdbc.core.ResultSetExtractor<TaskTimingProjection> extract=rs->rs.next()?new TaskTimingProjection(
            tenant,task,GENERATION,rs.getLong("row_version"),TaskTimingEngine.POLICY_VERSION,
            TaskTimingProjection.StructuralCompletion.valueOf(rs.getString("structural_code")),
            TaskTimingQueryService.instant(rs,"completion_candidate_at"),
            TaskTimingSnapshot.OriginalEvidence.valueOf(rs.getString("original_evidence")),
            TaskTimingQueryService.instant(rs,"original_due_at"),rs.getObject("deadline_changed",Boolean.class)):null;
        TaskTimingProjection p=jdbc.query(TaskTimingEngine.projectionPoint(),extract,tenant,task,tenant,task,version);
        if(p==null)throw new IllegalStateException("TASK_PROJECTION_SOURCE_MISSING");
        int n=jdbc.update("""
            INSERT INTO crm.task_timing_projection AS p
             (tenant_id,task_id,generation,source_version,policy_version,completion_structural_code,
              completion_candidate_at,original_evidence,original_due_at,deadline_changed)
            VALUES (?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT (tenant_id,task_id,generation) DO UPDATE SET
             source_version=EXCLUDED.source_version,completion_structural_code=EXCLUDED.completion_structural_code,
             completion_candidate_at=EXCLUDED.completion_candidate_at,original_evidence=EXCLUDED.original_evidence,
             original_due_at=EXCLUDED.original_due_at,deadline_changed=EXCLUDED.deadline_changed,refreshed_at=CURRENT_TIMESTAMP
            WHERE p.source_version<EXCLUDED.source_version AND p.policy_version=EXCLUDED.policy_version
            """,tenant,task,GENERATION,version,p.policyVersion(),p.completion().name(),timestamp(p.completionCandidateAt()),
            p.originalEvidence().name(),timestamp(p.originalDueAt()),p.deadlineChanged());
        if(n==1)return false;
        Boolean same=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM crm.task_timing_projection
             WHERE tenant_id=? AND task_id=? AND generation=? AND source_version=? AND policy_version=?
               AND completion_structural_code=? AND completion_candidate_at IS NOT DISTINCT FROM CAST(? AS TIMESTAMP WITH TIME ZONE)
               AND original_evidence=? AND original_due_at IS NOT DISTINCT FROM CAST(? AS TIMESTAMP WITH TIME ZONE)
               AND deadline_changed IS NOT DISTINCT FROM CAST(? AS BOOLEAN))
            """,Boolean.class,tenant,task,GENERATION,version,p.policyVersion(),p.completion().name(),
            timestamp(p.completionCandidateAt()),p.originalEvidence().name(),timestamp(p.originalDueAt()),p.deadlineChanged());
        if(!Boolean.TRUE.equals(same))throw new IllegalStateException("TASK_PROJECTION_CONFLICT");
        return false;
    }
}
