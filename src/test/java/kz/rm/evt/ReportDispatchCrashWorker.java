package kz.rm.evt;

import kz.rm.RmApplication;
import kz.rm.files.PublishedReportAccess;
import kz.rm.iam.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;

public final class ReportDispatchCrashWorker {
    private ReportDispatchCrashWorker() {}

    public static void main(String[] args) throws Exception {
        var tenant = UUID.fromString(args[1]);
        var event = UUID.fromString(args[2]);
        var operator = UUID.fromString(args[3]);
        var recipient = UUID.fromString(args[4]);
        try (var ctx = new SpringApplicationBuilder(RmApplication.class).profiles("test")
                 .web(WebApplicationType.SERVLET).run("--server.port=-1");
             var issuer = new JourneySignedActorFixture()) {
            var jdbc = ctx.getBean(JdbcTemplate.class);
            var actor = issuer.resolve(jdbc, ctx.getBean(UserAccountRepository.class), operator);
            var service = new ReportInAppDispatch(jdbc, ctx.getBean(TenantAuthorization.class),
                ctx.getBean(PublishedReportAccess.class), ctx.getBean(PlatformTransactionManager.class));
            service.deliver(actor, tenant, event, recipient, () -> {
                if (args[0].equals("before")) {
                    assertEquals(1, receipts(jdbc, tenant, event, recipient));
                    Runtime.getRuntime().halt(81);
                }
            }).orElseThrow();
            if (args[0].equals("after")) Runtime.getRuntime().halt(82);
            assertEquals("replay", args[0]);
        }
    }

    private static int receipts(JdbcTemplate jdbc, UUID tenant, UUID event, UUID recipient) {
        return jdbc.queryForObject("""
            SELECT count(*) FROM reporting.int_report_inapp WHERE tenant_id=? AND event_id=? AND recipient_id=?
            """, Integer.class, tenant, event, recipient);
    }

    private static void run(String mode, int expected, UUID tenant, UUID event, UUID operator, UUID recipient)
            throws Exception {
        var javaBinary = Path.of(System.getProperty("java.home"), "bin", "java");
        var log = java.nio.file.Files.createTempFile(Path.of("target"), "report-dispatch-"+mode+"-", ".log");
        Process child = new ProcessBuilder(javaBinary.toString(), "-Xmx384m", "-cp",
            System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
            ReportDispatchCrashWorker.class.getName(),mode,tenant.toString(),event.toString(),
            operator.toString(),recipient.toString()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(child.waitFor(90, TimeUnit.SECONDS), mode+" timed out");
            assertEquals(expected, child.exitValue(), () -> mode+" child output: "+log);
        } finally { if (child.isAlive()) child.destroyForcibly().waitFor(); }
    }

    public static void qualify(JdbcTemplate jdbc, UUID tenant, UUID event, UUID operator, UUID recipient)
            throws Exception {
        run("before",81, tenant,event,operator,recipient);
        assertEquals(0, receipts(jdbc,tenant,event,recipient));
        run("after",82, tenant,event,operator,recipient);
        var delivered = jdbc.queryForObject("""
            SELECT delivered_at FROM reporting.int_report_inapp WHERE tenant_id=? AND event_id=? AND recipient_id=?
            """, java.time.OffsetDateTime.class,tenant,event,recipient);
        run("replay",0, tenant,event,operator,recipient);
        assertEquals(1, receipts(jdbc,tenant,event,recipient));
        assertEquals(delivered,jdbc.queryForObject("""
            SELECT delivered_at FROM reporting.int_report_inapp WHERE tenant_id=? AND event_id=? AND recipient_id=?
            """, java.time.OffsetDateTime.class,tenant,event,recipient));
        assertThrows(DataAccessException.class, () -> jdbc.update("""
            DELETE FROM reporting.int_report_inapp WHERE tenant_id=? AND event_id=? AND recipient_id=?
            """,tenant,event,recipient));
        assertThrows(DataAccessException.class, () -> jdbc.update("""
            UPDATE reporting.int_report_dispatch SET membership_version=membership_version+1
            WHERE tenant_id=? AND event_id=? AND recipient_id=?
            """,tenant,event,recipient));
    }

    public static void concurrentFirstDelivery(JdbcTemplate jdbc, ReportInAppDispatch service,
            VerifiedActor actor, UUID tenant, UUID event) throws Exception {
        var recipient = actor.userId();
        assertTrue(service.approve(actor,tenant,event,recipient));
        try (var pool = Executors.newFixedThreadPool(2)) {
            var barrier = new CyclicBarrier(2);
            Callable<ReportInAppDispatch.Notification> deliver = () -> {
                barrier.await(10,TimeUnit.SECONDS);
                return service.deliver(actor,tenant,event,recipient).orElseThrow();
            };
            var first = pool.submit(deliver);
            var second = pool.submit(deliver);
            assertEquals(first.get(25,TimeUnit.SECONDS),second.get(25,TimeUnit.SECONDS));
            assertEquals(1,receipts(jdbc,tenant,event,recipient));
        }
    }

    public static void checkOffboardRace(JdbcTemplate jdbc, PlatformTransactionManager manager,
            ReportInAppDispatch service, VerifiedActor actor, UUID tenant, UUID event, UUID recipient, Runnable offboard) throws Exception {
        try (var pool = Executors.newSingleThreadExecutor()) {
            var result = new TransactionTemplate(manager).execute(tx -> {
                int pid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                offboard.run();
                var future = pool.submit(() -> service.deliver(actor,tenant,event,recipient));
                var deadline = System.nanoTime()+Duration.ofSeconds(8).toNanos();
                while (!Boolean.TRUE.equals(jdbc.queryForObject("""
                        SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE ?=ANY(pg_blocking_pids(pid)))
                        """,Boolean.class,pid))) {
                    if (System.nanoTime()>=deadline || future.isDone()) fail("Delivery did not wait on lifecycle fence");
                    java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
                }
                return future;
            });
            var denied = assertThrows(ExecutionException.class, () -> result.get(10,TimeUnit.SECONDS));
            assertInstanceOf(SecurityException.class, denied.getCause());
            assertEquals(1, receipts(jdbc,tenant,event,recipient));
        }
    }
}
