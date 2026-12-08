package kz.rm.intelligence;

import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** B4.8 authenticated application port. No HTTP or historical/ML admission. */
@Service
public class AuthorizedAnalyticalReadService {
    public enum Metric {
        BOOKED_ORDERS,FULFILLED_PRODUCT_ORDERS,BOOKED_SKUS,BOOKED_LINES,FULFILLED_LINES,FULFILLED_SKUS,
        BOOKED_AMOUNT,FULFILLED_AMOUNT,BOOKED_PRODUCT_UNITS,FULFILLED_PRODUCT_UNITS,STOCK_IN,STOCK_OUT
    }
    public enum Route { L3,L0 }
    public record Query(Metric metric,long calendarVersion,PeriodResolver.Code period,LocalDate anchor,
                        String region,UUID group,UUID sku,List<UUID> warehouses,String currency){
        public Query{
            Objects.requireNonNull(metric);Objects.requireNonNull(period);Objects.requireNonNull(anchor);
            warehouses=List.copyOf(warehouses);
            if(calendarVersion<1||warehouses.size()>100||new HashSet<>(warehouses).size()!=warehouses.size())
                throw new IllegalArgumentException("ANALYTICAL_SCOPE");
            warehouses=warehouses.stream().sorted().toList();
            if(region!=null&&!region.matches("[0-9]{9}"))throw new IllegalArgumentException("ANALYTICAL_REGION");
            if(currency!=null&&!currency.matches("[A-Z]{3}"))throw new IllegalArgumentException("ANALYTICAL_CURRENCY");
            var m=L3DerivedSeriesService.Metric.valueOf(metric.name());
            if(m.stream.equals("BOOKED")&&(region!=null||!warehouses.isEmpty()))
                throw new IllegalArgumentException("ANALYTICAL_BOOKED_GEOGRAPHY_UNAVAILABLE");
            if(!m.stream.equals("BOOKED")&&warehouses.isEmpty())
                throw new IllegalArgumentException("ANALYTICAL_EXPLICIT_WAREHOUSES_REQUIRED");
            if(m.unit.equals("CURRENCY")!=(currency!=null))
                throw new IllegalArgumentException("ANALYTICAL_CURRENCY_SCOPE");
            if(m.unit.equals("SKU_QUANTITY")&&sku==null)
                throw new IllegalArgumentException("ANALYTICAL_SKU_REQUIRED");
        }
    }
    public record Result(Metric metric,int methodVersion,PeriodResolver.Period period,BigDecimal value,
                         DataQuality quality,Route route,String reason,String qualityReason,String unit,String currency,
                         UUID generation,UUID proof,long sourceRevision,Instant observedAt){}
    private record Pointer(UUID generation,UUID proof,L3DerivedSeriesService.Snapshot snapshot){}
    private record ProofKey(UUID tenant,UUID generation,UUID proof){}
    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager manager;
    private final L3DerivedSeriesService l3;
    private final MultidimensionalCoverageService coverage;
    AuthorizedAnalyticalReadService(JdbcTemplate jdbc,PlatformTransactionManager manager,
            L3DerivedSeriesService l3,MultidimensionalCoverageService coverage){
        this.jdbc=jdbc;this.manager=manager;this.l3=l3;this.coverage=coverage;
    }
    public Result read(VerifiedActor actor,UUID tenant,Query query){
        return readWindow(actor,tenant,query,List.of(query.anchor())).getFirst();
    }
    /** One authorized scope and one MVCC snapshot for a bounded calendar window. */
    List<Result> readWindow(VerifiedActor actor,UUID tenant,Query query,List<LocalDate> anchors){
        return readMetricWindows(actor,tenant,List.of(query),anchors).getFirst();
    }
    /** B5.4: bounded same-grain metric windows in one authorized snapshot. */
    List<List<Result>> readMetricWindows(VerifiedActor actor,UUID tenant,List<Query> queries,List<LocalDate> anchors){
        return readWindows(actor,tenant,queries,anchors,false,null).windows();
    }

