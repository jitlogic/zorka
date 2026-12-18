package com.jitlogic.zico.app.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class LogRateLimiterTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    private final LogRateLimiter limiter = new LogRateLimiter(clock);

    @Test
    void firstEventIsLoggedWithNothingSuppressed() {
        assertThat(limiter.tryLog()).isEqualTo(0);
    }

    @Test
    void eventsWithinAMinuteOfTheLoggedOneAreSuppressedAndCountedOnTheNextLoggedOne() {
        limiter.tryLog();
        for (int i = 0; i < 4; i++) {
            clock.advance(Duration.ofSeconds(10));
            assertThat(limiter.tryLog()).isEqualTo(LogRateLimiter.SUPPRESSED);
        }

        clock.advance(Duration.ofSeconds(61));

        assertThat(limiter.tryLog()).isEqualTo(4);
        assertThat(limiter.tryLog()).isEqualTo(LogRateLimiter.SUPPRESSED);
    }

    @Test
    void theWindowRunsFromTheLastLoggedEventNotFromTheLastSuppressedOne() {
        limiter.tryLog();
        clock.advance(Duration.ofSeconds(59));
        assertThat(limiter.tryLog()).isEqualTo(LogRateLimiter.SUPPRESSED);

        clock.advance(Duration.ofSeconds(1));

        assertThat(limiter.tryLog()).isEqualTo(1);
    }
}
