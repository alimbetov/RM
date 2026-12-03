package kz.rm.geo;

import org.springframework.stereotype.Service;
import java.util.List;

/** Shared static directory; consumes the same immutable snapshot as GEO HTTP.
 * Command admission remains in KatoLocationPolicy against the database. */
@Service
public class KatoTerritoryDirectory {
    private final KatoReferenceService reference;
    public KatoTerritoryDirectory(KatoReferenceService reference){this.reference=reference;}

    public List<KatoTerritoryView> eligibleForOrganizationLocation() {
        return reference.snapshot().stream().map(t->new KatoTerritoryView(
            t.code(),t.nameKaz(),t.nameRus(),t.nameEng(),t.level(),false,t.territoryType())).toList();
    }
}
