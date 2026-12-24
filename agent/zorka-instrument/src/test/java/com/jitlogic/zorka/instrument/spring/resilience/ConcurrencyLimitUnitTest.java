package com.jitlogic.zorka.instrument.spring.resilience;

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The in-progress gauge, the admission wait and the decisions of {@code @ConcurrencyLimit}. */
public class ConcurrencyLimitUnitTest extends ConcurrencyLimitTestBase {

    private static final String SLOW = "com.example.LimitTarget.slow";

    private static final Callable<Object> DONE = () -> "done";

    private static String name(String name) {
        return "concurrency_limit_name=\"" + name + "\"";
    }

    private int decided(String name, String outcome) {
        return (int) scrape.value(CALLS, name(name), "concurrency_limit_outcome=\"" + outcome + "\"");
    }

    private double inProgress(String name) {
        return GaugeScrape.sample(scrape.collected(), IN_PROGRESS, name(name));
    }

    private void assertRejected(Callable<Object> call) {
        try {
            call.call();
            fail("not rejected");
        } catch (Exception e) {
            Throwable t = e;
            while (t.getCause() != null
                && !t.getClass().getName().endsWith("InvocationRejectedException")) {
                t = t.getCause();
            }
            assertEquals("org.springframework.resilience.InvocationRejectedException", t.getClass().getName());
        }
    }

    @Test
    public void theGaugeReadsTheCountOfTheThrottleUnderTheShortName() {
        start();
        Object throttle = call("throttle", 1, SLOW);
        assertEquals(0, inProgress("LimitTarget.slow"), 0);

        call("limited", throttle, (Callable<Object>) () -> {
            assertEquals(1, inProgress("LimitTarget.slow"), 0);
            assertEquals(1.0, f.zabbix("concurrency_limit.in_progress[LimitTarget.slow]"));
            return "done";
        });

        assertEquals(0, inProgress("LimitTarget.slow"), 0);
        String discovery = String.valueOf(f.zabbix("concurrency_limit.discovery"));
        assertTrue(discovery, discovery.contains("{#NAME}") && discovery.contains("\"LimitTarget.slow\""));
        assertNoSpyErrors();
    }

    @Test
    public void anAdmittedCallRecordsItsWaitAndOnePermitted() {
        start();
        Object throttle = call("throttle", 1, SLOW);

        assertEquals("done", call("afterWait", throttle, 50L, DONE));

        assertEquals(1, scrape.value(WAITS, name("LimitTarget.slow")), 0);
        double waited = scrape.value(WAIT_SUM, name("LimitTarget.slow"));
        assertTrue("waited " + waited, waited >= 0.050);
        assertEquals(1, decided("LimitTarget.slow", "permitted"));
        assertEquals(0, decided("LimitTarget.slow", "rejected"));
        assertEquals(1L, ((Number) f.zabbix("concurrency_limit.wait.duration.calls[LimitTarget.slow]")).longValue());
        assertNoSpyErrors();
    }

    @Test
    public void aRejectedCallRecordsItsWaitWithTheErrorType() {
        start();
        Object throttle = call("rejectingThrottle", 1, SLOW);

        assertRejected(() -> call("whileTaken", throttle, DONE));

        assertEquals(1, decided("LimitTarget.slow", "rejected"));
        assertEquals(0, decided("LimitTarget.slow", "permitted"));
        assertEquals(1, scrape.value(WAITS, name("LimitTarget.slow"),
            "error_type=\"org.springframework.resilience.InvocationRejectedException\""), 0);
        assertNoSpyErrors();
    }

    @Test
    public void theRejectingSubclassIsTrackedOnce() {
        start();
        call("rejectingThrottle", 1, SLOW);
        assertEquals(1, GaugeScrape.containing(scrape.collected(), IN_PROGRESS + "{").size());
        assertNoSpyErrors();
    }

    @Test
    public void aClassAnnotationIsNamedByTheClass() {
        start();
        Object throttle = call("throttle", -1, "com.example.LimitTarget");

        call("limited", throttle, DONE);

        assertEquals(1, decided("LimitTarget", "permitted"));
        assertEquals(0, inProgress("LimitTarget"), 0);
    }

    @Test
    public void aThrottleWithoutANameRecordsNothing() {
        start();
        call("unnamed", 1);
        call("unnamed", -1);

        assertEquals("[]", GaugeScrape.containing(scrape.collected(), "concurrency_limit").toString());
        assertNoSpyErrors();
    }

    @Test
    public void withoutTheTracerTheCallsAreStillCounted() {
        start("tracer", "no");
        Object throttle = call("throttle", 1, SLOW);

        call("limited", throttle, DONE);

        assertEquals(1, decided("LimitTarget.slow", "permitted"));
        assertEquals(1, scrape.value(WAITS, name("LimitTarget.slow")), 0);
        assertEquals(0, inProgress("LimitTarget.slow"), 0);
    }
}
