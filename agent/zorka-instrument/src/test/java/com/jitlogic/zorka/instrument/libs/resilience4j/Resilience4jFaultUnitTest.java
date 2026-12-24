package com.jitlogic.zorka.instrument.libs.resilience4j;

import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Whatever the processors of {@code libs/resilience4j} and {@code libs/hystrix} do, the application's calls return
 * and throw what they did, and no call is left open.
 */
public class Resilience4jFaultUnitTest extends BreakerTestBase {

    private static final String HYSTRIX = "com.example.hystrixapp.HystrixScenarios";
    private static final String LIMITERS = "com.example.breakerapp.LimiterScenarios";
    private static final String COROUTINES = "com.example.breakerapp.CoroutineScenarios";

    private final AtomicInteger faults = new AtomicInteger();

    private final SpyProcessor throwing = rec -> {
        faults.incrementAndGet();
        throw new IllegalStateException("injected fault");
    };
    private final SpyProcessor returningNull = rec -> {
        faults.incrementAndGet();
        return null;
    };

    /** Every getter the Probes read throws. */
    public static final class Broken {

        public String getName() {
            throw new IllegalStateException("name");
        }

        public Object getState() {
            throw new IllegalStateException("state");
        }

        public Object getCommandKey() {
            throw new IllegalStateException("key");
        }

        public boolean isSuccessfulExecution() {
            throw new IllegalStateException("execution");
        }
    }

    @Override
    protected String[] prefixes() {
        return new String[]{"com.example.breakerapp.", "io.github.resilience4j.", "com.example.hystrixapp.",
            "com.netflix.hystrix."};
    }

    private void startBoth() {
        start("modules", "libs/resilience4j,libs/hystrix,metrics");
    }

