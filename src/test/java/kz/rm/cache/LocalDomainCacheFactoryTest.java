package kz.rm.cache;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.*;

class LocalDomainCacheFactoryTest {
    @Test void boundedExpiryFailureAndNullAreNotCached(){
        var time=new AtomicLong();
        var cache=new LocalDomainCacheFactory(Duration.ofSeconds(1),2).<String,String>metadata(time::get);
        assertThat(cache.get("a",()->"first")).isEqualTo("first");
        assertThat(cache.get("a",()->"second")).isEqualTo("first");
        time.addAndGet(Duration.ofSeconds(2).toNanos());
        assertThat(cache.get("a",()->"second")).isEqualTo("second");
        assertThat(cache.get("missing",()->null)).isNull();
        assertThat(cache.get("missing",()->"exists")).isEqualTo("exists");
        assertThatThrownBy(()->cache.get("failure",()->{throw new IllegalStateException("load");}))
            .hasMessage("load");
        assertThat(cache.get("failure",()->"retry")).isEqualTo("retry");
        assertThat(cache.statistics().estimatedEntries()).isLessThanOrEqualTo(2);
        assertThatThrownBy(()->cache.invalidateAfterCommit()).isInstanceOf(IllegalStateException.class);
    }
    @Test void rollbackBypassAndCommitInvalidation(){
        var cache=new LocalDomainCacheFactory(Duration.ofSeconds(60),10).<String,String>metadata();
        assertThat(cache.get("key",()->"old")).isEqualTo("old");
        simulate(cache,false);
        assertThat(cache.get("key",()->"new")).isEqualTo("old");
        simulate(cache,true);
        assertThat(cache.get("key",()->"new")).isEqualTo("new");
        assertThat(cache.statistics().invalidations()).isEqualTo(1);
        assertThat(cache.statistics().transactionBypasses()).isEqualTo(2);
    }
    private static void simulate(LocalDomainCacheFactory.Metadata<String,String> cache,boolean commit){
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try{
            assertThat(cache.get("key",()->"uncommitted")).isEqualTo("uncommitted");
            cache.invalidateAfterCommit();
            if(commit)TransactionSynchronizationManager.getSynchronizations().forEach(s->s.afterCommit());
        }finally{
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }
    @Test void concurrentColdLoadAndInFlightInvalidation()throws Exception{
        var cache=new LocalDomainCacheFactory(Duration.ofSeconds(60),10).<String,String>metadata();
        var loads=new AtomicInteger();
        var started=new CountDownLatch(1);var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(8)){
            var futures=new java.util.ArrayList<Future<String>>();
            for(int i=0;i<8;i++)futures.add(pool.submit(()->cache.get("cold",()->{
                loads.incrementAndGet();return "value";
            })));
            for(var f:futures)assertThat(f.get(10,TimeUnit.SECONDS)).isEqualTo("value");
            assertThat(loads.get()).isEqualTo(1);
            var calls=new AtomicInteger();
            var old=pool.submit(()->cache.get("race",()->{
                if(calls.incrementAndGet()==1){
                    started.countDown();
                    try{if(!release.await(10,TimeUnit.SECONDS))throw new AssertionError("release timeout");}
                    catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
                    return "old";
                }
                return "new";
            }));
            try{
                assertThat(started.await(10,TimeUnit.SECONDS)).isTrue();
                simulate(cache,true);
                assertThat(cache.get("race",()->"new")).isEqualTo("new");
            }finally{release.countDown();}
            assertThat(old.get(10,TimeUnit.SECONDS)).isEqualTo("new");
            assertThat(cache.get("race",()->"wrong")).isEqualTo("new");
        }
    }
}
