package kz.rm.simulation.engine;
import kz.rm.simulation.clock.SimulationClock;
import java.time.*;
import java.util.*;
public final class SimulationEngine {
    public record Trace(long sequence, Instant at, String id, Outcome outcome, String failureType) {}
    public enum Outcome { SUCCESS, FAILED }
    private record Event(long sequence, Instant at, String id, Runnable action) {}
    private final SimulationClock clock;
    private final Random random;
    private final PriorityQueue<Event> queue = new PriorityQueue<>(Comparator.comparing(Event::at).thenComparingLong(Event::sequence));
    private final List<Trace> trace = new ArrayList<>();
    private long sequence;
    private boolean running;
    private boolean failed;
    public SimulationEngine(Instant start, ZoneId zone, long seed) { clock = new SimulationClock(start, zone); random = new Random(seed); }
    public Clock clock() { return clock; }
    public int nextInt(int bound) { return random.nextInt(bound); }
    public List<Trace> trace() { return List.copyOf(trace); }
    public void schedule(Instant at, String id, Runnable action) {
        if (failed) throw new IllegalStateException("failed engine");
        if (Objects.requireNonNull(at).isBefore(clock.instant())) throw new IllegalArgumentException("past event");
        if (Objects.requireNonNull(id).isBlank()) throw new IllegalArgumentException("blank event id");
        Objects.requireNonNull(action);
        long next = Math.incrementExact(sequence);
        queue.add(new Event(next, at, id, action));
        sequence = next;
    }
    public void runUntil(Instant end, int maxEvents) {
        Objects.requireNonNull(end);
        if (running || failed) throw new IllegalStateException("engine unavailable");
        if (end.isBefore(clock.instant()) || maxEvents < 1) throw new IllegalArgumentException("invalid run boundary");
        running = true;
        try {
            int count = 0;
            while (!queue.isEmpty() && !queue.peek().at().isAfter(end)) {
                if (count == maxEvents) throw new IllegalStateException("event budget exceeded");
                Event event = queue.remove();
                clock.advanceTo(event.at());
                try {
                    event.action().run();
                    trace.add(new Trace(event.sequence(), event.at(), event.id(), Outcome.SUCCESS, null));
                } catch (RuntimeException | Error ex) {
                    failed = true;
                    trace.add(new Trace(event.sequence(), event.at(), event.id(), Outcome.FAILED, ex.getClass().getName()));
                    throw ex;
                }
                count++;
            }
            clock.advanceTo(end);
        } finally { running = false; }
    }
}
