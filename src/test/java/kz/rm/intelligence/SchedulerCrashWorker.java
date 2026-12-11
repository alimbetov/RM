package kz.rm.intelligence;

import kz.rm.RmApplication;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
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

/** Test-only independent process. The pre-commit hook executes in the real
 * activation transaction after the production completion fence has succeeded. */
public final class SchedulerCrashWorker {
    private SchedulerCrashWorker(){}
    public static void main(String[] args) throws Exception {
        long mainStarted=System.nanoTime();
        String mode=args[0];
        UUID tenant=UUID.fromString(args[1]),job=UUID.fromString(args[3]),proof=UUID.fromString(args[4]);
        LocalDate from=LocalDate.parse(args[2]);
        kz.rm.qualification.ChildJvmTiming.mark(kz.rm.qualification.ChildJvmTiming.Worker.SCHEDULER_ACTIVATION, kz.rm.qualification.ChildJvmTiming.Phase.MAIN_TO_CONTEXT, mainStarted);
        long contextStarted=System.nanoTime();
        try(var ctx=new SpringApplicationBuilder(RmApplication.class).profiles("test")
                .web(WebApplicationType.SERVLET).run("--server.port=-1",
                    "--rm.mvp.service-mode.enabled=true","--rm.currency.commerce-admission.enabled=true",
                    "--rm.intelligence.scheduler.enabled=false")){
            kz.rm.qualification.ChildJvmTiming.mark(kz.rm.qualification.ChildJvmTiming.Worker.SCHEDULER_ACTIVATION, kz.rm.qualification.ChildJvmTiming.Phase.CONTEXT_STARTUP, contextStarted);
            var jdbc=ctx.getBean(JdbcTemplate.class);
            var manager=ctx.getBean(PlatformTransactionManager.class);
            var actual=ctx.getBean(AnalyticalJobRepository.class);
            var coverage=ctx.getBean(MultidimensionalCoverageService.class);
            UUID worker=UUID.randomUUID();
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(60);
            AnalyticalJobRepository.Claim claim;
            for(;;){
                var next=actual.claimNext(worker,Map.of(tenant,from),1,mode.equals("before")?30:300);
                if(next.isPresent()){claim=next.get();break;}
                if(System.nanoTime()>deadline)throw new AssertionError("claim timed out");
                Thread.sleep(100);
            }
            assertEquals(job,claim.job());
            if(mode.equals("before")){
                var hooked=new AnalyticalJobRepository(jdbc,manager){
                    @Override void completeNight(Claim c,MultidimensionalCoverageService.Activation activation){
                        super.completeNight(c,activation);
                        assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                            @Override public void beforeCommit(boolean readOnly){
                                assertEquals("COMPLETED",jdbc.queryForObject("""
                                    SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?
                                    """,String.class,tenant,job));
                                assertEquals(1,jdbc.queryForObject("""
                                    SELECT count(*) FROM crm.int_active_generation
                                    WHERE tenant_id=? AND generation_id=? AND dim_proof_id=?
                                    """,Integer.class,tenant,c.generation(),activation.activeProof()));
                                Runtime.getRuntime().halt(81);
                            }
                        });
                    }
                };
                coverage.activateScheduled(claim,proof,hooked);
                throw new AssertionError("pre-commit crash hook not reached");
            }
            assertEquals("after",mode);
            coverage.activateScheduled(claim,proof,actual);
            Runtime.getRuntime().halt(82);
        }
    }

    static void run(String mode,int expected,UUID tenant,LocalDate from,UUID job,UUID proof) throws Exception {
        var java=Path.of(System.getProperty("java.home"),"bin","java");
        var log=Files.createTempFile(Path.of("target"),"scheduler-crash-"+mode+"-",".log");
        Process child=new ProcessBuilder(java.toString(),"-Xmx384m","-cp",
            System.getProperty("surefire.test.class.path",System.getProperty("java.class.path")),
            SchedulerCrashWorker.class.getName(),mode,tenant.toString(),from.toString(),job.toString(),proof.toString())
            .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try{
            assertTrue(child.waitFor(150,TimeUnit.SECONDS),mode+" timed out: "+log);
            assertEquals(expected,child.exitValue(),()->mode+" child output: "+log);
            kz.rm.qualification.ChildJvmTiming.relay(log, child.pid(), kz.rm.qualification.ChildJvmTiming.Worker.SCHEDULER_ACTIVATION);
        }finally{if(child.isAlive())child.destroyForcibly().waitFor();}
    }
}