    /**
     * Registers every Probe of the Modules again, with its processors replaced by what {@code entry} and
     * {@code exit} make of those of a stage.
     */
    private void startWithProcessors(UnaryOperator<List<SpyProcessor>> entry,
                                     UnaryOperator<List<SpyProcessor>> exit) {
        startBoth();
        SpyLib spy = f.agent().getSpyLib();
        List<SpyDefinition> sdefs = new ArrayList<SpyDefinition>();
        for (String name : f.sdefs().keySet()) {
            if (name.startsWith("R4J_") || name.startsWith("HYSTRIX_")) {
                sdefs.add(f.sdefs().get(name));
            }
        }
        assertEquals(18, sdefs.size());
        for (SpyDefinition sdef : sdefs) {
            spy.add(spy.instance(sdef.getName())
                .onEnter(args(sdef, SpyLib.ON_ENTER, entry))
                .onReturn(args(sdef, SpyLib.ON_RETURN, exit))
                .onError(args(sdef, SpyLib.ON_ERROR, exit))
                .onSubmit(args(sdef, SpyLib.ON_SUBMIT, exit))
                .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0])));
        }
    }

    private static SpyDefArg[] args(SpyDefinition sdef, int stage, UnaryOperator<List<SpyProcessor>> wrap) {
        List<SpyDefArg> args = new ArrayList<SpyDefArg>(sdef.getProbes(stage));
        args.addAll(wrap.apply(new ArrayList<SpyProcessor>(sdef.getProcessors(stage))));
        return args.toArray(new SpyDefArg[0]);
    }

    private static UnaryOperator<List<SpyProcessor>> each(UnaryOperator<SpyProcessor> wrap) {
        return processors -> {
            processors.replaceAll(wrap);
            return processors;
        };
    }

    /** Leaves the first processor of a stage, which does the work that has a state. */
    private UnaryOperator<List<SpyProcessor>> allButTheFirstThrow() {
        return processors -> {
            for (int i = 1; i < processors.size(); i++) {
                processors.set(i, throwing);
            }
            return processors;
        };
    }

    private Object hystrix(Callable<Object> body, boolean open, Object fallback) {
        return app.call(HYSTRIX, "execute", body, open, false, fallback);
    }

    /** One call of each kind, in a Span and outside one. */
    private void assertCallsUnchanged() {
        IllegalStateException failure = new IllegalStateException("application");
        Callable<Object> done = () -> "done";
        Callable<Object> failing = () -> {
            throw failure;
        };
        Callable<Object> calls = () -> {
            Object breaker = call("breaker", "b", 3);
            Object other = call("breaker", "other");
            assertEquals("done", call("protect", breaker, done));
            assertEquals("failure", call("protect", breaker, (Callable<Object>) () -> "failure"));
            assertThrowsSame(failure, () -> call("protect", breaker, failing));
            assertEquals("done", call("protect", other, (Callable<Object>) () -> call("protect", breaker, done)));
            assertEquals(true, call("tryAcquire", breaker));
            call("fail", breaker, failure);
            assertRejected(() -> call("protect", breaker, done));
            assertEquals(false, call("tryAcquire", breaker));
            assertEquals("CLOSED", call("transition", breaker, "reset"));

            Object retry = call("retry", "r", false, (Runnable) () -> { });
            int[] attempts = new int[1];
            assertEquals("done", call("retried", retry, (Callable<Object>) () -> {
                if (attempts[0]++ < 2) {
                    throw failure;
                }
                return "done";
            }));
            assertThrowsSame(failure, () -> call("retried", retry, failing));
            assertEquals("again", call("retried", retry, (Callable<Object>) () -> "again"));

            assertCoroutinesUnchanged(failure);
            assertLimitersUnchanged();

            assertEquals("done", hystrix(done, false, null));
            assertThrowsSame(failure, () -> hystrix(failing, false, null));
            assertEquals("fallback", hystrix(done, true, "fallback"));
            return null;
        };
        try {
            calls.call();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        call("traced", calls);
        assertIdle();
    }

    /** Suspend calls and flows: resumed with a value and with a failure, cancelled, done at once and refused. */
    private void assertCoroutinesUnchanged(IllegalStateException failure) {
        Object breaker = call("breaker", "coroutine", 10);
        assertEquals("done", resume(suspended(breaker), "done"));
        assertSame(failure, resume(suspended(breaker), failure));
        CancellationException cancelled = new CancellationException();
        assertSame(cancelled, resume(suspended(breaker), cancelled));
        app.call(COROUTINES, "launch", breaker, (Callable<Object>) () -> "done");
        assertThrowsSame(failure, () -> app.call(COROUTINES, "launch", breaker, (Callable<Object>) () -> {
            throw failure;
        }));
        app.call(COROUTINES, "complete", collected(breaker), null);
        app.call(COROUTINES, "complete", collected(breaker), failure);
        app.call(COROUTINES, "complete", collected(breaker), cancelled);
        app.call(COROUTINES, "collect", breaker, (Callable<Object>) () -> "done");
        assertThrowsSame(failure, () -> app.call(COROUTINES, "collect", breaker, (Callable<Object>) () -> {
            throw failure;
        }));
        call("transition", breaker, "open");
        assertRejected(() -> suspended(breaker));
        assertRejected(() -> collected(breaker));
    }

    private Object suspended(Object breaker) {
        return app.call(COROUTINES, "launch", breaker, (Callable<Object>) () -> "suspend");
    }

    private Object collected(Object breaker) {
        return app.call(COROUTINES, "collect", breaker, (Callable<Object>) () -> "suspend");
    }

    private Object resume(Object coroutine, Object result) {
        return app.call(COROUTINES, "resume", coroutine, result);
    }

    /** A permitted and a refused call of each limiter. */
    private void assertLimitersUnchanged() {
        Object bulkhead = app.call(LIMITERS, "bulkhead", "bh", 1);
        assertEquals(true, app.call(LIMITERS, "tryAcquire", bulkhead));
        assertEquals(false, app.call(LIMITERS, "tryAcquire", bulkhead));
        assertThrowsFull(() -> app.call(LIMITERS, "acquire", bulkhead));
        app.call(LIMITERS, "release", bulkhead);

        Object atomic = app.call(LIMITERS, "atomicRateLimiter", "rl", 1, true);
        assertEquals(true, app.call(LIMITERS, "permit", atomic));
        assertEquals(false, app.call(LIMITERS, "permit", atomic));
        assertEquals(1000000L, app.call(LIMITERS, "reserve", atomic));
        Object refusing = app.call(LIMITERS, "atomicRateLimiter", "no", 0, false);
        assertEquals(-1L, app.call(LIMITERS, "reserve", refusing));
        Object semaphore = app.call(LIMITERS, "semaphoreRateLimiter", "sem", 1);
        assertEquals(true, app.call(LIMITERS, "permit", semaphore));
        assertEquals(false, app.call(LIMITERS, "permit", semaphore));
    }

    private static void assertThrowsFull(Runnable call) {
        try {
            call.run();
            fail("not rejected");
        } catch (RuntimeException e) {
            assertEquals("io.github.resilience4j.bulkhead.BulkheadFullException",
                (e.getCause() != null ? e.getCause() : e).getClass().getName());
        }
    }

    private void assertFaults() {
        assertTrue(faults.get() > 0);
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() {
        startWithProcessors(each(p -> throwing), each(p -> throwing));
        assertCallsUnchanged();
        assertFaults();
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() {
        startWithProcessors(each(p -> returningNull), each(p -> returningNull));
        assertCallsUnchanged();
        assertFaults();
    }

    @Test
    public void processorsThatThrowAfterTheirWorkLeaveNoCallOpen() {
        UnaryOperator<SpyProcessor> failingAfter = p -> rec -> throwing.process(p.process(rec));
        startWithProcessors(each(failingAfter), each(failingAfter));
        assertCallsUnchanged();
        assertFaults();
    }

    @Test
    public void exitProcessorsThatDropTheRecordAfterTheirWorkLeaveNoCallOpen() {
        // at entry a dropped record has no exit: the Modules' entry processors never return null
        startWithProcessors(each(p -> p), each(p -> rec -> returningNull.process(p.process(rec))));
        assertCallsUnchanged();
        assertFaults();
    }

    @Test
    public void processorsAfterTheFirstThatThrowLeaveNoCallOpen() {
        startWithProcessors(allButTheFirstThrow(), allButTheFirstThrow());
        assertCallsUnchanged();
        assertFaults();
    }

    @Test
    public void anUnexpectedObjectInPlaceOfTheLibrarysIsLeftAlone() {
        startBoth();
        for (Object unexpected : new Object[]{null, "string", new Broken()}) {
            for (String name : f.sdefs().keySet()) {
                if (name.startsWith("R4J_") || name.startsWith("HYSTRIX_")) {
                    f.run(name, record(unexpected), SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
                    f.run(name, record(unexpected), SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);
                    assertIdle();
                }
            }
        }
    }

    private static Map<String, Object> record(Object unexpected) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", unexpected);
        rec.put("R4J_CONTEXT", unexpected);
        rec.put("PERMITTED", unexpected);
        rec.put("NAMED", unexpected);
        rec.put("RESULT", unexpected);
        rec.put("ERR", unexpected);
        return rec;
    }

    @Test
    public void theModulesOwnProcessorsLeaveNoCallOpen() {
        startBoth();
        assertCallsUnchanged();
        assertNoSpyErrors();
    }
}
