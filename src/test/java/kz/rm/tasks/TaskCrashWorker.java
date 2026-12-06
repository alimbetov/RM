package kz.rm.tasks;

import kz.rm.RmApplication;
import kz.rm.iam.JourneySignedActorFixture;
import kz.rm.iam.UserAccountRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** Test-only independent process. Real TaskService and PostgreSQL transaction;
 * crash callbacks are installed only by this worker, not production switches. */
public final class TaskCrashWorker {
    private TaskCrashWorker(){}
    public static void main(String[] args) throws Exception {
        String mode=args[0];
        boolean crm=mode.startsWith("crm-");
        String boundary=crm?mode.substring(4):mode;
        assertTrue(Set.of("before","after","retry").contains(boundary));
        UUID tenant=UUID.fromString(args[1]),task=UUID.fromString(args[2]),manager=UUID.fromString(args[3]);
        Instant due=Instant.parse(args[4]);String key=args[5];
        try(var ctx=new SpringApplicationBuilder(RmApplication.class).profiles("test")
            .web(WebApplicationType.SERVLET).run("--server.port=-1",
                "--rm.tasks.timing-projection.writer-enabled=true","--rm.tasks.timing-projection.incremental-enabled=true",
                "--rm.intelligence.scheduler.enabled=false");
            var issuer=new JourneySignedActorFixture()){
            try(var connection=ctx.getBean(DataSource.class).getConnection()){
                assertEquals("PostgreSQL",connection.getMetaData().getDatabaseProductName());
            }
            var jdbc=ctx.getBean(JdbcTemplate.class);
            var actor=issuer.resolve(jdbc,ctx.getBean(UserAccountRepository.class),manager);
            var service=ctx.getBean(TaskService.class);
            var tx=new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));
            tx.executeWithoutResult(status->{
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                TaskService.Task result;
                if(crm){
                    UUID source=UUID.fromString(args[6]);
                    var interactions=ctx.getBean(kz.rm.crm.CrmInteractionService.class);
                    var interaction=interactions.get(actor,tenant,source);
                    if(interaction.status()==kz.rm.crm.CrmInteractionService.Status.OPEN)
                        interactions.cancel(actor,tenant,source,0);
                    result=ctx.getBean(TaskCrmReconciliationService.class)
                        .reconcileCancelled(actor,tenant,source,task,0,key);
                    assertEquals(TaskState.CANCELLED,result.state());
                    assertEquals("CANCELLED",jdbc.queryForObject(
                        "SELECT status FROM crm.customer_interaction WHERE tenant_id=? AND id=?",String.class,tenant,source));
                    assertEquals(2,jdbc.queryForObject(
                        "SELECT count(*) FROM crm.customer_interaction_event WHERE tenant_id=? AND interaction_id=?",Integer.class,tenant,source).intValue());
                }else result=service.reschedule(actor,tenant,task,due,0,key);
                assertEquals(1L,result.version());assertEquals(due,result.dueAt());
                assertEquals(1L,jdbc.queryForObject("SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?",
                    Long.class,tenant,task).longValue());
                assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",
                    Integer.class,tenant,task).intValue());
                assertEquals(1,jdbc.queryForObject("""
                    SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=? AND actor_user_id=?
                    AND request_key=? AND action_code=? AND new_version=1
                    """,Integer.class,tenant,task,manager,key,crm?"CANCELLED":"DUE_DATE_CHANGED").intValue());
                assertEquals(1L,jdbc.queryForObject("""
                    SELECT source_version FROM crm.task_timing_projection WHERE tenant_id=? AND task_id=? AND generation=1
                    """,Long.class,tenant,task).longValue());
                if(!boundary.equals("retry"))TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                    @Override public void beforeCommit(boolean readOnly){
                        if(boundary.equals("before"))halt(mode,91);
                    }
                    @Override public void afterCommit(){
                        if(boundary.equals("after"))halt(mode,92);
                    }
                });
            });
            if(!boundary.equals("retry"))throw new AssertionError("Crash boundary not reached");
            System.out.println("TASK_CRASH_BOUNDARY "+mode+" 0");
        }
    }
    private static void halt(String mode,int code){
        System.out.println("TASK_CRASH_BOUNDARY "+mode+" "+code);
        System.out.flush();
        Runtime.getRuntime().halt(code);
    }
    static void run(String mode,int expected,UUID tenant,UUID task,UUID manager,Instant due,String key) throws Exception {
        run(mode,expected,tenant,task,manager,due,key,null);
    }
    static void run(String mode,int expected,UUID tenant,UUID task,UUID manager,Instant due,String key,UUID source) throws Exception {
        Path dir=Files.createDirectories(Path.of("target","task-crash-evidence"));
        Path log=Files.createTempFile(dir,mode+"-",".log");
        var command=new java.util.ArrayList<>(java.util.List.of(Path.of(System.getProperty("java.home"),"bin","java").toString(),
            "-Xmx384m","-cp",System.getProperty("surefire.test.class.path",System.getProperty("java.class.path")),
            TaskCrashWorker.class.getName(),mode,tenant.toString(),task.toString(),manager.toString(),due.toString(),key));
        if(source!=null)command.add(source.toString());
        Process child=new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try{
            assertTrue(child.waitFor(150,TimeUnit.SECONDS),"Task crash worker timed out: "+log);
            assertEquals(expected,child.exitValue(),()->"Task child output: "+log);
            assertTrue(Files.readString(log).contains("TASK_CRASH_BOUNDARY "+mode+" "+expected),
                "Missing child boundary marker: "+log);
        }finally{if(child.isAlive())child.destroyForcibly().waitFor();}
    }
}