    /** Internal report candidate only. Exactly 24 consecutive closed months.
     * Does not grant publication, historical completeness or transport access. */
    ReportSourceManifest readDiagnosticMonths(VerifiedActor actor,UUID tenant,List<Query> queries){
        return readClosedMonths(actor,tenant,queries,null);
    }
    ReportSourceManifest readAccountingReportMonths(VerifiedActor actor,UUID tenant,List<Query> queries,AccountingPolicy accounting){
        return readClosedMonths(actor,tenant,queries,Objects.requireNonNull(accounting,"REPORT_ACCOUNTING_POLICY_REQUIRED"));
    }
    private ReportSourceManifest readClosedMonths(VerifiedActor actor,UUID tenant,List<Query> queries,AccountingPolicy accounting){
        var qs=List.copyOf(queries).stream().sorted(Comparator.comparing(x->x.metric().name())).toList();
        if(qs.isEmpty()||qs.size()>3)throw new IllegalArgumentException("REPORT_METRIC_WINDOW");
        var end=qs.getFirst().anchor();
        if(end.getDayOfMonth()!=1||qs.stream().anyMatch(q->q.period()!=PeriodResolver.Code.M))
            throw new IllegalArgumentException("REPORT_MONTH_ANCHOR");
        var dates=java.util.stream.IntStream.range(0,24).mapToObj(i->end.minusMonths(23-i)).toList();
        var read=readWindows(actor,tenant,qs,dates,true,accounting);
        return ReportSourceManifest.from(tenant,qs,read.windows(),read.evidence(),accounting);
    }
    /** Internal recovery admission; caller holds the transaction until result selection. */
    void admitReportRecovery(VerifiedActor actor,UUID tenant,List<Query> queries){
        if(!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("REPORT_RECOVERY_TRANSACTION_REQUIRED");
        l3.admitReport(actor,tenant);
        for(var q:queries)l3.admit(actor,tenant,L3DerivedSeriesService.Metric.valueOf(q.metric().name()),
            new L3DerivedSeriesService.Filter(q.region(),q.group(),q.sku(),q.warehouses(),q.currency()));
        actor.userId();
    }
    // The alternate authority is restricted to one immutable R02 request.
    void admitReportRecoveryAuthorized(ReportExecutionAuthority actor,UUID tenant,List<Query> queries){
        if(actor.humanActor()!=null){admitReportRecovery(actor.humanActor(),tenant,queries);return;}
        actor.assertCurrent(tenant,null);
        actor.verifyScope(tenant,ReportSourceManifest.scopeDigest(tenant,queries));
    }
    AccountingPolicy admitAccountingPolicyAuthorized(ReportExecutionAuthority actor,UUID tenant){
        if(actor.humanActor()!=null)return admitAccountingPolicy(actor.humanActor(),tenant);
        actor.assertCurrent(tenant,null);
        return accountingPolicy(tenant,true);
    }
    ReportSourceManifest readAccountingReportMonthsAuthorized(ReportExecutionAuthority actor,UUID tenant,List<Query> queries,AccountingPolicy accounting){
        if(actor.humanActor()!=null)return readAccountingReportMonths(actor.humanActor(),tenant,queries,accounting);
        if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("ANALYTICAL_OWN_TRANSACTION");
        var qs=List.copyOf(queries).stream().sorted(Comparator.comparing(x->x.metric().name())).toList();
        actor.verifyScope(tenant,ReportSourceManifest.scopeDigest(tenant,qs));
        var end=qs.getFirst().anchor();
        var dates=java.util.stream.IntStream.range(0,24).mapToObj(i->end.minusMonths(23-i)).toList();
        var admission=new TransactionTemplate(manager);
        admission.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);admission.setTimeout(180);
        var read=Objects.requireNonNull(admission.execute(outer->{
            admitReportRecoveryAuthorized(actor,tenant,qs);
            requireAccountingPolicy(tenant,accounting,true);
            var snapshot=new TransactionTemplate(manager);
            snapshot.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            snapshot.setReadOnly(true);snapshot.setTimeout(120);
            var result=snapshot.execute(inner->readReportSnapshot(tenant,qs,dates,accounting));
            actor.assertCurrent(tenant,null);
            return result;
        }));
        return ReportSourceManifest.from(tenant,qs,read.windows(),read.evidence(),accounting);
    }

