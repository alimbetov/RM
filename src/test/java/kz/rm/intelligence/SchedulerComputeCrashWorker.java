package kz.rm.intelligence;

import kz.rm.RmApplication;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.junit.jupiter.api.Assertions.*;

/** Real independent process, targeting a particular historical PLACED fact.
 * Hook wraps the actual projection handler; effect and receipt still use
 * the production transaction. No production fault switches. */
public final class SchedulerComputeCrashWorker {
    private SchedulerComputeCrashWorker(){}
    public static void main(String[] args) throws Exception{
        long mainStarted=System.nanoTime();
        String mode=args[0];
        UUID tenant=UUID.fromString(args[1]),job=UUID.fromString(args[3]),event=UUID.fromString(args[4]);
        LocalDate from=LocalDate.parse(args[2]);
        assertTrue(List.of("before","after").contains(mode));
        kz.rm.qualification.ChildJvmTiming.mark(kz.rm.qualification.ChildJvmTiming.Worker.SCHEDULER_COMPUTE, kz.rm.qualification.ChildJvmTiming.Phase.MAIN_TO_CONTEXT, mainStarted);
        long contextStarted=System.nanoTime();
        try(var ctx=new SpringApplicationBuilder(RmApplication.class).profiles("test")
            .web(WebApplicationType.SERVLET).run("--server.port=-1","--rm.mvp.service-mode.enabled=true",
                "--rm.currency.commerce-admission.enabled=true","--rm.intelligence.scheduler.enabled=false")){
            kz.rm.qualification.ChildJvmTiming.mark(kz.rm.qualification.ChildJvmTiming.Worker.SCHEDULER_COMPUTE, kz.rm.qualification.ChildJvmTiming.Phase.CONTEXT_STARTUP, contextStarted);
            var jdbc=ctx.getBean(JdbcTemplate.class);
            var manager=ctx.getBean(PlatformTransactionManager.class);
            var jobs=ctx.getBean(AnalyticalJobRepository.class);
            UUID worker=UUID.randomUUID();
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(60);
            AnalyticalJobRepository.Claim claim;
            for(;;){
                var next=jobs.claimNext(worker,Map.of(tenant,from),1,30);
                if(next.isPresent()){claim=next.get();break;}
                if(System.nanoTime()>deadline)throw new AssertionError("compute claim timeout");
                Thread.sleep(100);
            }
            assertEquals(job,claim.job());
            UUID generation=claim.generation();
            var delivery=new CanonicalFactDeliveryService(jdbc,manager,ctx.getBean(CanonicalFactAppender.class)){
                @Override List<Step> consumeProjectionBatch(UUID t,UUID g,int limit,DatabaseHandler handler){
                    return super.consumeProjectionBatch(t,g,limit,f->{
                        Effect effect=handler.apply(f);
                        if(f.key().sourceId().equals(event)){
                            assertEquals(Effect.APPLIED,effect);
                            assertEquals(tenant,t);assertEquals(generation,g);
                            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                                @Override public void beforeCommit(boolean readOnly){
                                    assertEquals(1,jdbc.queryForObject("""
                                        SELECT count(*) FROM crm.int_fact_consumer_receipt WHERE tenant_id=? AND consumer_code=?
                                          AND owner_module='SALES' AND source_kind='ORDER_PLACED' AND source_id=?
                                        """,Integer.class,t,ProjectionKind.L1.consumer(g),event));
                                    assertEquals(1,jdbc.queryForObject("""
                                        SELECT count(*) FROM crm.int_l1_sales_contribution WHERE tenant_id=? AND generation_id=?
                                          AND event_kind='ORDER_PLACED' AND order_id=?
                                        """,Integer.class,t,g,f.subject()));
                                    if(mode.equals("before"))Runtime.getRuntime().halt(91);
                                }
                                @Override public void afterCommit(){
                                    if(mode.equals("after"))Runtime.getRuntime().halt(92);
                                }
                            });
                        }
                        return effect;
                    });
                }
            };
            var l1=new L1ProjectionService(jdbc,manager,delivery);
            var rebuild=new GenerationRebuildService(jdbc,l1,ctx.getBean(L2ProjectionService.class),
                ctx.getBean(L3RollupService.class),delivery,ctx.getBean(MultidimensionalCoverageService.class));
            var request=new GenerationRebuildService.Request(tenant,generation,claim.calendar(),claim.from(),claim.until());
            // Production rebuild step with test-only short lease; no activation.
            rebuild.step(request,100,128);
            throw new AssertionError("target fact crash hook not reached");
        }
    }
    static void run(String mode,int expected,UUID tenant,LocalDate from,UUID job,UUID event) throws Exception{
        var log=Files.createTempFile(Path.of("target"),"scheduler-crash-compute-"+mode+"-",".log");
        Process child=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),
            "-Xmx384m","-cp",System.getProperty("surefire.test.class.path",System.getProperty("java.class.path")),
            SchedulerComputeCrashWorker.class.getName(),mode,tenant.toString(),from.toString(),job.toString(),event.toString())
            .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try{
            assertTrue(child.waitFor(150,TimeUnit.SECONDS),"compute crash timed out: "+log);
            assertEquals(expected,child.exitValue(),()->"compute child output: "+log);
            kz.rm.qualification.ChildJvmTiming.relay(log, child.pid(), kz.rm.qualification.ChildJvmTiming.Worker.SCHEDULER_COMPUTE);
        }finally{if(child.isAlive())child.destroyForcibly().waitFor();}
    }
}
