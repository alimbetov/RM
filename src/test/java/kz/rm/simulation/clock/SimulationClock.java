package kz.rm.simulation.clock;
import java.time.*;
import java.util.Objects;
public final class SimulationClock extends Clock {
    private static final class State { private Instant now; State(Instant now) { this.now = now; } }
    private final State state;
    private final ZoneId zone;
    public SimulationClock(Instant start, ZoneId zone) { this(new State(Objects.requireNonNull(start)), zone); }
    private SimulationClock(State state, ZoneId zone) { this.state = state; this.zone = Objects.requireNonNull(zone); }
    @Override public ZoneId getZone() { return zone; }
    @Override public SimulationClock withZone(ZoneId zone) { return new SimulationClock(state, zone); }
    @Override public Instant instant() { return state.now; }
    public void advanceTo(Instant next) {
        if (Objects.requireNonNull(next).isBefore(state.now)) throw new IllegalArgumentException("time reversal");
        state.now = next;
    }
    public void advanceBy(Duration duration) { advanceTo(instant().plus(duration)); }
}
