package kz.rm.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.Duration;
import java.util.function.Supplier;

/** Local read-only reference snapshots. No PII, authorization, DEKs or mutable
 * business state admitted by this policy. Runtime writers require a separate
 * invalidation protocol before being admitted. */
@Component
public final class LocalReferenceCacheFactory {
    private final Duration ttl;
    public LocalReferenceCacheFactory(@Value("${rm.cache.reference.ttl:24h}") Duration ttl){
        if(ttl==null||ttl.isZero()||ttl.isNegative()||ttl.compareTo(Duration.ofHours(24))>0)
            throw new IllegalArgumentException("Reference cache TTL must be positive and at most 24h");
        this.ttl=ttl;
    }
    public <T> Snapshot<T> snapshot(){
        return snapshot(Ticker.systemTicker());
    }
    public <T> Snapshot<T> snapshot(Ticker ticker){
        return new Snapshot<>(Caffeine.newBuilder().maximumSize(1).expireAfterWrite(ttl)
                .ticker(ticker).recordStats().build());
    }
    public static final class Snapshot<T> {
        private final Cache<String,T> cache;
        private Snapshot(Cache<String,T> cache){this.cache=cache;}
        public T get(Supplier<T> loader){
            if(TransactionSynchronizationManager.isActualTransactionActive()
                ||TransactionSynchronizationManager.isSynchronizationActive())return loader.get();
            return cache.get("snapshot",ignored->java.util.Objects.requireNonNull(loader.get()));
        }
        public CacheStats stats(){return cache.stats();}
    }
}
