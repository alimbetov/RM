package kz.rm.cache;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
class LocalDomainCachePostgresQualificationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource source;
    @Autowired PlatformTransactionManager manager;
    record Key(UUID tenant,long version){}
    @Test void realTransactionsRollbackCommitConcurrentLoadAndIndependentCaches()throws Exception{
        try(var c=source.getConnection()){
            boolean pg="PostgreSQL".equals(c.getMetaData().getDatabaseProductName());
            if(Boolean.getBoolean("rm.perf.r6.required")){
                assertThat(pg).isTrue();
                assertThat(c.getMetaData().getDatabaseMajorVersion()).isEqualTo(17);
            }else Assumptions.assumeTrue(pg);
        }
        // Real committed rows, isolated fixture; never mutate production metadata.
        String table="public.rm_perf_cache_"+UUID.randomUUID().toString().replace("-","");
        jdbc.execute("CREATE TABLE "+table+" (tenant_id uuid NOT NULL,version bigint NOT NULL,label varchar(64) NOT NULL,PRIMARY KEY(tenant_id,version))");
        try{
            UUID a=UUID.randomUUID(),b=UUID.randomUUID();
            Key a1=new Key(a,1),b1=new Key(b,1),a2=new Key(a,2);
            jdbc.update("INSERT INTO "+table+" VALUES (?,1,'A'),(?,1,'B')",a,b);
            var ticker=new AtomicLong();
            var factory=new LocalDomainCacheFactory(Duration.ofSeconds(1),16);
            var local=factory.<Key,String>metadata(ticker::get);
            var peer=factory.<Key,String>metadata(ticker::get);
            java.util.function.Function<Key,String> read=k->jdbc.query("SELECT label FROM "+table+" WHERE tenant_id=? AND version=?",
                rs->rs.next()?rs.getString(1):null,k.tenant(),k.version());
            assertThat(local.get(a1,()->read.apply(a1))).isEqualTo("A");
            assertThat(local.get(b1,()->read.apply(b1))).isEqualTo("B");
            assertThat(peer.get(a1,()->read.apply(a1))).isEqualTo("A");
            var tx=new TransactionTemplate(manager);
            tx.executeWithoutResult(status->{
                jdbc.update("UPDATE "+table+" SET label='rollback' WHERE tenant_id=? AND version=1",a);
                assertThat(local.get(a1,()->read.apply(a1))).isEqualTo("rollback");
                local.invalidateAfterCommit();
                status.setRollbackOnly();
            });
            assertThat(local.get(a1,()->read.apply(a1))).isEqualTo("A");
            assertThat(local.statistics().invalidations()).isZero();
            tx.executeWithoutResult(status->{
                jdbc.update("UPDATE "+table+" SET label='committed' WHERE tenant_id=? AND version=1",a);
                local.invalidateAfterCommit();
            });
            assertThat(local.get(a1,()->read.apply(a1))).isEqualTo("committed");
            assertThat(local.statistics().invalidations()).isEqualTo(1);
            // Independent cache instance deliberately does not receive local callbacks.
            assertThat(peer.get(a1,()->read.apply(a1))).isEqualTo("A");
            ticker.addAndGet(Duration.ofSeconds(2).toNanos());
            assertThat(peer.get(a1,()->read.apply(a1))).isEqualTo("committed");
            // Immutable revision strategy: a fresh committed version key works
            // immediately, even when another process retained the old version.
            assertThat(peer.get(a2,()->read.apply(a2))).isNull();
            tx.executeWithoutResult(status->{
                jdbc.update("INSERT INTO "+table+" VALUES (?,2,'revision2')",a);
                assertThat(local.get(a2,()->read.apply(a2))).isEqualTo("revision2");
                status.setRollbackOnly();
            });
            assertThat(peer.get(a2,()->read.apply(a2))).isNull();
            jdbc.update("INSERT INTO "+table+" VALUES (?,2,'revision2')",a);
            assertThat(peer.get(a2,()->read.apply(a2))).isEqualTo("revision2");
            assertThat(peer.get(b1,()->read.apply(b1))).isEqualTo("B");

            // A real committed read paused before cache publication; another
            // transaction commits and advances the local epoch.
            var loaded=new CountDownLatch(1);var release=new CountDownLatch(1);
            var calls=new java.util.concurrent.atomic.AtomicInteger();
            var race=factory.<Key,String>metadata(ticker::get);
            try(var pool=Executors.newFixedThreadPool(8)){
                var pending=pool.submit(()->race.get(a1,()->{
                    String value=read.apply(a1);
                    if(calls.incrementAndGet()==1){
                        loaded.countDown();
                        try{if(!release.await(10,TimeUnit.SECONDS))throw new AssertionError("release timeout");}
                        catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
                    }
                    return value;
                }));
                try{
                    assertThat(loaded.await(10,TimeUnit.SECONDS)).isTrue();
                    tx.executeWithoutResult(status->{
                        jdbc.update("UPDATE "+table+" SET label='fresh' WHERE tenant_id=? AND version=1",a);
                        race.invalidateAfterCommit();
                    });
                    assertThat(race.get(a1,()->read.apply(a1))).isEqualTo("fresh");
                }finally{release.countDown();}
                assertThat(pending.get(10,TimeUnit.SECONDS)).isEqualTo("fresh");
                var cold=factory.<Key,String>metadata(ticker::get);
                var loads=new java.util.concurrent.atomic.AtomicInteger();
                var results=new java.util.ArrayList<Future<String>>();
                for(int i=0;i<8;i++)results.add(pool.submit(()->cold.get(b1,()->{loads.incrementAndGet();return read.apply(b1);})));
                for(var result:results)assertThat(result.get(10,TimeUnit.SECONDS)).isEqualTo("B");
                assertThat(loads.get()).isEqualTo(1);
            }
            System.out.println("PERF-R6 PostgreSQL commit=true rollback=true ttl=true tenant=true revision=true independentCaches=true inFlight=true singleLoad=true");
        }finally{jdbc.execute("DROP TABLE "+table);}
    }
}
