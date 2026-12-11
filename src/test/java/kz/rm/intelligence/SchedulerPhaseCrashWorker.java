package kz.rm.intelligence;

import kz.rm.RmApplication;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.junit.jupiter.api.Assertions.*;

/** Test-only JVM process. The adapter registers a callback in the real
 * production transaction, after its DML, not an unrelated outer transaction. */
public final class SchedulerPhaseCrashWorker {
    private SchedulerPhaseCrashWorker(){}
    public static void main(String[] args) throws Exception{
        long mainStarted=System.nanoTime();
        String phase=args[0];boolean after=Boolean.parseBoolean(args[1]);
        UUID tenant=UUID.fromString(args[2]),job=UUID.fromString(args[4]),gen=UUID.fromString(args[5]),
            event=UUID.fromString(args[6]),order=UUID.fromString(args[7]);
        LocalDate from=LocalDate.parse(args[3]),day=LocalDate.parse(args[8]);
        kz.rm.qualification.ChildJvmTiming.mark(kz.rm.qualification.ChildJvmTiming.Worker.SCHEDULER_PHASE, kz.rm.qualification.ChildJvmTiming.Phase.MAIN_TO_CONTEXT, mainStarted);
        long contextStarted=System.nanoTime();
        try(var ctx=new SpringApplicationBuilder(RmApplication.class).profiles("test")
            .web(WebApplicationType.SERVLET).run("--server.port=-1","--rm.mvp.service-mode.enabled=true",
                "--rm.currency.commerce-admission.enabled=true","--rm.intelligence.scheduler.enabled=false")){
            kz.rm.qualification.ChildJvmTiming.mark(kz.rm.qualification.ChildJvmTiming.Worker.SCHEDULER_PHASE, kz.rm.qualification.ChildJvmTiming.Phase.CONTEXT_STARTUP, contextStarted);
            var jdbc=ctx.getBean(JdbcTemplate.class);
            var manager=ctx.getBean(PlatformTransactionManager.class);
            var jobs=ctx.getBean(AnalyticalJobRepository.class);
            var scope=Map.of(tenant,from);
            UUID worker=UUID.randomUUID();
            int exit=exitCode(phase,after);
            if(phase.equals("claim")){
                var hook=hooked(manager,()->{
                    assertEquals(1,jdbc.queryForObject("""
                        SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=? AND generation_id=?
                          AND status='RUNNING' AND attempt_token=1 AND attempts=1 AND lease_owner=? AND cluster_slot=1
                        """,Integer.class,tenant,job,gen,worker));
                    return true;
                },after,exit);
                new AnalyticalJobRepository(jdbc,hook).claimNext(worker,scope,1,20);
            }else{
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(60);
                AnalyticalJobRepository.Claim claim;
                for(;;){
                    var next=jobs.claimNext(worker,scope,1,20);
                    if(next.isPresent()){claim=next.get();break;}
                    if(System.nanoTime()>deadline)throw new AssertionError("phase claim timeout");
                    Thread.sleep(100);
                }
                assertEquals(job,claim.job());assertEquals(gen,claim.generation());
                if(phase.equals("l2")){
                    var hook=hooked(manager,()->{
                        int receipts=jdbc.queryForObject("""
                            SELECT count(*) FROM crm.int_fact_consumer_receipt WHERE tenant_id=? AND consumer_code=?
                              AND owner_module='SALES' AND source_kind='ORDER_PLACED' AND source_id=?
                            """,Integer.class,tenant,ProjectionKind.L2.consumer(gen),event);
                        if(receipts==0)return false;
                        assertEquals(1,receipts);
                        var amount=jdbc.queryForObject("""
                            SELECT sum(amount) FROM crm.int_l2_contribution WHERE tenant_id=? AND generation_id=? AND stream_code='BOOKED' AND order_id=?
                            """,BigDecimal.class,tenant,gen,order);
                        assertNotNull(amount);assertEquals(0,amount.compareTo(new BigDecimal("225")));
                        return true;
                    },after,exit);
                    var delivery=new CanonicalFactDeliveryService(jdbc,hook,ctx.getBean(CanonicalFactAppender.class));
                    new L2ProjectionService(jdbc,hook,delivery).advance(tenant,gen,100);
                }else if(phase.equals("l3")){
                    var hook=hooked(manager,()->{
                        assertEquals(1,jdbc.queryForObject("""
                            SELECT count(*) FROM crm.int_l3_period p JOIN crm.int_dim_revision r USING(tenant_id,generation_id)
                            WHERE p.tenant_id=? AND p.generation_id=? AND p.period_code='D' AND p.from_day=?
                              AND p.refreshed_revision=r.dirty_revision
                            """,Integer.class,tenant,gen,day));
                        var amount=jdbc.queryForObject("""
                            SELECT sum(amount) FROM crm.int_l3_cell WHERE tenant_id=? AND generation_id=?
                              AND period_code='D' AND from_day=? AND stream_code='BOOKED'
                            """,BigDecimal.class,tenant,gen,day);
                        assertNotNull(amount);assertEquals(0,amount.compareTo(new BigDecimal("225")));
                        assertEquals(1,jdbc.queryForObject("""
                            SELECT count(DISTINCT order_id) FROM crm.int_l3_cell_order WHERE tenant_id=? AND generation_id=?
                              AND period_code='D' AND from_day=? AND order_id=?
                            """,Integer.class,tenant,gen,day,order));
                        return true;
                    },after,exit);
                    new L3RollupService(jdbc,hook).refreshIfStale(tenant,gen,PeriodResolver.Code.D,day);
                }else throw new AssertionError("unknown phase");
            }
            throw new AssertionError("phase crash boundary not reached");
        }
    }
    private static PlatformTransactionManager hooked(PlatformTransactionManager delegate,BooleanSupplier target,boolean after,int exit){
        return new PlatformTransactionManager(){
            @Override public TransactionStatus getTransaction(TransactionDefinition definition){
                var tx=delegate.getTransaction(definition);
                assertTrue(tx.isNewTransaction());
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                    private boolean matched;
                    @Override public void beforeCommit(boolean readOnly){
                        matched=target.getAsBoolean();
                        if(matched&&!after)Runtime.getRuntime().halt(exit);
                    }
                    @Override public void afterCommit(){
                        if(matched&&after)Runtime.getRuntime().halt(exit);
                    }
                });
                return tx;
            }
            @Override public void commit(TransactionStatus status){delegate.commit(status);}
            @Override public void rollback(TransactionStatus status){delegate.rollback(status);}
        };
    }
    private static int exitCode(String phase,boolean after){
        return (switch(phase){case "claim"->101;case "l2"->103;case "l3"->105;default->throw new IllegalArgumentException(phase);})+(after?1:0);
    }
    static void run(String phase,boolean after,UUID tenant,LocalDate from,UUID job,UUID generation,UUID event,UUID order,LocalDate day) throws Exception{
        var log=Files.createTempFile(Path.of("target"),"scheduler-crash-"+phase+"-"+(after?"after":"before")+"-",".log");
        Process child=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-Xmx384m","-cp",
            System.getProperty("surefire.test.class.path",System.getProperty("java.class.path")),SchedulerPhaseCrashWorker.class.getName(),
            phase,Boolean.toString(after),tenant.toString(),from.toString(),job.toString(),generation.toString(),event.toString(),order.toString(),day.toString())
            .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try{
            assertTrue(child.waitFor(150,TimeUnit.SECONDS),"phase timeout: "+log);
            assertEquals(exitCode(phase,after),child.exitValue(),()->"phase output: "+log);
            kz.rm.qualification.ChildJvmTiming.relay(log, child.pid(), kz.rm.qualification.ChildJvmTiming.Worker.SCHEDULER_PHASE);
        }finally{if(child.isAlive())child.destroyForcibly().waitFor();}
    }
}
