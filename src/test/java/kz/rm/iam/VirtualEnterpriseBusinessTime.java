package kz.rm.iam;

import kz.rm.time.BusinessEventTime;

import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;

/** Simulation time is confined to one synchronous command and its transaction. */
final class VirtualEnterpriseBusinessTime extends BusinessEventTime {
    private final ThreadLocal<Instant> scheduled = new ThreadLocal<>();

    <T> T at(Instant instant, Supplier<T> command) {
        if (scheduled.get() != null) {
            throw new IllegalStateException("Business time is already scoped");
        }
        scheduled.set(Objects.requireNonNull(instant));
        try {
            return command.get();
        } finally {
            scheduled.remove();
        }
    }

    @Override
    public Instant occurrence(Supplier<Instant> source) {
        Instant instant = scheduled.get();
        return instant == null ? super.occurrence(source) : instant;
    }
}
