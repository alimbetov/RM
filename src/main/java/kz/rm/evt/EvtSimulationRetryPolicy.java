package kz.rm.evt;

import java.time.Duration;

/** Adapted from Collectra MessageRetryPolicy. No remote side effects. */
final class EvtSimulationRetryPolicy {
    static final int MAX_ATTEMPTS=4;
    private EvtSimulationRetryPolicy(){}
    static Duration delay(int completedAttempt){
        return switch(completedAttempt){
            case 1 -> Duration.ofMinutes(1);
            case 2 -> Duration.ofMinutes(10);
            case 3 -> Duration.ofHours(1);
            default -> throw new IllegalArgumentException("EVT_RETRY_EXHAUSTED");
        };
    }
}
