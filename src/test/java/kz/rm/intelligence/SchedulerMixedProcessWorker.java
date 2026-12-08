package kz.rm.intelligence;

import kz.rm.RmApplication;
import kz.rm.iam.JourneySignedActorFixture;
import kz.rm.iam.UserAccountRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** Two separate JVMs, common mixed queue. A barrier proves actual NIGHT and
 * INTRADAY claims coexist before release; remaining work is dynamically shared. */
public final class SchedulerMixedProcessWorker {
    private SchedulerMixedProcessWorker(){}
    public static void main(String[] args) throws Exception{
        int index=Integer.parseInt(args[0]);
        UUID a=UUID.fromString(args[1]),b=UUID.fromString(args[2]),c=UUID.fromString(args[4]),
            ca=UUID.fromString(args[5]),d=UUID.fromString(args[6]),da=UUID.fromString(args[7]);
        LocalDate from=LocalDate.parse(args[3]),day=LocalDate.parse(args[8]);
        Path barrier=Path.of(args[9]);
        try(var ctx=new SpringApplicationBuilder(RmApplication.class).profiles("test")
            .web(WebApplicationType.SERVLET).run("--server.port=-1","--rm.mvp.service-mode.enabled=true",
                "--rm.currency.commerce-admission.enabled=true","--rm.intelligence.scheduler.enabled=false");
            var issuer=new JourneySignedActorFixture()){
            var jdbc=ctx.getBean(JdbcTemplate.class);
            var users=ctx.getBean(UserAccountRepository.class);
            var service=ctx.getBean(AnalyticalJobService.class);
            var store=ctx.getBean(IntradayResultStore.class);
            var pilot=Map.of(a,from,b,from);
            var scopes=Map.of(c,new IntradayResultStore.Scope(c,ca,1,day,7),d,new IntradayResultStore.Scope(d,da,1,day,7));
            var actors=Map.of(c,issuer.resolveService(jdbc,users,ca,JourneySignedActorFixture.ServiceToken.VALID),
                d,issuer.resolveService(jdbc,users,da,JourneySignedActorFixture.ServiceToken.VALID));
            var limits=new AnalyticalJobService.Limits(2,300,1,2);
            UUID worker=UUID.randomUUID();
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(180);
            Optional<AnalyticalJobRepository.Claim> next;
            do{
                checkDeadline(deadline);
                next=index==0?service.claimNext(worker,pilot,limits):service.claimNext(worker,Map.of(),scopes.keySet(),limits);
                if(next.isEmpty())Thread.sleep(100);
            }while(next.isEmpty());
            assertEquals(index==0?"NIGHT":"INTRADAY",next.orElseThrow().type());
            Files.createFile(barrier.resolve(index+".claimed"));await(barrier.resolve((1-index)+".claimed"),deadline);
            assertEquals(2,jdbc.queryForObject("""
                SELECT count(DISTINCT cluster_slot) FROM crm.int_analytics_job_run
                WHERE tenant_id IN (?,?,?,?) AND status='RUNNING' AND cluster_slot BETWEEN 1 AND 2
                """,Integer.class,a,b,c,d));
            assertEquals(2,jdbc.queryForObject("""
                SELECT count(DISTINCT job_type) FROM crm.int_analytics_job_run WHERE tenant_id IN (?,?,?,?) AND status='RUNNING'
                """,Integer.class,a,b,c,d));
            Files.createFile(barrier.resolve(index+".checked"));await(barrier.resolve((1-index)+".checked"),deadline);
            var samples=new ArrayList<Long>();int night=0,intraday=0,yields=0,completed=0;
            long started=System.nanoTime();
            for(;;){
                checkDeadline(deadline);
                if(next.isPresent()){
                    var claim=next.orElseThrow();
                    assertTrue(claim.slot()>=1&&claim.slot()<=2);
                    long begin=System.nanoTime();
                    AnalyticalJobService.RunResult result;
                    if(claim.type().equals("NIGHT")){
                        assertTrue(pilot.containsKey(claim.tenant()));night++;
                        result=service.runNight(claim,limits);
                    }else{
                        assertEquals("INTRADAY",claim.type());assertTrue(scopes.containsKey(claim.tenant()));intraday++;
                        result=store.execute(claim,scopes.get(claim.tenant()),actors.get(claim.tenant()));
                    }
                    samples.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-begin));
                    assertTrue(result==AnalyticalJobService.RunResult.COMPLETED||result==AnalyticalJobService.RunResult.YIELDED,
                        "unexpected mixed result "+result);
                    if(result==AnalyticalJobService.RunResult.COMPLETED)completed++;else yields++;
                }
                if(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.int_analytics_job_run WHERE tenant_id IN (?,?,?,?) AND status='COMPLETED'
                    """,Integer.class,a,b,c,d)==4)break;
                next=service.claimNext(worker,pilot,scopes.keySet(),limits);
                if(next.isEmpty())Thread.sleep(100);
            }
            samples.sort(Long::compareTo);
            assertFalse(samples.isEmpty());
            System.out.println("RM_SCHEDULER_MIXED_JVM index="+index+" night="+night+" intraday="+intraday
                +" yields="+yields+" completed="+completed+" samples="+samples.size()
                +" p95Ms="+samples.get((int)Math.ceil(samples.size()*0.95)-1)+" maxMs="+samples.getLast()
                +" elapsedMs="+TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started));
        }
    }
    private static void checkDeadline(long deadline){if(System.nanoTime()>deadline)throw new AssertionError("mixed JVM deadline");}
    private static void await(Path p,long deadline) throws Exception{
        while(!Files.exists(p)){checkDeadline(deadline);Thread.sleep(25);}
    }
    static void runPair(UUID a,UUID b,LocalDate from,UUID c,UUID ca,UUID d,UUID da,LocalDate day) throws Exception{
        Path barrier=Files.createTempDirectory(Path.of("target"),"scheduler-mixed-barrier-").toAbsolutePath();
        Path logA=Files.createTempFile(Path.of("target"),"scheduler-parallel-mixed-a-",".log"),
            logB=Files.createTempFile(Path.of("target"),"scheduler-parallel-mixed-b-",".log");
        Process first=null,second=null;
        try{
            first=start(0,a,b,from,c,ca,d,da,day,barrier,logA);
            second=start(1,a,b,from,c,ca,d,da,day,barrier,logB);
            assertTrue(first.waitFor(240,TimeUnit.SECONDS),"mixed JVM 0 timeout: "+logA);
            assertEquals(0,first.exitValue(),()->"mixed JVM 0 log: "+logA);
            assertTrue(second.waitFor(240,TimeUnit.SECONDS),"mixed JVM 1 timeout: "+logB);
            assertEquals(0,second.exitValue(),()->"mixed JVM 1 log: "+logB);
        }finally{
            if(first!=null&&first.isAlive())first.destroyForcibly().waitFor();
            if(second!=null&&second.isAlive())second.destroyForcibly().waitFor();
            for(int i=0;i<2;i++){Files.deleteIfExists(barrier.resolve(i+".claimed"));Files.deleteIfExists(barrier.resolve(i+".checked"));}
            Files.deleteIfExists(barrier);
        }
    }
    private static Process start(int index,UUID a,UUID b,LocalDate from,UUID c,UUID ca,UUID d,UUID da,LocalDate day,Path barrier,Path log) throws Exception{
        return new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-Xmx384m","-cp",
            System.getProperty("surefire.test.class.path",System.getProperty("java.class.path")),SchedulerMixedProcessWorker.class.getName(),
            Integer.toString(index),a.toString(),b.toString(),from.toString(),c.toString(),ca.toString(),d.toString(),da.toString(),day.toString(),barrier.toString())
            .redirectErrorStream(true).redirectOutput(log.toFile()).start();
    }
}
