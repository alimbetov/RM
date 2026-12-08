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
import static org.junit.jupiter.api.Assertions.*;

/** Test-only two independent JVMs. A two-phase barrier proves overlapping
 * PostgreSQL claims before either actual compute worker is allowed to advance. */
public final class SchedulerParallelWorker {
    private SchedulerParallelWorker(){}
    public static void main(String[] args) throws Exception{
        UUID tenant=UUID.fromString(args[0]),peer=UUID.fromString(args[1]);
        LocalDate from=LocalDate.parse(args[2]);Path barrier=Path.of(args[3]);
        try(var ctx=new SpringApplicationBuilder(RmApplication.class).profiles("test")
            .web(WebApplicationType.SERVLET).run("--server.port=-1",
                "--rm.mvp.service-mode.enabled=true","--rm.currency.commerce-admission.enabled=true",
                "--rm.intelligence.scheduler.enabled=false")){
            var jdbc=ctx.getBean(JdbcTemplate.class);
            var service=ctx.getBean(AnalyticalJobService.class);
            var limits=new AnalyticalJobService.Limits(2,300,100,128);
            var scope=Map.of(tenant,from);
            UUID worker=UUID.randomUUID();
            var plan=service.planNight(tenant,from);
            assertEquals(AnalyticalJobRepository.PlanState.INSERTED,plan.state());
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(90);
            var first=awaitClaim(service,worker,scope,limits,deadline);
            assertEquals(plan.job(),first.job());
            assertEquals(plan.generation(),first.generation());
            Files.createFile(barrier.resolve(tenant+".claimed"));
            awaitFile(barrier.resolve(peer+".claimed"),deadline);
            assertEquals(2,jdbc.queryForObject("""
                SELECT count(DISTINCT cluster_slot) FROM crm.int_analytics_job_run
                WHERE tenant_id IN (?,?) AND status='RUNNING' AND cluster_slot BETWEEN 1 AND 2
                """,Integer.class,tenant,peer));
            Files.createFile(barrier.resolve(tenant+".checked"));
            awaitFile(barrier.resolve(peer+".checked"),deadline);
            long started=System.nanoTime();
            var claim=first;int steps=0;
            for(;;){
                assertEquals(plan.job(),claim.job());
                assertEquals(plan.generation(),claim.generation());
                var result=service.runNight(claim,limits);steps++;
                if(result==AnalyticalJobService.RunResult.COMPLETED)break;
                assertEquals(AnalyticalJobService.RunResult.YIELDED,result);
                claim=awaitClaim(service,worker,scope,limits,deadline);
            }
            System.out.println("RM_SCHEDULER_PARALLEL_NIGHT tenant="+tenant+" firstSlot="+first.slot()
                +" boundedSteps="+steps+" elapsedMs="+TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started));
        }
    }
    private static AnalyticalJobRepository.Claim awaitClaim(AnalyticalJobService service,UUID worker,
            Map<UUID,LocalDate> scope,AnalyticalJobService.Limits limits,long deadline) throws Exception{
        for(;;){
            if(System.nanoTime()>deadline)throw new AssertionError("parallel claim deadline exceeded");
            var c=service.claimNext(worker,scope,limits);
            if(c.isPresent())return c.get();
            Thread.sleep(100);
        }
    }
    private static void awaitFile(Path file,long deadline) throws Exception{
        while(!Files.exists(file)){
            if(System.nanoTime()>deadline)throw new AssertionError("parallel barrier deadline exceeded: "+file);
            Thread.sleep(25);
        }
    }
    static void runPair(UUID a,UUID b,LocalDate from) throws Exception{
        Path barrier=Files.createTempDirectory(Path.of("target"),"scheduler-parallel-barrier-").toAbsolutePath();
        Path logA=Files.createTempFile(Path.of("target"),"scheduler-parallel-a-",".log");
        Path logB=Files.createTempFile(Path.of("target"),"scheduler-parallel-b-",".log");
        Process first=null,second=null;
        try{
            first=start(a,b,from,barrier,logA);second=start(b,a,from,barrier,logB);
            assertTrue(first.waitFor(150,TimeUnit.SECONDS),"first worker timed out: "+logA);
            assertEquals(0,first.exitValue(),()->"first worker output: "+logA);
            assertTrue(second.waitFor(150,TimeUnit.SECONDS),"second worker timed out: "+logB);
            assertEquals(0,second.exitValue(),()->"second worker output: "+logB);
        }finally{
            if(first!=null&&first.isAlive())first.destroyForcibly().waitFor();
            if(second!=null&&second.isAlive())second.destroyForcibly().waitFor();
            for(UUID tenant:new UUID[]{a,b}){
                Files.deleteIfExists(barrier.resolve(tenant+".claimed"));
                Files.deleteIfExists(barrier.resolve(tenant+".checked"));
            }
            Files.deleteIfExists(barrier);
        }
    }
    private static Process start(UUID tenant,UUID peer,LocalDate from,Path barrier,Path log) throws Exception{
        return new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-Xmx384m","-cp",
            System.getProperty("surefire.test.class.path",System.getProperty("java.class.path")),SchedulerParallelWorker.class.getName(),
            tenant.toString(),peer.toString(),from.toString(),barrier.toString())
            .redirectErrorStream(true).redirectOutput(log.toFile()).start();
    }
}
