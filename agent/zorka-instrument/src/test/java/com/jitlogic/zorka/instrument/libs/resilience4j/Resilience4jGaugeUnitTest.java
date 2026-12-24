package com.jitlogic.zorka.instrument.libs.resilience4j;

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The state gauge of Resilience4j circuit breakers and their transitions. */
public class Resilience4jGaugeUnitTest extends BreakerTestBase {

    private double state(String name) {
        return GaugeScrape.sample(scrape.collected(), "breaker_state", "breaker_name=\"" + name + "\"");
    }

    @Test
    public void theGaugeFollowsTheOrderOfTheState() {
        start();
        Object breaker = call("breaker", "b", 1);
        assertEquals(0, state("b"), 0);
        String[] targets = {"open", "half_open", "disabled", "forced_open", "metrics_only", "reset"};
        int[] orders = {1, 2, 3, 4, 5, 0};
        for (int i = 0; i < targets.length; i++) {
            call("transition", breaker, targets[i]);
            assertEquals(targets[i], orders[i], state("b"), 0);
            assertEquals(targets[i], (double) orders[i], f.zabbix("breaker.state[b]"));
        }
        String discovery = String.valueOf(f.zabbix("breaker.discovery"));
        assertTrue(discovery, discovery.contains("{#NAME}") && discovery.contains("\"b\""));
        assertNoSpyErrors();
    }

    @Test
    public void aBreakerMadeByChainedConstructorsIsTrackedOnce() {
        start();
        Object breaker = call("breaker", "chained");
        assertEquals(1, GaugeScrape.containing(scrape.collected(), "breaker_state{").size());
        assertEquals(0, state("chained"), 0);
        assertEquals("CLOSED", call("transition", breaker, "closed"));
    }

    @Test
    public void aBreakerWithoutANameIsNotTracked() {
        start();
        Object breaker = call("breaker", "", 1);
        assertEquals("[]", GaugeScrape.containing(scrape.collected(), "breaker_state").toString());
        assertEquals("OPEN", call("transition", breaker, "open"));
    }

    @Test
    public void onlyAChangeOfTheStateIsATransition() {
        start();
        Object breaker = call("breaker", "b", 1);
        call("transition", breaker, "closed");
        call("transition", breaker, "reset");
        assertEquals("[]", GaugeScrape.containing(scrape.collected(), TRANSITIONS).toString());

        call("transition", breaker, "open");
        assertEquals(1, transitions("b", "open"));
        call("transition", breaker, "open for");
        assertEquals(1, transitions("b", "open"));

        call("transition", breaker, "reset");
        assertEquals(1, transitions("b", "closed"));
        assertNoSpyErrors();
    }

    @Test
    public void theBreakersOwnTransitionsAreCounted() {
        start();
        Object breaker = call("breaker", "b", 2);
        IllegalStateException failure = new IllegalStateException("application");
        for (int i = 0; i < 2; i++) {
            assertThrowsSame(failure, () -> call("protect", breaker, (Callable<Object>) () -> {
                throw failure;
            }));
        }
        assertEquals(1, transitions("b", "open"));
        call("transition", breaker, "half_open");
        call("protect", breaker, (Callable<Object>) () -> "done");
        assertEquals(1, transitions("b", "half_open"));
        assertEquals(1, transitions("b", "closed"));
    }

    @Test
    public void aTransitionThatAnEventConsumerMakesOnAnotherBreakerIsCountedToo() {
        start();
        Object first = call("breaker", "a", 1);
        Object second = call("breaker", "b", 1);
        call("onTransition", first, (Runnable) () -> call("transition", second, "open"));

        call("transition", first, "open");

        assertEquals(1, transitions("a", "open"));
        assertEquals(1, transitions("b", "open"));
        assertEquals(1, state("a"), 0);
        assertEquals(1, state("b"), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aTransitionThatThrowsIsNotCounted() {
        start();
        Object breaker = call("breaker", "b", 2);
        call("transition", breaker, "disabled");
        try {
            call("transition", breaker, "half_open");
            fail("no exception");
        } catch (IllegalStateException e) {
            assertEquals("illegal transition", e.getMessage());
        }
        assertEquals(1, transitions("b", "disabled"));
        assertEquals(0, transitions("b", "half_open"));
    }
}
