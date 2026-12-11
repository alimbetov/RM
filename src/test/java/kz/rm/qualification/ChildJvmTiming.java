package kz.rm.qualification;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Diagnostic-only timings. Never print child arguments, credentials or raw logs. */
public final class ChildJvmTiming {
    private static final String PREFIX = "RM_CI_CHILD_JVM_TIMING_V1";
    private static final Pattern RECORD = Pattern.compile(PREFIX
            + " worker=(QR_HANDOVER|SCHEDULER_ACTIVATION|SCHEDULER_COMPUTE|SCHEDULER_PHASE)"
            + " pid=[1-9][0-9]{0,18} phase=(MAIN_TO_CONTEXT|CONTEXT_STARTUP|MAIN_TO_READY)"
            + " elapsedNanos=[0-9]{1,19}");

    private ChildJvmTiming() {}

    public enum Worker { QR_HANDOVER, SCHEDULER_ACTIVATION, SCHEDULER_COMPUTE, SCHEDULER_PHASE }
    public enum Phase { MAIN_TO_CONTEXT, CONTEXT_STARTUP, MAIN_TO_READY }

    public static void mark(Worker worker, Phase phase, long beginNanos) {
        long elapsed = System.nanoTime() - beginNanos;
        if (elapsed < 0) return;
        System.out.println(PREFIX + " worker=" + worker.name() + " pid="
                + ProcessHandle.current().pid() + " phase=" + phase.name() + " elapsedNanos=" + elapsed);
        System.out.flush(); // Some workers terminate via Runtime.halt().
    }

    /** Call only after the child exits. Relay strict numeric records, not arbitrary output. */
    public static void relay(Path log, long pid, Worker worker) {
        if (pid <= 0) return;
        String expected = PREFIX + " worker=" + worker.name() + " pid=" + pid + " ";
        try (var lines = Files.lines(log)) {
            lines.filter(line -> line.length() <= 180 && line.startsWith(expected)
                    && RECORD.matcher(line).matches()).distinct().forEach(System.out::println);
        } catch (IOException | java.io.UncheckedIOException ignored) {
            // Diagnostic absence must not change the business test verdict.
            System.out.println("RM_CI_CHILD_JVM_TIMING_UNAVAILABLE");
        }
    }
}
