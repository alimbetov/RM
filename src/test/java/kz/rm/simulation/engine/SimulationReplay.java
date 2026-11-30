package kz.rm.simulation.engine;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
public final class SimulationReplay {
    private SimulationReplay() {}
    public record Configuration(Instant start, ZoneId zone, long seed, Instant end, int maxEvents) {}
    public static List<SimulationEngine.Trace> execute(Configuration config, Consumer<SimulationEngine> scenario) {
        var engine = new SimulationEngine(config.start(), config.zone(), config.seed());
        scenario.accept(engine);
        engine.runUntil(config.end(), config.maxEvents());
        return engine.trace();
    }
    public static void verify(List<SimulationEngine.Trace> expected, List<SimulationEngine.Trace> actual) {
        if (!expected.equals(actual)) throw new AssertionError("simulation trace mismatch: expected=" + expected + ", actual=" + actual);
    }
}
