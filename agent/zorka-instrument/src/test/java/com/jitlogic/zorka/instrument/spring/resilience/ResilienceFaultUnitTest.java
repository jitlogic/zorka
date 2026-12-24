package com.jitlogic.zorka.instrument.spring.resilience;

import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyMatcher;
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
     * Registers every Probe of the Module again, with its processors replaced by what {@code entry} and
     * {@code exit} make of those of a stage.
     */
    private void startWithProcessors(UnaryOperator<List<SpyProcessor>> entry,
                                     UnaryOperator<List<SpyProcessor>> exit) {
        start();
        SpyLib spy = f.agent().getSpyLib();
        List<SpyDefinition> sdefs = new ArrayList<SpyDefinition>();
        for (String name : f.sdefs().keySet()) {
            if (name.startsWith("SPRING_RETRY_") || name.startsWith("FW_RETRY_")) {
                sdefs.add(f.sdefs().get(name));
            }
        }
        assertEquals(3, sdefs.size());
        for (SpyDefinition sdef : sdefs) {
            SpyDefinition wrapped = spy.instance(sdef.getName())
                .onEnter(args(sdef, SpyLib.ON_ENTER, entry))
                .onReturn(args(sdef, SpyLib.ON_RETURN, exit))
                .onError(args(sdef, SpyLib.ON_ERROR, exit))
                .onSubmit(args(sdef, SpyLib.ON_SUBMIT, exit))
                .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0]));
            spy.add(wrapped);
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
        startWithProcessors(each(p -> throwing), each(p -> throwing));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertStackEmpty();
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() {
        startWithProcessors(each(p -> returningNull), each(p -> returningNull));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertStackEmpty();
    }

    @Test
    public void processorsThatFailAfterTheirWorkLeaveTheStackEmpty() {
        UnaryOperator<SpyProcessor> failingAfter = p -> rec -> throwing.process(p.process(rec));
        startWithProcessors(each(failingAfter), each(failingAfter));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertStackEmpty();
    }

    @Test
    public void exitProcessorsThatDropTheRecordAfterTheirWorkLeaveTheStackEmpty() {
        // at entry a dropped record has no exit: the Module's entry processors never return null
        startWithProcessors(each(p -> p), each(p -> rec -> returningNull.process(p.process(rec))));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertStackEmpty();
    }

    @Test
    public void exitProcessorsAfterTheFirstThatThrowLeaveTheStackEmpty() {
        // the frame is popped first
        startWithProcessors(each(p -> p), processors -> {
            for (int i = 1; i < processors.size(); i++) {
                processors.set(i, throwing);
            }
            return processors;
        });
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
