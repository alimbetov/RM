package kz.rm.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/** Process-local, non-authoritative metadata only. No credentials, PII,
 * permissions, balances, reservations, current policy or cryptographic keys.
 * A committed writer on another process is not covered by local invalidation.
 * No runtime mutable domain is admitted by this infrastructure alone. */
@Component
public final class LocalDomainCacheFactory {
    private final Duration ttl;
    private final int maximumEntries;
    public LocalDomainCacheFactory(
            @Value("${rm.cache.metadata.ttl:60s}") Duration ttl,
            @Value("${rm.cache.metadata.maximum-entries:1024}") int maximumEntries){
        if(ttl==null||ttl.isNegative()||ttl.isZero()||ttl.compareTo(Duration.ofMinutes(1))>0
            ||maximumEntries<1||maximumEntries>4096)
            throw new IllegalArgumentException("Invalid local metadata cache budget");
        this.ttl=ttl;this.maximumEntries=maximumEntries;
    }

    public <K,V> Metadata<K,V> metadata(){
        return metadata(Ticker.systemTicker());
    }
    <K,V> Metadata<K,V> metadata(Ticker ticker){
        return new Metadata<>(Caffeine.newBuilder().maximumSize(maximumEntries)
            .expireAfterWrite(ttl).ticker(ticker).recordStats().build());
    }

    public record Statistics(long estimatedEntries,CacheStats caffeine,long transactionBypasses,long invalidations){}

    public static final class Metadata<K,V> {
        // A generation fence prevents a load already in progress during
        // invalidation from becoming visible to a later reader.
        private record Key<K>(long generation,K value){}
        private final Cache<Key<K>,V> cache;
        private final AtomicLong generation=new AtomicLong();
        private final AtomicLong bypasses=new AtomicLong();
        private final AtomicLong invalidations=new AtomicLong();
        private Metadata(Cache<Key<K>,V> cache){this.cache=cache;}

        public V get(K key,Supplier<V> committedLoader){
            Objects.requireNonNull(key);Objects.requireNonNull(committedLoader);
            if(TransactionSynchronizationManager.isActualTransactionActive()
                ||TransactionSynchronizationManager.isSynchronizationActive()){
                bypasses.incrementAndGet();
                return committedLoader.get();
            }
            // Null (not found) and failures are not cached. Bounded retries avoid
            // starvation under a stream of invalidations.
            for(int attempt=0;attempt<3;attempt++){
                long epoch=generation.get();
                var fenced=new Key<>(epoch,key);
                V value=cache.get(fenced,ignored->committedLoader.get());
                if(generation.get()==epoch)return value;
                cache.invalidate(fenced);
            }
            return committedLoader.get();
        }

        /** Intentionally coarse per-cache invalidation: no unbounded per-key
         * epoch map and no stale in-flight repopulation of the new generation. */
        public void invalidateAfterCommit(){
            if(!TransactionSynchronizationManager.isActualTransactionActive()
                ||!TransactionSynchronizationManager.isSynchronizationActive())
                throw new IllegalStateException("Cache invalidation requires synchronized transaction");
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                @Override public void afterCommit(){invalidateCommitted();}
            });
        }
        private void invalidateCommitted(){
            generation.incrementAndGet();
            // Old entries are unreachable and bounded by TTL/maximumSize.
            // Avoid invalidateAll racing with fresh-generation loaders.
            invalidations.incrementAndGet();
        }
        public Statistics statistics(){
            long epoch=generation.get();
            cache.asMap().keySet().removeIf(key->key.generation()<epoch);
            cache.cleanUp();
            return new Statistics(cache.estimatedSize(),cache.stats(),bypasses.get(),invalidations.get());
        }
    }
}
