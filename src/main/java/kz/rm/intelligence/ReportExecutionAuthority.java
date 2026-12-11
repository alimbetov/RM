package kz.rm.intelligence;

import kz.rm.iam.ReportWorkerAdmission;
import kz.rm.iam.VerifiedActor;
import java.util.Objects;
import java.util.UUID;

/** R02-only authorization context. Cannot be supplied to general user APIs. */
public final class ReportExecutionAuthority {
    private final VerifiedActor human;
    private final ReportWorkerAdmission.Permit permit;
    private ReportExecutionAuthority(VerifiedActor human,ReportWorkerAdmission.Permit permit){
        this.human=human;this.permit=permit;
    }
    public static ReportExecutionAuthority human(VerifiedActor actor){
        if(actor==null)throw new SecurityException("REPORT_ACTOR_REQUIRED");
        return new ReportExecutionAuthority(actor,null);
    }
    static ReportExecutionAuthority worker(ReportWorkerAdmission.Permit permit){
        return new ReportExecutionAuthority(null,Objects.requireNonNull(permit));
    }
    VerifiedActor humanActor(){return human;}
    public UUID requesterId(){return permit==null?human.userId():permit.requester();}
    public void assertCurrent(UUID tenant,UUID instance){
        if(permit!=null)permit.assertCurrent(tenant,instance);
        else human.userId();
    }
    void verifyScope(UUID tenant,String scope){
        if(permit!=null&&(!permit.tenant().equals(tenant)||!permit.scope().equals(scope)))
            throw new SecurityException("REPORT_WORKER_REQUEST_SCOPE");
    }
    void verifyBinding(UUID tenant,String key,String scope,String digest){
        verifyScope(tenant,scope);
        if(permit!=null&&(!permit.key().equals(key)||!permit.digest().equals(digest)))
            throw new SecurityException("REPORT_WORKER_BINDING_CHANGED");
    }
}
