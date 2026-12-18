package com.jitlogic.zico.app.agent;

import java.time.Clock;
import java.util.Objects;

/**
 * Lets one log event through per 60 s (by the given {@link Clock}), measured from the last event let through, and
 * counts the ones held back in between. Thread-safe.
 */
final class LogRateLimiter {

    /** {@link #tryLog()}: do not log this event (at the normal level). */
    static final long SUPPRESSED = -1;

    private static final long WINDOW_MS = 60_000;

    private final Clock clock;
    private boolean logged;
    private long lastLoggedMs;
    private long suppressed;

    LogRateLimiter(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Records one event.
     *
     * @return {@link #SUPPRESSED} when it must not be logged, otherwise how many events were suppressed since the
     *         last logged one
     */
    synchronized long tryLog() {
        long now = clock.millis();
        if (logged && now - lastLoggedMs < WINDOW_MS) {
            suppressed++;
            return SUPPRESSED;
        }
        long n = suppressed;
        logged = true;
        lastLoggedMs = now;
        suppressed = 0;
        return n;
    }
}
