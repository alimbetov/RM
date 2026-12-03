package kz.rm.time;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.function.Supplier;

/** Occurrence time for business records. Callers retain their authoritative clock in production. */
@Component
public class BusinessEventTime {
    public Instant occurrence(Supplier<Instant> source) {
        return source.get();
    }
}
