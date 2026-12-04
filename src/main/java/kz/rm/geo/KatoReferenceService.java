package kz.rm.geo;

import kz.rm.validation.RmValidationRules;
import kz.rm.validation.SafeTextValidator;
import org.springframework.stereotype.Service;
import kz.rm.cache.LocalReferenceCacheFactory;
import com.github.benmanes.caffeine.cache.Ticker;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.Duration;
import java.util.*;

/** System reference read model. Only approved administrative chains are selectable.
 * Legacy entries remain stored for existing references, not offered for new placement.
 */
@Service
public class KatoReferenceService {
    private final KatoTerritoryRepository repo;
    private final LocalReferenceCacheFactory.Snapshot<List<Territory>> cache;
    private volatile Lookup lookup;
    private record Lookup(List<Territory> source,Map<String,Territory> byCode){}

    @Autowired
    public KatoReferenceService(KatoTerritoryRepository repo,LocalReferenceCacheFactory factory){
        this.repo=repo;
        this.cache=factory.snapshot();
    }

    public KatoReferenceService(KatoTerritoryRepository repo){this(repo,Ticker.systemTicker());}
    KatoReferenceService(KatoTerritoryRepository repo,Ticker ticker){
        this.repo=repo;
        this.cache=new LocalReferenceCacheFactory(Duration.ofHours(24)).snapshot(ticker);
    }

    // Local operational statistics; never expose reference data or cache keys.
    CacheStats cacheStats(){return cache.stats();}

    public record Territory(String code,String parentCode,String regionCode,
            String nameKaz,String nameRus,String nameEng,KatoTerritoryType territoryType,
            int level,String release,boolean hasChildren) {}
    public record TerritoryPage(List<Territory> items,int page,int size,long totalElements,int totalPages) {}

    public List<Territory> regions() {
        return snapshot().stream().filter(t->t.territoryType().regionRoot()).toList();
    }

    public Territory get(String code) {
        requireCode(code);
        var all=snapshot();
        return find(index(all),code);
    }

    public TerritoryPage search(String regionCode,String parentCode,KatoTerritoryType type,
                                String q,int page,int size) {
        RmValidationRules.requirePage(page,size);
        var all=snapshot();
        if(regionCode!=null) {
            requireCode(regionCode);
            if(!find(index(all),regionCode).territoryType().regionRoot())
                throw new IllegalArgumentException("Region root required");
        }
        if(parentCode!=null) {
            requireCode(parentCode);
            find(index(all),parentCode);
        }
        if(type==KatoTerritoryType.LEGACY_OTHER)
            throw new IllegalArgumentException("Unsupported administrative type");
        String query=q==null?null:SafeTextValidator.normalized(q,100,true,"Search");
        String needle=query==null?null:query.toLowerCase(Locale.ROOT);
        var rows=all.stream()
                .filter(t->regionCode==null||regionCode.equals(t.regionCode()))
                .filter(t->parentCode==null||parentCode.equals(t.parentCode()))
                .filter(t->type==null||type==t.territoryType())
                .filter(t->needle==null||matches(t,needle))
                .toList();
        int start=(int)Math.min((long)page*size,rows.size());
        int end=Math.min(start+size,rows.size());
        return new TerritoryPage(List.copyOf(rows.subList(start,end)),page,size,rows.size(),
                (rows.size()+size-1)/size);
    }

    public List<Territory> ancestors(String code) {
        requireCode(code);
        var all=snapshot();
        var byCode=index(all);
        var current=find(byCode,code);
        var path=new ArrayList<Territory>();
        while(current.parentCode()!=null) {
            current=find(byCode,current.parentCode());
            path.add(current);
        }
        Collections.reverse(path);
        return List.copyOf(path);
    }

    private Map<String,Territory> index(List<Territory> all){
        // Do not publish a lookup derived from an uncommitted snapshot.
        if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
            ||org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive())
            return buildIndex(all);
        Lookup existing=lookup;
        if(existing!=null&&existing.source()==all)return existing.byCode();
        synchronized(this){
            existing=lookup;
            if(existing!=null&&existing.source()==all)return existing.byCode();
            var created=new Lookup(all,buildIndex(all));
            lookup=created;
            return created.byCode();
        }
    }
    private static Map<String,Territory> buildIndex(List<Territory> all){
        var map=new HashMap<String,Territory>();
        for(var row:all)if(map.putIfAbsent(row.code(),row)!=null)
            throw new IllegalStateException("Duplicate KATO code");
        return Map.copyOf(map);
    }
    private static Territory find(Map<String,Territory> all,String code){
        var row=all.get(code);
        if(row==null)throw new KatoReferenceNotFoundException();
        return row;
    }
    private static void requireCode(String code) {
        if(code==null||!code.matches(RmValidationRules.KATO_CODE))
            throw new IllegalArgumentException("Invalid KATO code");
    }
    private static boolean matches(Territory t,String needle) {
        return java.util.stream.Stream.of(t.code(),t.nameKaz(),t.nameRus(),t.nameEng())
                .filter(Objects::nonNull).anyMatch(v->v.toLowerCase(Locale.ROOT).contains(needle));
    }

    List<Territory> snapshot() {
        // A caller's transaction could see uncommitted reference changes. Never
        // populate or reuse a process-wide snapshot from such a transaction.
        return cache.get(this::loadSnapshot);
    }

    private List<Territory> loadSnapshot() {
        // Repository read owns its transaction on the cache-miss path. Entity
        // fields are scalar; only detached immutable DTOs enter the cache.
        var rows=repo.findAll();
        var byId=new HashMap<Long,KatoTerritoryEntity>();
        rows.forEach(r->byId.put(r.getSourceId(),r));
        var eligible=rows.stream().filter(r->KatoHierarchy.eligible(r,byId::get)).toList();
        var parents=new HashSet<Long>();
        eligible.forEach(r->{if(r.getParentSourceId()!=null)parents.add(r.getParentSourceId());});
        return eligible.stream().map(r->{
            var parent=byId.get(r.getParentSourceId());
            var root=r;
            while(root.getParentSourceId()!=null)root=byId.get(root.getParentSourceId());
            return new Territory(r.getCode(),parent==null?null:parent.getCode(),root.getCode(),
                    r.getNameKk(),r.getNameRu(),r.getNameEng(),r.getTerritoryType(),r.getLevel(),
                    r.getSemanticRelease(),parents.contains(r.getSourceId()));
        }).sorted(Comparator.comparing(Territory::code)).toList();
    }
}
