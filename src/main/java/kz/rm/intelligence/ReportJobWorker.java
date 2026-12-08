package kz.rm.intelligence;

import kz.rm.files.TrustedReportUpload;
import kz.rm.iam.ReportWorkerAdmission;
import kz.rm.iam.VerifiedServiceActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Explicit one-job execution unit. No implicit scheduler or runtime activation. */
final class ReportJobWorker {
    private final ReportWorkerAdmission admission;
    private final SalesReportMaterializer materializer;
    private final ReportPublicationLifecycle publication;
    ReportJobWorker(ReportWorkerAdmission admission,AuthorizedAnalyticalReadService reader,JdbcTemplate jdbc,
                    PlatformTransactionManager manager,ReportPublicationLifecycle publication){
        this.admission=Objects.requireNonNull(admission);
        this.materializer=new SalesReportMaterializer(reader,jdbc,manager);
        this.publication=Objects.requireNonNull(publication);
    }
    TrustedReportFile prepare(ReportWorkerAdmission.Permit permit){
        var report=materializer.prepareAuthorized(ReportExecutionAuthority.worker(permit),permit.tenant(),permit.calendar(),permit.month(),permit.key());
        if(!report.instance().equals(permit.instance()))throw new SecurityException("REPORT_WORKER_BINDING_CHANGED");
        return report;
    }
    Optional<ReportPublicationCommit.Receipt> execute(VerifiedServiceActor worker,UUID tenant,UUID instance,TrustedReportUpload uploader)throws IOException{
        var claim=admission.claim(worker,tenant,instance,300);
        if(claim.isEmpty())return Optional.empty();
        return Optional.of(executeClaim(claim.orElseThrow(),uploader));
    }
    ReportPublicationCommit.Receipt executeClaim(ReportWorkerAdmission.Permit permit,TrustedReportUpload uploader)throws IOException{
        try{
            var report=prepare(permit);
            var receipt=publication.uploadAndPublishAuthorized(ReportExecutionAuthority.worker(permit),report,uploader,permit.run());
            admission.finish(permit,true);
            return receipt;
        }catch(IOException|RuntimeException ex){
            try{admission.finish(permit,false);}catch(RuntimeException cleanup){ex.addSuppressed(cleanup);}
            throw ex;
        }
    }
}