    /** Actual tenant policy, not global defaults or arbitrary client currency. */
    record AccountingPolicy(String country,String currency,long version){
        AccountingPolicy{
            if(country==null||!country.matches("[A-Z]{2}")||currency==null||!currency.matches("[A-Z]{3}")||version<1)
                throw new IllegalArgumentException("REPORT_ACCOUNTING_POLICY");
            java.util.Currency.getInstance(currency);
        }
    }
    AccountingPolicy admitAccountingPolicy(VerifiedActor actor,UUID tenant){
        if(!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("REPORT_RECOVERY_TRANSACTION_REQUIRED");
        l3.admitReport(actor,tenant);
        l3.admit(actor,tenant,L3DerivedSeriesService.Metric.BOOKED_ORDERS,
            new L3DerivedSeriesService.Filter(null,null,null,List.of(),null));
        return accountingPolicy(tenant,true);
    }
    void requireAccountingPolicy(UUID tenant,AccountingPolicy expected,boolean lock){
        if(!Objects.requireNonNull(expected).equals(accountingPolicy(tenant,lock)))
            throw new IllegalStateException("REPORT_ACCOUNTING_POLICY_CHANGED");
    }
    private AccountingPolicy accountingPolicy(UUID tenant,boolean lock){
        var policy=jdbc.query("""
            SELECT p.market_country,p.accounting_currency,p.policy_version
            FROM public.tenant_currency_policy p
            WHERE p.tenant_id=? AND p.status='ACTIVE'
              AND EXISTS(SELECT 1 FROM public.tenant_allowed_currency a
                WHERE a.tenant_id=p.tenant_id AND a.currency_code=p.accounting_currency
                  AND a.purpose='ACCOUNTING' AND a.state='ENABLED')
            """+(lock?" FOR SHARE OF p":""),rs->rs.next()?new AccountingPolicy(rs.getString(1).trim(),
            rs.getString(2).trim(),rs.getLong(3)):null,tenant);
        if(policy==null)throw new IllegalStateException("REPORT_ACCOUNTING_POLICY_NOT_ACTIVE");
        return policy;
    }
    /** Internal diagnostic report read. Caller owns the authorized read-only RR snapshot;
     * this method never opens another transaction or returns a publication permit. */
    ReportSourceManifest readNativeAccountingReportInSnapshot(UUID tenant,long calendar,LocalDate last){
        if(!TransactionSynchronizationManager.isActualTransactionActive()
            ||!TransactionSynchronizationManager.isCurrentTransactionReadOnly()
            ||!Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                TransactionDefinition.ISOLATION_REPEATABLE_READ))
            throw new IllegalStateException("NATIVE_REPORT_SNAPSHOT_REQUIRED");
        if(calendar<1||last==null||last.getDayOfMonth()!=1)throw new IllegalArgumentException("REPORT_MONTH_ANCHOR");
        var accounting=accountingPolicy(tenant,false);
        var queries=List.of(
            new Query(Metric.BOOKED_AMOUNT,calendar,PeriodResolver.Code.M,last,null,null,null,List.of(),accounting.currency()),
            new Query(Metric.BOOKED_ORDERS,calendar,PeriodResolver.Code.M,last,null,null,null,List.of(),null));
        var dates=java.util.stream.IntStream.range(0,24).mapToObj(i->last.minusMonths(23-i)).toList();
        var read=readReportSnapshot(tenant,queries,dates,accounting);
        return ReportSourceManifest.from(tenant,queries,read.windows(),read.evidence(),accounting);
    }
    private record WindowRead(List<List<Result>> windows,ReportSourceManifest.SnapshotEvidence evidence){}
    private WindowRead readWindows(VerifiedActor actor,UUID tenant,List<Query> queries,List<LocalDate> anchors,boolean report,AccountingPolicy accounting){
        return readWindows(actor,tenant,queries,anchors,report,accounting,report);
    }
    /** Existing scoped snapshot path, with the additional report-generation permission.
     * No new source, transaction strategy or calculation engine. */
    byte[] renderScopedTemplate(VerifiedActor actor,UUID tenant,String code,List<Query> queries,List<LocalDate> anchors,
                                BusinessInterpretationEngine.Policy policy,BusinessAnomalyAssessment.Policy anomaly){
        var qs=List.copyOf(queries);var dates=List.copyOf(anchors);
        ReportTemplateRenderer.requireWindow(code,qs,dates,policy,anomaly);
        var read=readWindows(actor,tenant,qs,dates,false,null,true);
        return ReportTemplateRenderer.renderWindow(code,tenant,actor.userId(),qs,dates,read.windows(),policy,anomaly);
    }
    private WindowRead readWindows(VerifiedActor actor,UUID tenant,List<Query> queries,List<LocalDate> anchors,
                                   boolean report,AccountingPolicy accounting,boolean reportPermission){
        Objects.requireNonNull(actor);Objects.requireNonNull(tenant);
        var qs=List.copyOf(queries);
        if(qs.isEmpty()||qs.size()>3||qs.stream().map(Query::metric).distinct().count()!=qs.size())
            throw new IllegalArgumentException("ANALYTICAL_METRIC_WINDOW");
        var q0=qs.getFirst();
        if(qs.stream().anyMatch(q->q.calendarVersion()!=q0.calendarVersion()||q.period()!=q0.period()
            ||!q.anchor().equals(q0.anchor())||!Objects.equals(q.region(),q0.region())
            ||!Objects.equals(q.group(),q0.group())||!Objects.equals(q.sku(),q0.sku())
            ||!q.warehouses().equals(q0.warehouses())))
            throw new IllegalArgumentException("ANALYTICAL_METRIC_SCOPE");
        var dates=List.copyOf(anchors);
        if(dates.isEmpty()||dates.size()>(report?24:12)||new HashSet<>(dates).size()!=dates.size())
            throw new IllegalArgumentException("ANALYTICAL_WINDOW_SIZE");
        // Native sessions already own an account-fenced writable RC transaction.
        // Never detach the native principal or start another admission transaction.
        if(TransactionSynchronizationManager.isActualTransactionActive()){
            if(!actor.isNativeSession() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                    TransactionDefinition.ISOLATION_READ_COMMITTED))
                throw new IllegalStateException("ANALYTICAL_OWN_TRANSACTION");
        }
        var admission=new TransactionTemplate(manager);
        admission.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);admission.setTimeout(180);
        return admission.execute(outer->{
            if(reportPermission)l3.admitReport(actor,tenant);
            for(var q:qs)l3.admit(actor,tenant,L3DerivedSeriesService.Metric.valueOf(q.metric().name()),
                new L3DerivedSeriesService.Filter(q.region(),q.group(),q.sku(),q.warehouses(),q.currency()));
            if(accounting!=null)requireAccountingPolicy(tenant,accounting,true);
            var snapshot=new TransactionTemplate(manager);
            snapshot.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            snapshot.setReadOnly(true);snapshot.setTimeout(120);
            WindowRead result=snapshot.execute(inner->{
                // Reuse only within this read-only RR snapshot; every new request
                // still runs the full independent proof validation.
                var checkedProofs=new HashMap<ProofKey,MultidimensionalCoverageService.Status>();
                if(report)return readReportSnapshot(tenant,qs,dates,accounting);
                var context=loadReadSnapshotContext(tenant,q0);
                return new WindowRead(qs.stream().map(query->{
                    var m=L3DerivedSeriesService.Metric.valueOf(query.metric().name());
                    var f=new L3DerivedSeriesService.Filter(query.region(),query.group(),query.sku(),query.warehouses(),query.currency());
                    return dates.stream().map(anchor->readSnapshot(tenant,new Query(query.metric(),query.calendarVersion(),
                        query.period(),anchor,query.region(),query.group(),query.sku(),query.warehouses(),query.currency()),m,f,checkedProofs,context)).toList();
                }).toList(),null);
            });
            actor.userId();
            return result;
        });
    }

    /** Closed month report extraction. One calendar/revision/pointer lookup
     * per snapshot and one grouped L0/L3 query per metric and route. */
    private WindowRead readReportSnapshot(UUID tenant,List<Query> queries,List<LocalDate> dates,AccountingPolicy accounting){
        if(!Boolean.TRUE.equals(jdbc.execute((ConnectionCallback<Boolean>) c->
            c.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("postgresql"))))
            throw new IllegalStateException("ANALYTICAL_POSTGRESQL_REQUIRED");
        var q0=queries.getFirst();
        String zone=jdbc.query("SELECT zone_id FROM crm.int_calendar_policy WHERE tenant_id=? AND version=?",
            rs->rs.next()?rs.getString(1):null,tenant,q0.calendarVersion());
        if(zone==null)throw new IllegalArgumentException("CALENDAR_VERSION_NOT_FOUND");
        if(q0.group()!=null&&!Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM crm.cat_group_node WHERE tenant_id=? AND id=?)",Boolean.class,tenant,q0.group())))
            throw new IllegalArgumentException("ANALYTICAL_GROUP_NOT_FOUND");
        if(q0.sku()!=null&&!Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM crm.cat_item WHERE tenant_id=? AND id=?)",Boolean.class,tenant,q0.sku())))
            throw new IllegalArgumentException("ANALYTICAL_SKU_NOT_FOUND");
        var policy=new PeriodResolver.Policy(ZoneId.of(zone),q0.calendarVersion());
        var periods=dates.stream().map(d->PeriodResolver.resolve(PeriodResolver.Code.M,d,policy)).toList();
        Instant now=Objects.requireNonNull(jdbc.queryForObject("SELECT transaction_timestamp()",Timestamp.class)).toInstant();
        if(periods.getLast().endExclusive().isAfter(now))throw new IllegalArgumentException("REPORT_MONTH_NOT_CLOSED");
        if(accounting!=null){
            requireAccountingPolicy(tenant,accounting,false);
            if(queries.size()!=2||queries.stream().anyMatch(q->q.region()!=null||q.group()!=null||q.sku()!=null||!q.warehouses().isEmpty())
                ||queries.stream().noneMatch(q->q.metric()==Metric.BOOKED_AMOUNT&&accounting.currency().equals(q.currency()))
                ||queries.stream().noneMatch(q->q.metric()==Metric.BOOKED_ORDERS))
                throw new IllegalArgumentException("REPORT_ACCOUNTING_SCOPE");
            // No qualified conversion facts yet. Do not silently omit foreign rows.
            if(Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM crm.int_l2_expected_source
                  WHERE tenant_id=? AND stream_code='BOOKED' AND event_at>=? AND event_at<?
                    AND currency IS DISTINCT FROM ?)
                """,Boolean.class,tenant,Timestamp.from(periods.getFirst().startInclusive()),
                Timestamp.from(periods.getLast().endExclusive()),accounting.currency())))
                throw new IllegalStateException("REPORT_ACCOUNTING_FX_EVIDENCE_REQUIRED");
        }
        var source=Objects.requireNonNull(jdbc.queryForObject("""
            SELECT coalesce((SELECT revision FROM crm.int_source_revision WHERE tenant_id=?),0),
                   (SELECT count(*) FROM crm.int_source_revision_event WHERE tenant_id=?)
            """,(rs,n)->new long[]{rs.getLong(1),rs.getLong(2)},tenant,tenant));
        long revision=Math.addExact(source[0],source[1]);
        Pointer pointer=jdbc.query("""
            SELECT a.generation_id,a.dim_proof_id,g.from_day,g.until_day,
              d.dirty_revision,d.receipt_revision,d.materialization_revision,l.revision
            FROM crm.int_active_generation a
            JOIN crm.int_projection_generation g USING(tenant_id,generation_id)
            JOIN crm.int_projection_lifecycle l USING(tenant_id,generation_id)
            JOIN crm.int_dim_revision d USING(tenant_id,generation_id)
            WHERE a.tenant_id=? AND a.projection_code='L3' AND l.lifecycle_state='ACTIVE'
              AND g.calendar_version=? AND g.method_version=1
            """,rs->rs.next()?new Pointer(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                new L3DerivedSeriesService.Snapshot(rs.getObject(3,LocalDate.class),rs.getObject(4,LocalDate.class),
                    policy,new L3DerivedSeriesService.Revision(revision,rs.getLong(5),rs.getLong(6),rs.getLong(7),rs.getLong(8)))):null,
            tenant,q0.calendarVersion());
        var inside=pointer==null?List.<PeriodResolver.Period>of():periods.stream().filter(period->
            !period.startInclusive().atZone(policy.zone()).toLocalDate().isBefore(pointer.snapshot().from())
            &&!period.endExclusive().atZone(policy.zone()).toLocalDate().isAfter(pointer.snapshot().until())).toList();
        var proofStatus=inside.isEmpty()?null:coverage.statusInSnapshot(tenant,pointer.generation(),pointer.proof());
        var windows=new ArrayList<List<Result>>();
        for(var q:queries){
            var metric=L3DerivedSeriesService.Metric.valueOf(q.metric().name());
            var filter=new L3DerivedSeriesService.Filter(q.region(),q.group(),q.sku(),q.warehouses(),q.currency());
            var resolved=new HashMap<PeriodResolver.Period,Result>();
            var reasons=new HashMap<PeriodResolver.Period,String>();
            for(var period:periods)reasons.put(period,pointer==null?"NO_MATCHING_ACTIVE_GENERATION":
                inside.contains(period)?"PROOF_"+proofStatus.name():"OUTSIDE_GENERATION");
            if(proofStatus==MultidimensionalCoverageService.Status.CURRENT){
                for(var obs:l3.readPeriods(tenant,pointer.generation(),metric,filter,q.period(),inside,pointer.snapshot())){
                    if(obs.quality()==DataQuality.STALE)reasons.put(obs.period(),"PERIOD_STAMP_STALE");
                    else resolved.put(obs.period(),result(q,metric,obs.period(),obs.value(),Route.L3,"CURRENT_SOURCE_PARITY",
                        pointer.generation(),pointer.proof(),revision,now));
                }
            }
            var fallback=periods.stream().filter(period->!resolved.containsKey(period)).toList();
            var values=ownerValues(tenant,metric,filter,fallback);
            for(var period:fallback)resolved.put(period,result(q,metric,period,values.get(period),Route.L0,
                reasons.get(period),null,null,revision,now));
            windows.add(periods.stream().map(resolved::get).toList());
        }
        var evidence=pointer==null?new ReportSourceManifest.SnapshotEvidence(source[0],source[1],null,null,null,null,null,null,null,null,"NO_MATCHING_ACTIVE_GENERATION"):
            new ReportSourceManifest.SnapshotEvidence(source[0],source[1],pointer.generation(),pointer.proof(),
                pointer.snapshot().from(),pointer.snapshot().until(),pointer.snapshot().revision().dirty(),
                pointer.snapshot().revision().receipt(),pointer.snapshot().revision().materialization(),
                pointer.snapshot().revision().lifecycle(),proofStatus==null?"NOT_EVALUATED":proofStatus.name());
        return new WindowRead(List.copyOf(windows),evidence);
    }

    /** An inner join avoids counting the synthetic row of an empty month.
     * Absent groups are mapped to null, never to a fabricated zero. */
    private Map<PeriodResolver.Period,BigDecimal> ownerValues(UUID tenant,L3DerivedSeriesService.Metric m,
            L3DerivedSeriesService.Filter f,List<PeriodResolver.Period> periods){
        if(periods.isEmpty())return Map.of();
        var args=new ArrayList<Object>();
        for(int i=0;i<periods.size();i++){
            args.add(i);args.add(Timestamp.from(periods.get(i).startInclusive()));args.add(Timestamp.from(periods.get(i).endExclusive()));
        }
        var sql=new StringBuilder("""
            WITH requested(ordinal,lo,hi) AS (VALUES %s)
            SELECT r.ordinal,%s FROM requested r JOIN crm.int_l2_expected_source s
              ON s.event_at>=r.lo AND s.event_at<r.hi
            WHERE tenant_id=? AND stream_code=?
            """.formatted(String.join(",",Collections.nCopies(periods.size(),"(CAST(? AS integer),CAST(? AS timestamptz),CAST(? AS timestamptz))")),ownerExpression(m)));
        args.add(tenant);args.add(m.stream);
        ownerFilters(sql,args,tenant,m,f);
        sql.append(" GROUP BY r.ordinal");
        var values=new HashMap<PeriodResolver.Period,BigDecimal>();
        jdbc.query(sql.toString(),(org.springframework.jdbc.core.RowCallbackHandler)rs->{
            int i=rs.getInt(1);
            if(i<0||i>=periods.size()||values.containsKey(periods.get(i)))throw new IllegalStateException("REPORT_OWNER_PERIOD");
            values.put(periods.get(i),rs.getBigDecimal(2));
        },args.toArray());
        return values;
    }
    record IntradayObservation(Result result,Instant readObservedAt){}
    /** Called only after the outer service IAM and job fences are held.
     * Current-day BOOKED_ORDERS only, same ownerValue and result factory. */
    IntradayObservation readIntraday(kz.rm.iam.TenantAuthorization.IntradayReadPermit permit,UUID tenant,long calendar,LocalDate day){
        Objects.requireNonNull(permit).assertCurrent(tenant);
        var tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        tx.setReadOnly(true);tx.setTimeout(120);
        return Objects.requireNonNull(tx.execute(status->{
            String zone=jdbc.queryForObject("SELECT zone_id FROM crm.int_calendar_policy WHERE tenant_id=? AND version=?",
                String.class,tenant,calendar);
            var period=PeriodResolver.resolve(PeriodResolver.Code.D,day,new PeriodResolver.Policy(ZoneId.of(zone),calendar));
            var time=Objects.requireNonNull(jdbc.queryForObject("SELECT transaction_timestamp()",Timestamp.class)).toInstant();
            var observed=Objects.requireNonNull(jdbc.queryForObject("SELECT clock_timestamp()",Timestamp.class)).toInstant();
            if(time.isBefore(period.startInclusive())||!time.isBefore(period.endExclusive()))
                throw new IllegalStateException("INT_INTRADAY_DAY_DRIFT");
            long revision=sourceRevision(tenant);
            // Diagnostic only: the existing ownerValue remains the sole metric
            // calculation. Group all visible PLACED events for candidate orders
            // before the cutoff test (including duplicates outside the cutoff).
            boolean ambiguous=Boolean.TRUE.equals(jdbc.queryForObject("""
                WITH candidates AS (
                    SELECT DISTINCT order_id FROM crm.sales_order_status_event
                    WHERE tenant_id=? AND event_type='PLACED' AND occurred_at>=? AND occurred_at<?
                )
                SELECT EXISTS(
                    SELECT 1 FROM candidates c
                    WHERE (SELECT count(*) FROM crm.sales_order_status_event e
                        WHERE e.tenant_id=? AND e.order_id=c.order_id AND e.event_type='PLACED')<>1
                    OR NOT EXISTS(SELECT 1 FROM crm.sales_order_line l WHERE l.tenant_id=? AND l.order_id=c.order_id))
                """,Boolean.class,tenant,Timestamp.from(period.startInclusive()),Timestamp.from(time),tenant,tenant));
            if(ambiguous)throw new IllegalStateException("INT_INTRADAY_SOURCE_AMBIGUOUS");
            var metric=L3DerivedSeriesService.Metric.BOOKED_ORDERS;
            var q=new Query(Metric.BOOKED_ORDERS,calendar,PeriodResolver.Code.D,day,null,null,null,List.of(),null);
            var value=ownerValue(tenant,metric,new L3DerivedSeriesService.Filter(null,null,null,List.of(),null),period,time);
            return new IntradayObservation(result(q,metric,period,value,Route.L0,"OPEN_PERIOD",null,null,revision,time),observed);
        }));
    }
    private long sourceRevision(UUID tenant){
        return Objects.requireNonNull(jdbc.queryForObject("""
            SELECT coalesce((SELECT revision FROM crm.int_source_revision WHERE tenant_id=?),0)
              +(SELECT count(*) FROM crm.int_source_revision_event WHERE tenant_id=?)
            """,Long.class,tenant,tenant));
    }
    private record ReadSnapshotContext(PeriodResolver.Policy policy,Instant now,long revision,Pointer pointer){}
    private ReadSnapshotContext loadReadSnapshotContext(UUID tenant,Query q){
        if(!Boolean.TRUE.equals(jdbc.execute((ConnectionCallback<Boolean>) c->
            c.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("postgresql"))))
            throw new IllegalStateException("ANALYTICAL_POSTGRESQL_REQUIRED");
        String zone=jdbc.query("SELECT zone_id FROM crm.int_calendar_policy WHERE tenant_id=? AND version=?",
            rs->rs.next()?rs.getString(1):null,tenant,q.calendarVersion());
        if(zone==null)throw new IllegalArgumentException("CALENDAR_VERSION_NOT_FOUND");
        if(q.group()!=null&&!Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM crm.cat_group_node WHERE tenant_id=? AND id=?)",Boolean.class,tenant,q.group())))
            throw new IllegalArgumentException("ANALYTICAL_GROUP_NOT_FOUND");
        if(q.sku()!=null&&!Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM crm.cat_item WHERE tenant_id=? AND id=?)",Boolean.class,tenant,q.sku())))
            throw new IllegalArgumentException("ANALYTICAL_SKU_NOT_FOUND");
        var policy=new PeriodResolver.Policy(ZoneId.of(zone),q.calendarVersion());
        Instant now=Objects.requireNonNull(jdbc.queryForObject("SELECT transaction_timestamp()",Timestamp.class)).toInstant();
        long revision=sourceRevision(tenant);
        Pointer pointer=jdbc.query("""
            SELECT a.generation_id,a.dim_proof_id,g.from_day,g.until_day,
              d.dirty_revision,d.receipt_revision,d.materialization_revision,l.revision
            FROM crm.int_active_generation a
            JOIN crm.int_projection_generation g USING(tenant_id,generation_id)
            JOIN crm.int_projection_lifecycle l USING(tenant_id,generation_id)
            JOIN crm.int_dim_revision d USING(tenant_id,generation_id)
            WHERE a.tenant_id=? AND a.projection_code='L3' AND l.lifecycle_state='ACTIVE'
              AND g.calendar_version=? AND g.method_version=1
            """,rs->rs.next()?new Pointer(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                new L3DerivedSeriesService.Snapshot(rs.getObject(3,LocalDate.class),rs.getObject(4,LocalDate.class),
                    policy,new L3DerivedSeriesService.Revision(revision,rs.getLong(5),rs.getLong(6),rs.getLong(7),rs.getLong(8)))):null,
            tenant,q.calendarVersion());
        return new ReadSnapshotContext(policy,now,revision,pointer);
    }
    private Result readSnapshot(UUID tenant,Query q,L3DerivedSeriesService.Metric m,L3DerivedSeriesService.Filter f,
            Map<ProofKey,MultidimensionalCoverageService.Status> checkedProofs,ReadSnapshotContext context){
        var policy=context.policy();
        var period=PeriodResolver.resolve(q.period(),q.anchor(),policy);
        Instant now=context.now();
        long revision=context.revision();
        if(!period.startInclusive().isBefore(now))
            return result(q,m,period,null,Route.L0,"FUTURE_PERIOD",null,null,revision,now);
        Pointer pointer=context.pointer();
        String reason=period.endExclusive().isAfter(now)?"OPEN_PERIOD":"NO_MATCHING_ACTIVE_GENERATION";
        LocalDate from=period.startInclusive().atZone(policy.zone()).toLocalDate();
        LocalDate until=period.endExclusive().atZone(policy.zone()).toLocalDate();
        if(pointer!=null){
            if(from.isBefore(pointer.snapshot().from())||until.isAfter(pointer.snapshot().until()))
                reason="OUTSIDE_GENERATION";
            else if(period.endExclusive().isAfter(now))reason="OPEN_PERIOD";
            else{
                var key=new ProofKey(tenant,pointer.generation(),pointer.proof());
                var status=checkedProofs.computeIfAbsent(key,k->coverage.statusInSnapshot(k.tenant(),k.generation(),k.proof()));
                reason="PROOF_"+status.name();
                if(status==MultidimensionalCoverageService.Status.CURRENT){
                    var obs=l3.readPeriods(tenant,pointer.generation(),m,f,q.period(),List.of(period),pointer.snapshot()).getFirst();
                    if(obs.quality()!=DataQuality.STALE)
                        return result(q,m,period,obs.value(),Route.L3,"CURRENT_SOURCE_PARITY",
                            pointer.generation(),pointer.proof(),revision,now);
                    reason="PERIOD_STAMP_STALE";
                }
            }
        }
        // L0 reads owner source rows, not a retired or stale materialization.
        // Same historical keys, filters and grain as L3; never sum distinct counts.
        BigDecimal value=ownerValue(tenant,m,f,period,now);
        return result(q,m,period,value,Route.L0,reason,null,null,revision,now);
    }
    private static Result result(Query q,L3DerivedSeriesService.Metric m,PeriodResolver.Period period,
            BigDecimal value,Route route,String reason,UUID gen,UUID proof,long revision,Instant now){
        // Source parity is not historical completeness; preserve the existing PARTIAL contract.
        String qualityReason=value==null?"NO_QUALIFIED_OBSERVATION":
            period.endExclusive().isAfter(now)?"PERIOD_NOT_CLOSED":"HISTORICAL_COVERAGE_UNQUALIFIED";
        return new Result(q.metric(),1,period,value,value==null?DataQuality.MISSING:DataQuality.PARTIAL,
            route,reason,qualityReason,m.unit,q.currency(),gen,proof,revision,now);
    }
    private BigDecimal ownerValue(UUID tenant,L3DerivedSeriesService.Metric m,L3DerivedSeriesService.Filter f,
            PeriodResolver.Period period,Instant now){
        var args=new ArrayList<Object>();
        args.add(tenant);args.add(m.stream);args.add(Timestamp.from(period.startInclusive()));
        args.add(Timestamp.from(period.endExclusive().isAfter(now)?now:period.endExclusive()));
        StringBuilder sql=new StringBuilder("""
            SELECT %s FROM crm.int_l2_expected_source
            WHERE tenant_id=? AND stream_code=? AND event_at>=? AND event_at<?
            """.formatted(ownerExpression(m)));
        ownerFilters(sql,args,tenant,m,f);
        return jdbc.queryForObject(sql.toString(),BigDecimal.class,args.toArray());
    }
    private static String ownerExpression(L3DerivedSeriesService.Metric m){
        return switch(m.operation){
                case "ORDER" -> "CASE WHEN count(*)>0 THEN count(DISTINCT order_id)::numeric END";
                case "SKU" -> "CASE WHEN count(*)>0 AND count(sku_id)=count(*) THEN count(DISTINCT sku_id)::numeric END";
                case "LINE" -> "CASE WHEN count(*)>0 AND count(line_id)=count(*) THEN count(DISTINCT line_id)::numeric END";
                case "AMOUNT" -> "sum(amount)";
                case "PRODUCT_UNITS" -> "CASE WHEN count(*)=count(product_order_units) THEN sum(product_order_units) END";
                case "QTY_IN" -> "sum(qty_in)";
                case "QTY_OUT" -> "sum(qty_out)";
                default -> throw new IllegalArgumentException("ANALYTICAL_METRIC");
        };
    }
    private static void ownerFilters(StringBuilder sql,List<Object> args,UUID tenant,L3DerivedSeriesService.Metric m,L3DerivedSeriesService.Filter f){
        if(f.region()!=null){sql.append(" AND region_code=?");args.add(f.region());}
        if(f.group()!=null){
            sql.append("""
                AND group_id IN (
                    WITH RECURSIVE descendants(id) AS (
                        SELECT id FROM crm.cat_group_node WHERE tenant_id=? AND id=?
                        UNION SELECT n.id FROM crm.cat_group_node n JOIN descendants d ON n.parent_id=d.id WHERE n.tenant_id=?
                    ) SELECT id FROM descendants)
                """);
            args.add(tenant);args.add(f.group());args.add(tenant);
        }
        if(f.sku()!=null){sql.append(" AND sku_id=?");args.add(f.sku());}
        if(f.currency()!=null){sql.append(" AND currency=?");args.add(f.currency());}
        if(!f.warehouses().isEmpty()){
            sql.append(" AND warehouse_id IN (").append(String.join(",",Collections.nCopies(f.warehouses().size(),"?"))).append(")");
            args.addAll(f.warehouses());
        }
        if(m==L3DerivedSeriesService.Metric.FULFILLED_PRODUCT_ORDERS||m.operation.equals("PRODUCT_UNITS"))
            sql.append(" AND item_kind='PRODUCT'");

    }
}
