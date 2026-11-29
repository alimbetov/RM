package kz.rm.tasks;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Inactive structural timing projection contract. Not a persistence entity,
 * authorization decision or a cache of time-dependent classification.
 */
record TaskTimingProjection(UUID tenantId, UUID taskId, long generation,
        long sourceVersion, String policyVersion,
        StructuralCompletion completion, Instant completionCandidateAt,
        TaskTimingSnapshot.OriginalEvidence originalEvidence,
        Instant originalDueAt, Boolean deadlineChanged) {
    enum StructuralCompletion { NOT_APPLICABLE, MISSING, INVALID, VALID }

    TaskTimingProjection {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(taskId);
        Objects.requireNonNull(completion);
        Objects.requireNonNull(originalEvidence);
        if(generation<1 || sourceVersion<0 || !TaskTimingEngine.POLICY_VERSION.equals(policyVersion))
            throw new IllegalArgumentException("TASK_PROJECTION_VERSION_INVALID");
        if((completion==StructuralCompletion.VALID)!=(completionCandidateAt!=null)
                ||(originalEvidence==TaskTimingSnapshot.OriginalEvidence.KNOWN)!=(originalDueAt!=null))
            throw new IllegalArgumentException("TASK_PROJECTION_EVIDENCE_INVALID");
        if(completionCandidateAt!=null)TaskTimingQueryService.requireSupported(completionCandidateAt);
        if(originalDueAt!=null)TaskTimingQueryService.requireSupported(originalDueAt);
    }

    boolean matches(UUID tenant,UUID task,long expectedGeneration,long expectedVersion,String expectedPolicy){
        return tenantId.equals(tenant)&&taskId.equals(task)&&generation==expectedGeneration
            &&sourceVersion==expectedVersion&&policyVersion.equals(expectedPolicy);
    }

    TaskTimingSnapshot.CompletionEvidence completionAt(Instant cutoff){
        Objects.requireNonNull(cutoff);
        TaskTimingQueryService.requireSupported(cutoff);
        if(completion==StructuralCompletion.VALID&&completionCandidateAt.isAfter(cutoff))
            return TaskTimingSnapshot.CompletionEvidence.AFTER_CUTOFF;
        return TaskTimingSnapshot.CompletionEvidence.valueOf(completion.name());
    }
}
