package kz.rm.tasks;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class TaskTimingProjectionTest {
    private final UUID tenant=UUID.randomUUID(), task=UUID.randomUUID();
    private final Instant completed=Instant.parse("2026-11-01T00:00:00Z");
    private TaskTimingProjection projection(TaskTimingProjection.StructuralCompletion evidence,Instant at){
        return new TaskTimingProjection(tenant,task,1,2,TaskTimingEngine.POLICY_VERSION,
            evidence,at,TaskTimingSnapshot.OriginalEvidence.KNOWN_NO_DEADLINE,null,false);
    }
    @Test void structuralCompletionRemainsIndependentOfCutoff(){
        var p=projection(TaskTimingProjection.StructuralCompletion.VALID,completed);
        assertEquals(TaskTimingSnapshot.CompletionEvidence.AFTER_CUTOFF,p.completionAt(completed.minusNanos(1000)));
        assertEquals(TaskTimingSnapshot.CompletionEvidence.VALID,p.completionAt(completed));
        assertEquals(TaskTimingSnapshot.CompletionEvidence.VALID,p.completionAt(completed.plusSeconds(1)));
        for(var e:TaskTimingProjection.StructuralCompletion.values()){
            if(e==TaskTimingProjection.StructuralCompletion.VALID)continue;
            assertEquals(e.name(),projection(e,null).completionAt(completed).name());
        }
    }
    @Test void rejectsInvalidEvidenceAndVersion(){
        assertThrows(IllegalArgumentException.class,()->projection(TaskTimingProjection.StructuralCompletion.VALID,null));
        assertThrows(IllegalArgumentException.class,()->projection(TaskTimingProjection.StructuralCompletion.INVALID,completed));
        assertThrows(IllegalArgumentException.class,()->new TaskTimingProjection(tenant,task,0,2,
            TaskTimingEngine.POLICY_VERSION,TaskTimingProjection.StructuralCompletion.MISSING,null,
            TaskTimingSnapshot.OriginalEvidence.UNKNOWN,null,null));
        assertThrows(IllegalArgumentException.class,()->new TaskTimingProjection(tenant,task,1,2,
            TaskTimingEngine.POLICY_VERSION,TaskTimingProjection.StructuralCompletion.MISSING,null,
            TaskTimingSnapshot.OriginalEvidence.KNOWN,null,null));
    }
    @Test void bindsEverySourceCoordinate(){
        var p=projection(TaskTimingProjection.StructuralCompletion.VALID,completed);
        String policy=TaskTimingEngine.POLICY_VERSION;
        assertTrue(p.matches(tenant,task,1,2,policy));
        assertFalse(p.matches(UUID.randomUUID(),task,1,2,policy));
        assertFalse(p.matches(tenant,UUID.randomUUID(),1,2,policy));
        assertFalse(p.matches(tenant,task,2,2,policy));
        assertFalse(p.matches(tenant,task,1,3,policy));
        assertFalse(p.matches(tenant,task,1,2,"OTHER"));
    }
}
