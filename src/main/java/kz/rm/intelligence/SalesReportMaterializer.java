package kz.rm.intelligence;

import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import static kz.rm.intelligence.AuthorizedAnalyticalReadService.*;

/** Dormant owner-side R02 pilot. No runtime bean, publication or external manifest input. */
final class SalesReportMaterializer {
    private final AuthorizedAnalyticalReadService reader;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ReportDatasetBatchStore batch;
    private final ReportDatasetValidationStore validation;

    SalesReportMaterializer(AuthorizedAnalyticalReadService reader,JdbcTemplate jdbc,PlatformTransactionManager manager){
        this.reader=Objects.requireNonNull(reader);this.jdbc=Objects.requireNonNull(jdbc);
        tx=new TransactionTemplate(Objects.requireNonNull(manager));
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(30);
        batch=new ReportDatasetBatchStore(jdbc,manager);
        validation=new ReportDatasetValidationStore(jdbc,manager);
    }

    record Receipt(UUID tenant,UUID dataset,LocalDate stagingDate,String scopeDigest,String sourceDigest,
                   ReportDatasetDigest.Result expected,ReportDatasetDigest.Result observed){}

    Receipt materialize(VerifiedActor actor,UUID tenant,long calendar,LocalDate lastClosedMonth){
        return materializeAccounting(actor,tenant,calendar,lastClosedMonth,UUID.randomUUID().toString());
    }
    Receipt materializeAccounting(VerifiedActor actor,UUID tenant,long calendar,LocalDate lastClosedMonth,String key){
        return materialize(actor,tenant,calendar,lastClosedMonth,null,key);
    }
    /** Compatibility overload: supplied currency is an assertion, never a selector. */
    Receipt materialize(VerifiedActor actor,UUID tenant,long calendar,LocalDate lastClosedMonth,String currency){
        return materialize(actor,tenant,calendar,lastClosedMonth,currency,UUID.randomUUID().toString());
    }

    Receipt materialize(VerifiedActor actor,UUID tenant,long calendar,LocalDate lastClosedMonth,String currency,String key){
        return materialize(actor,tenant,calendar,lastClosedMonth,currency,key,null);
    }

    /** First materialization or replay of the exact immutable sealed evidence. */
    kz.rm.files.TrustedReportUpload.Receipt materializeAndUpload(VerifiedActor actor,UUID tenant,long calendar,
        LocalDate lastClosedMonth,String key,kz.rm.files.TrustedReportUpload uploader) throws java.io.IOException {
        Objects.requireNonNull(uploader);
        return uploader.upload(actor,prepareFile(actor,tenant,calendar,lastClosedMonth,key));
    }

    /**
     * Owner-side manual R02 request and retry. A repeated key reuses the sealed
     * dataset and trusted rendered file; upload and publication retain their
     * own durable claims and replay checks. Never join a Native session transaction.
     * This is not a runtime bean, a worker identity bridge or HTTP admission.
     */
    ReportPublicationCommit.Receipt materializeAndPublish(VerifiedActor actor,UUID tenant,long calendar,
            LocalDate lastClosedMonth,String key,kz.rm.files.TrustedReportUpload uploader,
            ReportPublicationLifecycle publication,UUID worker)throws java.io.IOException {
        Objects.requireNonNull(uploader);Objects.requireNonNull(publication);Objects.requireNonNull(worker);
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("R02_OWN_TRANSACTION");
        var report=prepareFile(actor,tenant,calendar,lastClosedMonth,key);
        return publication.uploadAndPublish(actor,report,uploader,worker);
    }

    TrustedReportFile prepareFile(VerifiedActor actor,UUID tenant,long calendar,LocalDate lastClosedMonth,String key){
        var prepared=new java.util.concurrent.atomic.AtomicReference<TrustedReportFile>();
        materialize(actor,tenant,calendar,lastClosedMonth,null,key,prepared::set);
        var file=prepared.get();
        if(file==null)throw new IllegalStateException("REPORT_EXISTING_DATASET_ARTIFACT_RECOVERY_REQUIRED");
        return file;
    }

