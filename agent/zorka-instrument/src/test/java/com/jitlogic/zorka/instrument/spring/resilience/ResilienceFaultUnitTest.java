package com.jitlogic.zorka.instrument.spring.resilience;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Whatever the Module's processors do, the application's operations return and throw what they did. */
public class ResilienceFaultUnitTest extends RetryTestBase {

    private final AtomicInteger faults = new AtomicInteger();

    private final SpyProcessor throwing = rec -> {
        faults.incrementAndGet();
        throw new IllegalStateException("injected fault");
    };
    private final SpyProcessor returningNull = rec -> {
        faults.incrementAndGet();
        return null;
    };

    /**
     * Registers every Probe of the Module again, with each of its processors replaced by what {@code entry} makes at
     * ENTER and {@code exit} at the other stages.
     */
    private void startWithProcessors(UnaryOperator<SpyProcessor> entry, UnaryOperator<SpyProcessor> exit) {
        start();
        List<String> names = new ArrayList<String>();
        for (String name : f.sdefs().keySet()) {
            if (name.startsWith("SPRING_RETRY_") || name.startsWith("FW_RETRY_")) {
                names.add(name);
            }
        }
        assertEquals(3, names.size());
        for (String name : names) {
            SpyDefinition sdef = f.sdefs().get(name);
            f.agent().getSpyLib().add(sdef.mapProcessors(
                p -> sdef.getProcessors(SpyLib.ON_ENTER).contains(p) ? entry.apply(p) : exit.apply(p)));
        }
    }

    /** Whether the processor is the first of its stage. */
    private boolean first(SpyProcessor processor) {
        for (SpyDefinition sdef : f.sdefs().values()) {
            for (int stage : new int[]{SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT}) {
                if (sdef.getProcessors(stage).indexOf(processor) == 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private void assertThrowsSame(Throwable expected, Callable<Object> call) {
        try {
            call.call();
            fail("no exception");
        } catch (Exception e) {
            Throwable t = e;
            while (t != expected && t.getCause() != null) {
                t = t.getCause();
            }
            assertSame(expected, t);
        }
    }

    /** One operation of each kind, with a result and with an exception, in a Span and outside one. */
    private void assertCallsUnchanged() {
        IllegalStateException failure = new IllegalStateException("application");
        Callable<Object> calls = () -> {
            for (boolean current : new boolean[]{false, true}) {
                assertEquals("done", call("retry", current, "op", 2, failure));
                assertThrowsSame(failure, () -> call("retry", current, "op", 3, failure));
                assertEquals("recovered", call("recover", current, "op", failure));
                assertThrowsSame(failure, () -> call("stateful", current, "op", 1, failure));
            }
            assertEquals("done", call("framework", "op", 2, failure));
            assertEquals("done", call("lambda", 0, failure));
            assertThrowsSame(failure, () -> call("framework", "op", 3, failure));
            assertEquals("done", call("nested", "outer", 1, "inner", 1, failure));
            assertEquals("done", call("deep", 18, 3, failure));
            return null;
        };
        try {
            calls.call();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        out.clear();
        app.call(APP, "traced", calls);
    }

    /** No frame of an operation outlives it. */
    private void assertStackEmpty() {
        assertTrue(f.module(SpringResilienceModule.class).idle());
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() {
        startWithProcessors(p -> throwing, p -> throwing);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertStackEmpty();
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() {
        startWithProcessors(p -> returningNull, p -> returningNull);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertStackEmpty();
    }

    @Test
    public void processorsThatFailAfterTheirWorkLeaveTheStackEmpty() {
        UnaryOperator<SpyProcessor> failingAfter = p -> rec -> throwing.process(p.process(rec));
        startWithProcessors(failingAfter, failingAfter);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertStackEmpty();
    }

    @Test
    public void exitProcessorsThatDropTheRecordAfterTheirWorkLeaveTheStackEmpty() {
        // at entry a dropped record has no exit: the Module's entry processors never return null
        startWithProcessors(p -> p, p -> rec -> returningNull.process(p.process(rec)));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertStackEmpty();
    }

    @Test
    public void exitProcessorsAfterTheFirstThatThrowLeaveTheStackEmpty() {
        // the frame is popped first
        startWithProcessors(p -> p, p -> first(p) ? p : throwing);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertStackEmpty();
    }

    @Test
    public void theModulesOwnProcessorsLeaveTheStackEmpty() {
        start();
        assertCallsUnchanged();
        assertStackEmpty();
        assertNoSpyErrors();
    }
}
