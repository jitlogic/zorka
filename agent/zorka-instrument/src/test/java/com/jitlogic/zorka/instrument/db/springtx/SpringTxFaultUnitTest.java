package com.jitlogic.zorka.instrument.db.springtx;

import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Whatever the Module's processors do, the application's completions return and throw what they did. */
public class SpringTxFaultUnitTest extends SpringTxTestBase {

    private final AtomicInteger faults = new AtomicInteger();

    private final SpyProcessor throwing = rec -> {
        faults.incrementAndGet();
        throw new IllegalStateException("injected fault");
    };
    private final SpyProcessor returningNull = rec -> {
        faults.incrementAndGet();
        return null;
    };

    /** Registers every Probe of the Module again, with each of its processors replaced by what {@code wrap} makes. */
    private void startWithProcessors(Function<SpyProcessor, SpyProcessor> entry,
                                     Function<SpyProcessor, SpyProcessor> exit) {
        start();
        SpyLib spy = f.agent().getSpyLib();
        List<SpyDefinition> sdefs = new ArrayList<SpyDefinition>();
        for (String name : probes()) {
            sdefs.add(f.sdefs().get(name));
        }
        assertEquals(4, sdefs.size());
        for (SpyDefinition sdef : sdefs) {
            SpyDefinition wrapped = spy.instance(sdef.getName())
                .onEnter(wrapped(sdef, SpyLib.ON_ENTER, entry))
                .onReturn(wrapped(sdef, SpyLib.ON_RETURN, exit))
                .onError(wrapped(sdef, SpyLib.ON_ERROR, exit))
                .onSubmit(wrapped(sdef, SpyLib.ON_SUBMIT, exit))
                .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0]));
            spy.add(sdef.getGuard() != null ? wrapped.guard(sdef.getGuard()) : wrapped);
        }
    }

    private static SpyDefArg[] wrapped(SpyDefinition sdef, int stage, Function<SpyProcessor, SpyProcessor> wrap) {
        List<SpyDefArg> args = new ArrayList<SpyDefArg>(sdef.getProbes(stage));
        for (SpyProcessor p : sdef.getProcessors(stage)) {
            args.add(wrap.apply(p));
        }
        return args.toArray(new SpyDefArg[0]);
    }

    private void assertThrowsSame(RuntimeException expected, Runnable call) {
        try {
            call.run();
            fail("no exception");
        } catch (RuntimeException e) {
            assertSame(expected, e);
        }
    }

    /** One call of each Probe, with a result and with an exception, in a Span and outside one. */
    private void assertCallsUnchanged() {
        IllegalStateException failure = new IllegalStateException("application");
        Runnable calls = () -> {
            for (String kind : new String[]{"datasource", "jdbc"}) {
                assertNull(call("commit", kind, null, false));
                assertThrowsSame(failure, () -> call("commit", kind, failure, false));
                assertThrowsSame(failure, () -> call("commit", kind, failure, true));
                assertNull(call("rollback", kind, null));
                assertThrowsSame(failure, () -> call("rollback", kind, failure));
                assertNull(call("commitRollbackOnly", kind));
            }
            Runnable rollingBack = () -> call("rollback", "datasource", null);
            for (int arguments : new int[]{2, 3}) {
                assertNull(call("intercept", arguments, failure, rollingBack));
                assertThrowsSame(failure, () -> call("intercept", arguments, failure, (Runnable) () -> {
                    throw failure;
                }));
            }
            assertThrowsSame(failure, () -> call("template", failure));
            IllegalArgumentException rollback = new IllegalArgumentException("rollback");
            assertThrowsSame(rollback, () -> call("template", failure, rollback));
            assertThrowsSame(rollback, () -> call("commit", "datasource", failure, true, rollback));
        };
        calls.run();
        out.clear();
        app.call(APP, "traced", (java.util.concurrent.Callable<Object>) () -> {
            calls.run();
            return null;
        });
    }

    /** The next rollback of the thread has no cause. */
    private void assertNoCauseLeft() {
        assertNull(f.module(SpringTxModule.class).currentCause());
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() {
        startWithProcessors(p -> throwing, p -> throwing);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertNoCauseLeft();
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() {
        startWithProcessors(p -> returningNull, p -> returningNull);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertNoCauseLeft();
    }

    @Test
    public void processorsThatFailAfterTheirWorkLeaveNoCause() {
        startWithProcessors(p -> rec -> throwing.process(p.process(rec)), p -> rec -> throwing.process(p.process(rec)));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertNoCauseLeft();
    }

    @Test
    public void exitProcessorsThatDropTheRecordAfterTheirWorkLeaveNoCause() {
        // at entry a dropped record has no exit: the Module's entry processors never return null
        startWithProcessors(p -> p, p -> rec -> returningNull.process(p.process(rec)));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertNoCauseLeft();
    }

    @Test
    public void theModulesOwnProcessorsLeaveNoCause() {
        start();
        assertCallsUnchanged();
        assertNoCauseLeft();
        assertNoSpyErrors();
    }
}
