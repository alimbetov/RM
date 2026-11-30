package kz.rm.simulation.qualification;
import kz.rm.simulation.clock.SimulationClock;
import kz.rm.simulation.engine.*;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class SimulationFoundationTest {
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private SimulationEngine engine(long seed) { return new SimulationEngine(START, ZoneOffset.UTC, seed); }
    @Test void clockAdvancesAndSharesZoneView() {
        var clock = new SimulationClock(START, ZoneOffset.UTC);
        var view = clock.withZone(ZoneId.of("Asia/Almaty"));
        clock.advanceBy(Duration.ofHours(3));
        assertEquals(START.plusSeconds(10800), view.instant());
        assertEquals(ZoneId.of("Asia/Almaty"), view.getZone());
        assertThrows(IllegalArgumentException.class, () -> clock.advanceTo(START));
    }
    @Test void ordersByTimeThenInsertion() {
        var e = engine(1); var seen = new ArrayList<String>();
        e.schedule(START.plusSeconds(1), "late", () -> seen.add("late"));
        e.schedule(START, "first", () -> seen.add("first"));
        e.schedule(START, "second", () -> seen.add("second"));
        e.runUntil(START.plusSeconds(1), 3);
        assertEquals(List.of("first", "second", "late"), seen);
    }
    @Test void sameSeedProducesSameReplay() {
        var config = new SimulationReplay.Configuration(START, ZoneOffset.UTC, 42, START.plusSeconds(10), 20);
        java.util.function.Consumer<SimulationEngine> scenario = e -> {
            for (int i=0;i<10;i++) e.schedule(START.plusSeconds(e.nextInt(10)), "event-"+i, () -> {});
        };
        SimulationReplay.verify(SimulationReplay.execute(config, scenario), SimulationReplay.execute(config, scenario));
    }
    @Test void rejectsPastEvents() {
        var e = engine(1);
        assertThrows(IllegalArgumentException.class, () -> e.schedule(START.minusSeconds(1), "past", () -> {}));
    }
    @Test void boundedRunPreservesPendingWork() {
        var e = engine(1);
        e.schedule(START, "one", () -> {});
        e.schedule(START, "two", () -> {});
        assertThrows(IllegalStateException.class, () -> e.runUntil(START, 1));
        assertEquals(1, e.trace().size());
        e.runUntil(START, 1);
        assertEquals(2, e.trace().size());
    }
    @Test void recordsFailureAndStops() {
        var e = engine(1);
        e.schedule(START, "fail", () -> { throw new IllegalArgumentException("fault"); });
        e.schedule(START, "later", () -> fail("must not execute"));
        assertThrows(IllegalArgumentException.class, () -> e.runUntil(START, 2));
        assertEquals(SimulationEngine.Outcome.FAILED, e.trace().getFirst().outcome());
        assertThrows(IllegalStateException.class, () -> e.runUntil(START, 2));
    }
    @Test void futureEventsRemainPending() {
        var e = engine(1);
        e.schedule(START.plusSeconds(2), "future", () -> {});
        e.runUntil(START.plusSeconds(1), 1);
        assertTrue(e.trace().isEmpty());
        e.runUntil(START.plusSeconds(2), 1);
        assertEquals(1, e.trace().size());
    }
    @Test void replayDetectsMismatch() {
        var e = engine(1);
        e.schedule(START, "event", () -> {});
        e.runUntil(START, 1);
        assertThrows(AssertionError.class, () -> SimulationReplay.verify(List.of(), e.trace()));
    }
    @Test void rejectsNegativeDurationAndInvalidBudget() {
        var clock = new SimulationClock(START, ZoneOffset.UTC);
        assertThrows(IllegalArgumentException.class, () -> clock.advanceBy(Duration.ofNanos(-1)));
        assertEquals(START, clock.instant());
        var e = engine(1);
        assertThrows(IllegalArgumentException.class, () -> e.runUntil(START, 0));
        assertThrows(IllegalArgumentException.class, () -> e.runUntil(START.minusNanos(1), 1));
    }
    @Test void nestedEventsRetainStableOrdering() {
        var e = engine(1); var seen = new ArrayList<String>();
        e.schedule(START, "first", () -> {
            seen.add("first");
            e.schedule(START, "nested", () -> seen.add("nested"));
        });
        e.schedule(START, "second", () -> seen.add("second"));
        e.runUntil(START, 3);
        assertEquals(List.of("first", "second", "nested"), seen);
    }
    @Test void failureTraceIsReproducible() {
        var first = engine(42); var second = engine(42);
        for (var e : List.of(first, second)) {
            e.schedule(START.plusSeconds(e.nextInt(10)), "fault", () -> {
                throw new IllegalStateException("injected");
            });
            assertThrows(IllegalStateException.class, () -> e.runUntil(START.plusSeconds(10), 1));
        }
        SimulationReplay.verify(first.trace(), second.trace());
        assertEquals(IllegalStateException.class.getName(), first.trace().getFirst().failureType());
    }
    @Test void replayAcrossMultipleSeeds() {
        for (long seed = 0; seed < 32; seed++) {
            var config = new SimulationReplay.Configuration(START, ZoneOffset.UTC, seed, START.plusSeconds(20), 64);
            java.util.function.Consumer<SimulationEngine> scenario = e -> {
                for (int i = 0; i < 64; i++) e.schedule(START.plusSeconds(e.nextInt(20)), "event-" + i, () -> {});
            };
            var expected = SimulationReplay.execute(config, scenario);
            assertEquals(64, expected.size());
            SimulationReplay.verify(expected, SimulationReplay.execute(config, scenario));
        }
    }
}
