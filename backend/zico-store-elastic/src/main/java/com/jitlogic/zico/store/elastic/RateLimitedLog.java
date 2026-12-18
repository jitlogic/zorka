package com.jitlogic.zico.store.elastic;

import java.util.concurrent.atomic.AtomicLong;
import org.apache.commons.logging.Log;

/** WARN messages at most once per period; the suppressed count goes with the next one. Thread-safe, never blocks. */
final class RateLimitedLog {

    private final Log log;
    private final long periodNanos;
    private final AtomicLong next = new AtomicLong(Long.MIN_VALUE);
    private final AtomicLong suppressed = new AtomicLong();

    RateLimitedLog(Log log, long periodNanos) {
        this.log = log;
        this.periodNanos = periodNanos;
    }

    void warn(String message) {
        long now = System.nanoTime();
        long due = next.get();
        if ((due != Long.MIN_VALUE && now - due < 0) || !next.compareAndSet(due, now + periodNanos)) {
            suppressed.incrementAndGet();
            return;
        }
        long n = suppressed.getAndSet(0);
        log.warn(n > 0 ? message + " (" + n + " similar messages suppressed)" : message);
    }
}
