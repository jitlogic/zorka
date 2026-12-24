package com.jitlogic.zorka.instrument.libs.resilience4j;

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The permits gauge and the decisions of Resilience4j semaphore bulkheads. */
public class Resilience4jBulkheadUnitTest extends LimiterTestBase {

    private static final String BULKHEAD = "bulkhead";

    @Test
    public void eachDecisionIsCountedOnce() {
        start();
        Object bulkhead = limiter("bulkhead", "bh", 1);

        assertEquals(true, limiter("tryAcquire", bulkhead));
        assertEquals(false, limiter("tryAcquire", bulkhead));

        assertDecided(BULKHEAD, "bh", 1, 1);
        assertNoSpyErrors();
    }

    @Test
    public void acquirePermissionCountsOnce() {
        start();
        Object bulkhead = limiter("bulkhead", "bh", 1);

        limiter("acquire", bulkhead);
        try {
            limiter("acquire", bulkhead);
            fail("not rejected");
        } catch (RuntimeException e) {
            assertTrue(String.valueOf(e.getCause()) + e, (String.valueOf(e.getCause()) + e).contains("is full"));
        }

        assertDecided(BULKHEAD, "bh", 1, 1);
        assertNoSpyErrors();
    }

    @Test
    public void theGaugeReadsTheAvailableCalls() {
        start();
        Object bulkhead = limiter("bulkhead", "bh", 3);
        assertEquals(3, available(BULKHEAD, "bh"), 0);

        limiter("tryAcquire", bulkhead);
        assertEquals(2, available(BULKHEAD, "bh"), 0);
        assertEquals(2.0, f.zabbix("bulkhead.available_permits[bh]"));

        limiter("release", bulkhead);
        assertEquals(3, available(BULKHEAD, "bh"), 0);
        String discovery = String.valueOf(f.zabbix("bulkhead.discovery"));
        assertTrue(discovery, discovery.contains("{#NAME}") && discovery.contains("\"bh\""));
        assertNoSpyErrors();
    }

    @Test
    public void aBulkheadMadeByChainedConstructorsIsTrackedOnce() {
        start();
        Object bulkhead = limiter("bulkhead", "chained");
        assertEquals(1, GaugeScrape.containing(scrape.collected(), "bulkhead_available_permits{").size());
        assertEquals(1, available(BULKHEAD, "chained"), 0);
        assertEquals(true, limiter("tryAcquire", bulkhead));
    }

    @Test
    public void aBulkheadWithoutANameIsNeitherTrackedNorCounted() {
        start();
        Object bulkhead = limiter("bulkhead", "", 1);

        assertEquals(true, limiter("tryAcquire", bulkhead));

        assertEquals("[]", GaugeScrape.containing(scrape.collected(), "bulkhead_").toString());
        assertNoSpyErrors();
    }

    @Test
    public void aBulkheadThatAnEventConsumerAsksInsideAnotherIsCountedToo() {
        start();
        Object first = limiter("bulkhead", "a", 1);
        Object second = limiter("bulkhead", "b", 1);
        limiter("onDecision", first, (Runnable) () -> limiter("tryAcquire", second));

        limiter("tryAcquire", first);

        assertDecided(BULKHEAD, "a", 1, 0);
        assertDecided(BULKHEAD, "b", 1, 0);
        assertNoSpyErrors();
    }
}
