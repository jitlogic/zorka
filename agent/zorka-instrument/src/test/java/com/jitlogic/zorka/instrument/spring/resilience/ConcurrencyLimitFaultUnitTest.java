package com.jitlogic.zorka.instrument.spring.resilience;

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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Whatever the {@code @ConcurrencyLimit} processors do, the limited calls return and throw what they did. */
public class ConcurrencyLimitFaultUnitTest extends ConcurrencyLimitTestBase {

    private final AtomicInteger faults = new AtomicInteger();

    private final SpyProcessor throwing = rec -> {
        faults.incrementAndGet();
        throw new IllegalStateException("injected fault");
    };
    private final SpyProcessor returningNull = rec -> {
        faults.incrementAndGet();
        return null;
    };

    /** Has an {@code identifier} that is no String. */
    public static final class Odd {
        private final Object identifier = 42;
    }

    private static List<String> probes(Iterable<String> sdefs) {
        List<String> names = new ArrayList<String>();
        for (String name : sdefs) {
            if (name.startsWith("FW_LIMIT_")) {
                names.add(name);
            }
        }
        assertEquals(2, names.size());
        return names;
    }

    /** Registers the Probes again, with their processors replaced by what {@code wrap} makes of them. */
    private void startWithProcessors(UnaryOperator<SpyProcessor> entry, UnaryOperator<SpyProcessor> exit) {
        start();
        SpyLib spy = f.agent().getSpyLib();
        for (String name : probes(f.sdefs().keySet())) {
            SpyDefinition sdef = f.sdefs().get(name);
            spy.add(spy.instance(sdef.getName())
                .onEnter(args(sdef, SpyLib.ON_ENTER, entry))
                .onReturn(args(sdef, SpyLib.ON_RETURN, exit))
                .onError(args(sdef, SpyLib.ON_ERROR, exit))
                .onSubmit(args(sdef, SpyLib.ON_SUBMIT, exit))
                .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0])));
        }
    }

    private static SpyDefArg[] args(SpyDefinition sdef, int stage, UnaryOperator<SpyProcessor> wrap) {
        List<SpyDefArg> args = new ArrayList<SpyDefArg>(sdef.getProbes(stage));
        for (SpyProcessor processor : sdef.getProcessors(stage)) {
            args.add(wrap.apply(processor));
        }
        return args.toArray(new SpyDefArg[0]);
    }

    /** A call that is admitted, one whose body throws, one that waits and one that is rejected. */
    private void assertCallsUnchanged() {
        IllegalStateException failure = new IllegalStateException("application");
        Callable<Object> done = () -> "done";
        Object throttle = call("throttle", 1, "com.example.LimitTarget.slow");
        assertEquals("done", call("limited", throttle, done));
        try {
            call("limited", throttle, (Callable<Object>) () -> {
                throw failure;
            });
            fail("no exception");
        } catch (RuntimeException e) {
            Throwable t = e;
            while (t != failure && t.getCause() != null) {
                t = t.getCause();
            }
            assertSame(failure, t);
        }
        assertEquals("done", call("afterWait", throttle, 1L, done));
        try {
            call("whileTaken", call("rejectingThrottle", 1, "com.example.LimitTarget.slowOrReject"), done);
            fail("not rejected");
        } catch (RuntimeException e) {
            Throwable t = e;
            while (t.getCause() != null && !t.getClass().getName().endsWith("InvocationRejectedException")) {
                t = t.getCause();
            }
            assertEquals("org.springframework.resilience.InvocationRejectedException", t.getClass().getName());
        }
        call("unnamed", 1);
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() {
        startWithProcessors(p -> throwing, p -> throwing);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() {
        startWithProcessors(p -> returningNull, p -> returningNull);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
    }

    @Test
    public void processorsThatFailAfterTheirWorkLeaveTheCallsUnchanged() {
        UnaryOperator<SpyProcessor> failingAfter = p -> rec -> {
            Map<String, Object> result = p.process(rec);
            return throwing.process(result != null ? result : rec);
        };
        startWithProcessors(failingAfter, failingAfter);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
    }

    @Test
    public void anUnexpectedObjectInPlaceOfTheThrottleIsLeftAlone() {
        start();
        for (Object unexpected : new Object[]{null, "string", new Odd()}) {
            for (String name : probes(f.sdefs().keySet())) {
                Map<String, Object> rec = new HashMap<String, Object>();
                rec.put("THIS", unexpected);
                rec.put("ERR", unexpected);
                f.run(name, new HashMap<String, Object>(rec), SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
                f.run(name, new HashMap<String, Object>(rec), SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);
            }
        }
        assertNoSpyErrors();
        assertEquals("[]", com.jitlogic.zorka.instrument.test.support.GaugeScrape
            .containing(scrape.collected(), "concurrency_limit").toString());
    }

    @Test
    public void theModulesOwnProcessorsRaiseNoErrors() {
        start();
        assertCallsUnchanged();
        assertNoSpyErrors();
    }
}
