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
    @Autowired org.springframework.core.env.Environment environment;

    @Test void independentJvmVersionKeysAndCacheModes()throws Exception{
        try(var c=source.getConnection()){
            boolean pg="PostgreSQL".equals(c.getMetaData().getDatabaseProductName());
            if(Boolean.getBoolean("rm.perf.r6.required"))assertThat(pg).isTrue();
            else Assumptions.assumeTrue(pg);
        }
        String table="public.rm_perf_cache_"+UUID.randomUUID().toString().replace("-","");
        jdbc.execute("CREATE TABLE "+table+" (tenant_id uuid NOT NULL,version bigint NOT NULL,label varchar(64) NOT NULL,PRIMARY KEY(tenant_id,version))");
        Process child=null;
        try(var pool=Executors.newSingleThreadExecutor()){
            UUID a=UUID.randomUUID(),b=UUID.randomUUID();
            jdbc.update("INSERT INTO "+table+" VALUES (?,1,'A'),(?,1,'B')",a,b);
            String cp=System.getProperty("surefire.test.class.path");
            assertThat(cp).isNotBlank();
            var builder=new ProcessBuilder(java.nio.file.Path.of(System.getProperty("java.home"),"bin","java").toString(),
                "-cp",cp,"kz.rm.cache.PerfCachePeer",table).redirectError(ProcessBuilder.Redirect.INHERIT);
            builder.environment().put("PERF_DB_URL",environment.getRequiredProperty("spring.datasource.url"));
            builder.environment().put("PERF_DB_USER",environment.getRequiredProperty("spring.datasource.username"));
            builder.environment().put("PERF_DB_PASSWORD",environment.getRequiredProperty("spring.datasource.password"));
            child=builder.start();
            try(var in=new java.io.BufferedReader(new java.io.InputStreamReader(child.getInputStream()));
                var out=new java.io.PrintWriter(child.getOutputStream(),true)){
                String ready=pool.submit(in::readLine).get(20,TimeUnit.SECONDS);
                assertThat(ready).startsWith("READY ");
                assertThat(Long.parseLong(ready.substring(6))).isNotEqualTo(ProcessHandle.current().pid());
                assertThat(peer(pool,in,out,a+" 1")).isEqualTo("A");
                assertThat(peer(pool,in,out,b+" 1")).isEqualTo("B");
                assertThat(peer(pool,in,out,a+" 2")).isEqualTo("MISSING");
                var tx=new TransactionTemplate(manager);
                tx.executeWithoutResult(s->{
                    jdbc.update("INSERT INTO "+table+" VALUES (?,2,'rolledback')",a);
                    s.setRollbackOnly();
                });
                assertThat(peer(pool,in,out,a+" 2")).isEqualTo("MISSING");
                jdbc.update("INSERT INTO "+table+" VALUES (?,2,'revision2')",a);
                assertThat(peer(pool,in,out,a+" 2")).isEqualTo("revision2");
                assertThat(peer(pool,in,out,a+" 1")).isEqualTo("A");
                jdbc.update("UPDATE "+table+" SET label='changed' WHERE tenant_id=? AND version=1",a);
                assertThat(peer(pool,in,out,a+" 1")).isEqualTo("A");
                assertThat(peer(pool,in,out,"EXPIRE")).isEqualTo("OK");
                assertThat(peer(pool,in,out,a+" 1")).isEqualTo("changed");
                out.println("STOP");
                assertThat(child.waitFor(10,TimeUnit.SECONDS)).isTrue();
                assertThat(child.exitValue()).isZero();
            }finally{if(child.isAlive())child.destroyForcibly();}
            // Same database lookup, same expected result, separate cold/warm/disabled modes.
            var clock=new AtomicLong();
            var cache=new LocalDomainCacheFactory(Duration.ofSeconds(1),16).<Key,String>metadata(clock::get);
            Key key=new Key(a,2);
            var loads=new java.util.concurrent.atomic.AtomicInteger();
            java.util.function.Supplier<String> load=()->{
                loads.incrementAndGet();
                return jdbc.queryForObject("SELECT label FROM "+table+" WHERE tenant_id=? AND version=?",String.class,a,2L);
            };
            for(String mode:new String[]{"cold","warm","disabled"}){
                cache.get(key,load);
                loads.set(0);
                var samples=new java.util.ArrayList<Long>();
                for(int i=0;i<35;i++){
                    if(mode.equals("cold"))clock.addAndGet(Duration.ofSeconds(2).toNanos());
                    long before=System.nanoTime();
                    assertThat(mode.equals("disabled")?load.get():cache.get(key,load)).isEqualTo("revision2");
                    if(i>=5)samples.add(System.nanoTime()-before);
                }
                samples.sort(Long::compareTo);
                assertThat(loads.get()).isEqualTo(mode.equals("warm")?0:35);
                System.out.printf(java.util.Locale.ROOT,"PERF-R6-MODE mode=%s loads=%d p50Ms=%.3f p95Ms=%.3f%n",
                    mode,loads.get(),samples.get(14)/1e6,samples.get(28)/1e6);
            }
            for(int i=0;i<100;i++){
                tx.executeWithoutResult(s->cache.invalidateAfterCommit());
                cache.get(key,load);
            }
            assertThat(cache.statistics().estimatedEntries()).isEqualTo(1);
            System.out.println("PERF-R6-FINAL independentJvm=true revision=true rollback=true ttl=true generationCleanup=true");
        }finally{
            if(child!=null&&child.isAlive())child.destroyForcibly();
            jdbc.execute("DROP TABLE "+table);
        }
    }
    private static String peer(ExecutorService pool,java.io.BufferedReader in,java.io.PrintWriter out,String command)throws Exception{
        out.println(command);
        return pool.submit(in::readLine).get(10,TimeUnit.SECONDS);
    }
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