    TrustedReportFile prepareAuthorized(ReportExecutionAuthority actor,UUID tenant,long calendar,LocalDate lastClosedMonth,String key){
        var prepared=new java.util.concurrent.atomic.AtomicReference<TrustedReportFile>();
        materialize(actor,tenant,calendar,lastClosedMonth,null,key,prepared::set);
        var file=prepared.get();
        if(file==null)throw new IllegalStateException("REPORT_EXISTING_DATASET_ARTIFACT_RECOVERY_REQUIRED");
        return file;
    }
    private Receipt materialize(VerifiedActor actor,UUID tenant,long calendar,LocalDate lastClosedMonth,String currency,
                                String key,java.util.function.Consumer<TrustedReportFile> prepared){
        return materialize(ReportExecutionAuthority.human(actor),tenant,calendar,lastClosedMonth,currency,key,prepared);
    }
    private Receipt materialize(ReportExecutionAuthority actor,UUID tenant,long calendar,LocalDate lastClosedMonth,String currency,
                                String key,java.util.function.Consumer<TrustedReportFile> prepared){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("R02_OWN_TRANSACTION");
        Objects.requireNonNull(key);
        if(key.isBlank()||key.length()>128||lastClosedMonth.getDayOfMonth()!=1)
            throw new IllegalArgumentException("R02_REQUEST");

        var policy=Objects.requireNonNull(tx.execute(status->{
            limits();return reader.admitAccountingPolicyAuthorized(actor,tenant);
        }));
        if(currency!=null&&!policy.currency().equals(currency))throw new IllegalArgumentException("REPORT_ACCOUNTING_CURRENCY_MISMATCH");
        var queries=requestQueries(calendar,lastClosedMonth,policy);
        String scope=ReportSourceManifest.scopeDigest(tenant,queries);
        // The actor is part of the logical request. A different actor cannot replay a private request.
        String request=requestDigest(actor.requesterId(),scope,policy);
        actor.verifyBinding(tenant,key,scope,request);
        UUID instance=Objects.requireNonNull(tx.execute(status->{
            limits();reader.admitReportRecoveryAuthorized(actor,tenant,queries);reader.requireAccountingPolicy(tenant,policy,true);
            return jdbc.queryForObject("SELECT reporting.int_report_register_request(?,?,?,?,?,?,?)",UUID.class,
                tenant,UUID.randomUUID(),key,request,scope,"RM-R02","1");
        }));
        tx.executeWithoutResult(status->actor.assertCurrent(tenant,instance));
        var recovered=recover(actor,tenant,queries,instance,policy);
        if(recovered!=null){
            if(prepared!=null)prepared.accept(restoreFile(actor,tenant,instance,queries,policy,request,recovered));
            return recovered;
        }
        disposeExpired(actor,tenant,queries,instance,policy);
        // An earlier Seal may have committed while disposition was waiting.
        recovered=recover(actor,tenant,queries,instance,policy);
        if(recovered!=null){
            if(prepared!=null)prepared.accept(restoreFile(actor,tenant,instance,queries,policy,request,recovered));
            return recovered;
        }
        // Source admission and RR snapshot finish before any reporting writes.
        var manifest=reader.readAccountingReportMonthsAuthorized(actor,tenant,queries,policy);
        if(!scope.equals(manifest.scopeDigest()))throw new IllegalStateException("R02_SCOPE_MISMATCH");
        UUID dataset=UUID.randomUUID(),worker=UUID.randomUUID();
        var plan=SalesReportDatasetPlan.from(manifest,dataset);
        var header=plan.header();
        LocalDate day=Objects.requireNonNull(tx.execute(status->{
            limits();actor.assertCurrent(tenant,instance);
            LocalDate d=jdbc.queryForObject("SELECT (clock_timestamp() AT TIME ZONE 'UTC')::date",LocalDate.class);
            jdbc.queryForObject("SELECT reporting.int_report_ensure_day(?)",Boolean.class,d);
            return d;
        }));
        // A different transaction is necessary: no shared/exclusive day-lock upgrade.
        tx.executeWithoutResult(status->{
            limits();reader.admitReportRecoveryAuthorized(actor,tenant,queries);reader.requireAccountingPolicy(tenant,policy,true);lock(day);
            requireTrue(jdbc.queryForObject("SELECT reporting.int_report_allocate_request(?,?,?,?,?,?,?,?,?)",Boolean.class,
                header.tenant(),instance,dataset,day,worker,header.scopeSha256(),header.sourceManifestSha256(),
                plan.expected().rows(),plan.expected().sha256()),"R02_ALLOCATE");
            if(jdbc.update("""
                INSERT INTO reporting.int_report_source_evidence(tenant_id,dataset_id,staging_date,scope_bytes,source_bytes,canonical_bytes)
                VALUES(?,?,?,?,?,?)
                """,tenant,dataset,day,manifest.scopeBytes(),manifest.sourceBytes(),plan.expected().canonicalBytes())!=1)
                throw new IllegalStateException("R02_EVIDENCE_INSERT");
        });
        if(batch.appendAuthorized(header.tenant(),dataset,day,worker,1L,plan.rows(),()->actor.assertCurrent(tenant,instance))!=plan.rows().size())
            throw new IllegalStateException("R02_BATCH_COUNT");
        tx.executeWithoutResult(status->{
            limits();actor.assertCurrent(tenant,instance);lock(day);
            requireTrue(jdbc.queryForObject("SELECT reporting.int_report_freeze(?,?,?,?,?)",Boolean.class,
                header.tenant(),dataset,day,worker,1L),"R02_FREEZE");
        });
        var observed=validation.validateAndSealAuthorized(header.tenant(),dataset,day,worker,1L,()->actor.assertCurrent(tenant,instance));
        if(!observed.equals(plan.expected()))throw new IllegalStateException("R02_OBSERVED_MISMATCH");
        Receipt ready=Objects.requireNonNull(recover(actor,tenant,queries,instance,policy),"R02_READY_NOT_FOUND");
        if(prepared!=null)prepared.accept(TrustedReportFile.renderAuthorized(actor,instance,ready,manifest,reader,request));
        return ready;
    }
    private TrustedReportFile restoreFile(ReportExecutionAuthority actor,UUID tenant,UUID instance,List<Query> queries,
        AccountingPolicy policy,String request,Receipt receipt){
        var evidence=Objects.requireNonNull(tx.execute(status->{
            limits();reader.admitReportRecoveryAuthorized(actor,tenant,queries);reader.requireAccountingPolicy(tenant,policy,true);
            lock(receipt.stagingDate());
            return jdbc.query("""
                SELECT e.scope_bytes,e.source_bytes
                  FROM reporting.int_report_source_evidence e
                  JOIN reporting.int_report_dataset_attempt a USING(tenant_id,dataset_id,staging_date)
                  JOIN reporting.int_report_request_attempt l USING(tenant_id,dataset_id,staging_date)
                  JOIN reporting.int_report_instance i USING(tenant_id,instance_id)
                 WHERE e.tenant_id=? AND e.dataset_id=? AND e.staging_date=?
                   AND l.instance_id=? AND l.selected_at IS NOT NULL AND l.abandoned_at IS NULL
                   AND a.build_state='READY' AND i.request_digest=?
                   AND a.scope_digest=? AND a.source_manifest_digest=? AND a.observed_digest=?
                """,rs->rs.next()?new byte[][]{rs.getBytes(1),rs.getBytes(2)}:null,
                tenant,receipt.dataset(),receipt.stagingDate(),instance,request,
                receipt.scopeDigest(),receipt.sourceDigest(),receipt.observed().sha256());
        }));
        var manifest=ReportSourceReplay.restore(tenant,queries,policy,evidence[0],evidence[1],receipt);
        return TrustedReportFile.renderAuthorized(actor,instance,receipt,manifest,reader,request);
    }

