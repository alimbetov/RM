package kz.rm.testing;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.*;
import java.util.function.Supplier;

/** Test-only ordered transaction pair. Proves the exact PostgreSQL blocker edge,
 * not merely that a second worker started or failed to finish in time. */
public final class PgOrderedRace {
    private PgOrderedRace() {}
    public record Result<A,B>(A first,B second,Throwable secondFailure) {}

    public static <A,B> Result<A,B> run(JdbcTemplate jdbc,PlatformTransactionManager manager,
            Supplier<A> first,Supplier<B> second) throws Exception {
        var tx=new TransactionTemplate(manager);
        var holder=new CompletableFuture<Integer>();
        var waiter=new CompletableFuture<Integer>();
        var ready=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->tx.execute(status->{
                holder.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                A result=first.get();
                ready.countDown();
                try {
                    if(!release.await(25,TimeUnit.SECONDS))
                        throw new AssertionError("First transaction release timeout");
                } catch(InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
                return result;
            }));
            try {
                if(!ready.await(10,TimeUnit.SECONDS))
                    throw new AssertionError("First transaction never admitted");
                var b=pool.submit(()->tx.execute(status->{
                    waiter.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    return second.get();
                }));
                int holding=holder.get(5,TimeUnit.SECONDS);
                int waiting=waiter.get(5,TimeUnit.SECONDS);
                if(holding==waiting)throw new AssertionError("Expected separate database sessions");
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
                boolean blocked=false;
                while(System.nanoTime()<deadline) {
                    blocked=Boolean.TRUE.equals(jdbc.queryForObject(
                            "SELECT ? = ANY(pg_blocking_pids(?))",Boolean.class,holding,waiting));
                    if(blocked)break;
                    if(b.isDone())throw new AssertionError("Second transaction finished before observed lock edge");
                    Thread.sleep(25);
                }
                if(!blocked)throw new AssertionError("Missing PostgreSQL blocker edge: "+holding+" -> "+waiting);
                release.countDown();
                A firstResult=a.get(20,TimeUnit.SECONDS);
                try {
                    return new Result<>(firstResult,b.get(20,TimeUnit.SECONDS),null);
                } catch(ExecutionException ex) {
                    return new Result<>(firstResult,null,ex.getCause());
                }
            } finally {
                release.countDown();
            }
        }
    }
}
