package kz.rm.tasks;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

/** Internal bounded qualification batch; no scheduler or generation activation. */
@Service
class TaskTimingProjectionBackfill {
    private final JdbcTemplate jdbc;
    private final TaskTimingProjectionWriter writer;
    TaskTimingProjectionBackfill(JdbcTemplate jdbc,TaskTimingProjectionWriter writer){
        this.jdbc=jdbc;this.writer=writer;
    }
    record Batch(int processed,UUID nextCursor){}
    private record Source(UUID id,long version){}
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public Batch batch(UUID tenant,UUID after,int limit){
        if(!writer.enabled())throw new IllegalStateException("TASK_PROJECTION_WRITER_DISABLED");
        if(tenant==null||limit<1||limit>100)throw new IllegalArgumentException("TASK_PROJECTION_BATCH_INVALID");
        // Lock at most one batch in deterministic task-id order. No SKIP LOCKED
        // cursor holes. Caller must restart/reconcile after concurrent inserts.
        var sources=jdbc.query("SELECT id,row_version FROM crm.task_item WHERE tenant_id=? "+
            (after==null?"":"AND id>? ")+"ORDER BY id LIMIT ? FOR UPDATE",
            (rs,n)->new Source(rs.getObject(1,UUID.class),rs.getLong(2)),
            after==null?new Object[]{tenant,limit}:new Object[]{tenant,after,limit});
        for(var source:sources)writer.refresh(tenant,source.id(),source.version());
        return new Batch(sources.size(),sources.isEmpty()?null:sources.getLast().id());
    }
}
