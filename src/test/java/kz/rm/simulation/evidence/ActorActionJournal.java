package kz.rm.simulation.evidence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** In-memory scenario evidence, distinct from the durable production audit. */
public final class ActorActionJournal {
    public enum Outcome { COMMITTED, DENIED, FAILED }
    public record Entry(long sequence, Instant at, String actor, UUID tenant,
                        String operation, Outcome outcome, String errorType) {}
    private final List<Entry> entries = new ArrayList<>();
    public void append(Instant at, String actor, UUID tenant, String operation, Outcome outcome, String errorType) {
        entries.add(new Entry(entries.size()+1L, at, actor, tenant, operation, outcome, errorType));
    }
    public List<Entry> entries() { return List.copyOf(entries); }
}