    static List<Query> requestQueries(long calendar,LocalDate lastClosedMonth,AccountingPolicy policy){
        return List.of(
            new Query(Metric.BOOKED_AMOUNT,calendar,PeriodResolver.Code.M,lastClosedMonth,null,null,null,List.of(),policy.currency()),
            new Query(Metric.BOOKED_ORDERS,calendar,PeriodResolver.Code.M,lastClosedMonth,null,null,null,List.of(),null));
    }
    static String requestDigest(UUID actor,String scope,AccountingPolicy policy){
        try{
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(("RM-R02-REQUEST-2\n"+actor+"\n"+scope+"\n"+policy.country()+"\n"+policy.currency()+"\n"+policy.version()).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private record Candidate(UUID dataset,LocalDate day){}
    private void disposeExpired(ReportExecutionAuthority actor,UUID tenant,List<Query> queries,UUID instance,AccountingPolicy policy){
        var candidates=Objects.requireNonNull(tx.execute(status->{
            limits();reader.admitReportRecoveryAuthorized(actor,tenant,queries);reader.requireAccountingPolicy(tenant,policy,true);
            return jdbc.query("""
                SELECT l.dataset_id,l.staging_date FROM reporting.int_report_request_attempt l
                JOIN reporting.int_report_dataset_attempt a USING(tenant_id,dataset_id,staging_date)
                WHERE l.tenant_id=? AND l.instance_id=? AND l.abandoned_at IS NULL
                  AND l.selected_at IS NULL AND a.build_state<>'READY' AND a.build_until<=clock_timestamp()
                ORDER BY l.staging_date,l.dataset_id LIMIT 4
                """,(rs,n)->new Candidate(rs.getObject(1,UUID.class),rs.getObject(2,LocalDate.class)),tenant,instance);
        }));
        if(candidates.size()>3)throw new IllegalStateException("R02_ATTEMPT_BUDGET");
        for(var candidate:candidates)tx.executeWithoutResult(status->{
            limits();reader.admitReportRecoveryAuthorized(actor,tenant,queries);reader.requireAccountingPolicy(tenant,policy,true);lock(candidate.day());
            jdbc.queryForObject("SELECT reporting.int_report_abandon_request_attempt(?,?,?,?)",Boolean.class,
                tenant,instance,candidate.dataset(),candidate.day());
            actor.requesterId();
        });
    }
    private Receipt recover(ReportExecutionAuthority actor,UUID tenant,List<Query> queries,UUID instance,AccountingPolicy policy){
        return tx.execute(status->{
            limits();reader.admitReportRecoveryAuthorized(actor,tenant,queries);reader.requireAccountingPolicy(tenant,policy,true);
            // Metadata discovery only; take the date fence before selection or data access.
            var candidates=jdbc.query("""
                SELECT l.dataset_id,l.staging_date FROM reporting.int_report_request_attempt l
                JOIN reporting.int_report_dataset_attempt a USING(tenant_id,dataset_id,staging_date)
                WHERE l.tenant_id=? AND l.instance_id=? AND a.build_state='READY' AND l.abandoned_at IS NULL
                ORDER BY l.selected_at DESC NULLS LAST,l.dataset_id LIMIT 2
                """,(rs,n)->new Candidate(rs.getObject(1,UUID.class),rs.getObject(2,LocalDate.class)),tenant,instance);
            if(candidates.isEmpty())return null;
            if(candidates.size()!=1)throw new IllegalStateException("R02_AMBIGUOUS_READY");
            var candidate=candidates.getFirst();lock(candidate.day());
            UUID chosen=jdbc.queryForObject("SELECT reporting.int_report_select_request(?,?,?,?)",UUID.class,
                tenant,instance,candidate.dataset(),candidate.day());
            if(!candidate.dataset().equals(chosen))throw new IllegalStateException("R02_SELECTED_MISMATCH");
            var receipt=jdbc.queryForObject("""
                SELECT a.scope_digest,a.source_manifest_digest,a.expected_rows,a.expected_digest,
                       a.observed_rows,a.observed_digest,e.canonical_bytes
                FROM reporting.int_report_dataset_attempt a JOIN reporting.int_report_source_evidence e
                  USING(tenant_id,dataset_id,staging_date)
                WHERE a.tenant_id=? AND a.dataset_id=? AND a.staging_date=? AND a.build_state='READY'
                  AND a.scope_digest=encode(sha256(e.scope_bytes),'hex')
                  AND a.source_manifest_digest=encode(sha256(e.source_bytes),'hex')
                """,(rs,n)->new Receipt(tenant,chosen,candidate.day(),rs.getString(1),rs.getString(2),
                    new ReportDatasetDigest.Result(rs.getLong(3),rs.getLong(7),rs.getString(4)),
                    new ReportDatasetDigest.Result(rs.getLong(5),rs.getLong(7),rs.getString(6))),
                tenant,chosen,candidate.day());
            actor.requesterId();
            return Objects.requireNonNull(receipt);
        });
    }
    private void limits(){
        jdbc.execute("SET LOCAL lock_timeout = '2s'");
        jdbc.execute("SET LOCAL statement_timeout = '20s'");
    }
    private void lock(LocalDate d){
        jdbc.queryForObject("SELECT 1 FROM pg_advisory_xact_lock_shared(1380794706,?::date-DATE '1970-01-01')",Integer.class,d);
    }
    private static void requireTrue(Boolean value,String message){
        if(!Boolean.TRUE.equals(value))throw new IllegalStateException(message);
    }
}
