package com.jitlogic.zorka.instrument.libs.resilience4j;

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The permissions gauge and the decisions of both Resilience4j rate limiters. */
public class Resilience4jRateLimiterUnitTest extends LimiterTestBase {

    private static final String RATE = "ratelimiter";

    @Test
    public void eachPermissionOfTheAtomicLimiterIsCountedOnce() {
        start();
        Object limiter = limiter("atomicRateLimiter", "rl", 1, false);

        assertEquals(true, limiter("permit", limiter));
        assertEquals(false, limiter("permit", limiter));

        assertDecided(RATE, "rl", 1, 1);
        assertNoSpyErrors();
    }

    @Test
    public void eachPermissionOfTheSemaphoreLimiterIsCountedOnce() {
        start();
        Object limiter = limiter("semaphoreRateLimiter", "sem", 1);

        assertEquals(true, limiter("permit", limiter));
        assertEquals(false, limiter("permit", limiter));

        assertDecided(RATE, "sem", 1, 1);
        assertNoSpyErrors();
    }

    @Test
    public void aReservationWithoutOrWithAWaitIsPermittedAndARefusedOneRejected() {
        start();
        Object waits = limiter("atomicRateLimiter", "waits", 1, true);
        assertEquals(0L, limiter("reserve", waits));
        assertEquals(1000000L, limiter("reserve", waits));
        assertDecided(RATE, "waits", 2, 0);

        Object refuses = limiter("atomicRateLimiter", "refuses", 0, false);
        assertEquals(-1L, limiter("reserve", refuses));
        assertDecided(RATE, "refuses", 0, 1);
        assertNoSpyErrors();
    }

    @Test
    public void aCallForSeveralPermitsIsOneDecision() {
        start();
        Object limiter = limiter("atomicRateLimiter", "rl", 5, false);

        limiter("reserve", limiter, 3);

        assertDecided(RATE, "rl", 1, 0);
        assertEquals(2, available(RATE, "rl"), 0);
    }

    @Test
    public void theGaugeReadsTheAvailablePermissionsAndANegativeNumberToo() {
        start();
        Object limiter = limiter("atomicRateLimiter", "rl", 1, true);
        assertEquals(1, available(RATE, "rl"), 0);

        limiter("reserve", limiter);
        limiter("reserve", limiter);

        assertEquals(-1, available(RATE, "rl"), 0);
        assertEquals(-1.0, f.zabbix("ratelimiter.available_permits[rl]"));
        String discovery = String.valueOf(f.zabbix("ratelimiter.discovery"));
        assertTrue(discovery, discovery.contains("{#NAME}") && discovery.contains("\"rl\""));
        assertNoSpyErrors();
    }

    @Test
    public void theGaugeOfTheSemaphoreLimiterReadsItsPermits() {
        start();
        Object limiter = limiter("semaphoreRateLimiter", "sem", 2);
        assertEquals(2, available(RATE, "sem"), 0);
        limiter("permit", limiter);
        assertEquals(1, available(RATE, "sem"), 0);
    }

    @Test
    public void aReservationThatTheSemaphoreLimiterDoesNotSupportIsNotCounted() {
        start();
        Object limiter = limiter("semaphoreRateLimiter", "sem", 1);
        try {
            limiter("reserve", limiter, 1);
            fail("no exception");
        } catch (RuntimeException e) {
            Throwable t = e.getCause() != null ? e.getCause() : e;
            assertEquals(UnsupportedOperationException.class, t.getClass());
        }
        assertDecided(RATE, "sem", 0, 0);
    }

    @Test
    public void aLimiterMadeByChainedConstructorsIsTrackedOnce() {
        start();
        Object limiter = limiter("atomicRateLimiter", "chained");
        assertEquals(1, GaugeScrape.containing(scrape.collected(), "ratelimiter_available_permits{").size());
        assertEquals(true, limiter("permit", limiter));
    }

    @Test
    public void aLimiterWithoutANameIsNeitherTrackedNorCounted() {
        start();
        Object limiter = limiter("atomicRateLimiter", "", 1, false);

        assertEquals(true, limiter("permit", limiter));

        assertEquals("[]", GaugeScrape.containing(scrape.collected(), "ratelimiter_").toString());
        assertNoSpyErrors();
    }

    @Test
    public void aLimiterThatAnEventConsumerAsksInsideAnotherIsCountedToo() {
        start();
        Object first = limiter("atomicRateLimiter", "a", 1, false);
        Object second = limiter("atomicRateLimiter", "b", 1, false);
        limiter("onPermission", first, (Runnable) () -> limiter("permit", second));

        limiter("permit", first);

        assertDecided(RATE, "a", 1, 0);
        assertDecided(RATE, "b", 1, 0);
        assertNoSpyErrors();
    }
}
