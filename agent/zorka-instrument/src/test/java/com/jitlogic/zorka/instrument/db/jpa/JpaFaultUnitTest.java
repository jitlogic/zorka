package com.jitlogic.zorka.instrument.db.jpa;

import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Whatever the Module's processors do, the application's calls return and throw what they did. */
public class JpaFaultUnitTest extends JpaTestBase {

    private static final String HIBERNATE = "com.example.jpaapp.HibernateScenarios";

    private static final String[] OPS = {
        "find", "getReference", "persist", "merge", "remove", "refresh", "lock", "flush"};

    private final AtomicInteger faults = new AtomicInteger();

    private final SpyProcessor throwing = rec -> {
        faults.incrementAndGet();
        throw new IllegalStateException("injected fault");
    };
    private final SpyProcessor returningNull = rec -> {
        faults.incrementAndGet();
        return null;
    };

    private Object source;

    private void startApplication() {
        start();
        source = source("pool", URL);
    }

    /** Registers every Probe of the Module again, with each of its processors replaced by what {@code wrap} makes. */
    private void startWithProcessors(Function<SpyProcessor, SpyProcessor> entry,
                                     Function<SpyProcessor, SpyProcessor> exit) {
        startApplication();
        SpyLib spy = f.agent().getSpyLib();
        List<SpyDefinition> sdefs = new ArrayList<SpyDefinition>();
        for (String name : probes()) {
            sdefs.add(f.sdefs().get(name));
        }
        assertEquals(15, sdefs.size());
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

    private Object hibernate(String method, Object... args) {
        return app.call(HIBERNATE, method, args);
    }

    private void assertThrowsSame(RuntimeException expected, Runnable call) {
        try {
            call.run();
            fail("no exception");
        } catch (RuntimeException e) {
            assertSame(expected, e);
        }
    }

    /** One call of each Probe, with a result and, where the method can fail, with an exception. */
    private void assertCallsUnchanged() {
        IllegalStateException failure = new IllegalStateException("application");
        for (String ns : new String[]{"jakarta", "javax"}) {
            Object entities = call("entities", ns, source, null);
            Object failing = call("entities", ns, source, failure);
            for (String op : OPS) {
                Object expected = "find".equals(op) || "getReference".equals(op) ? "1"
                    : "merge".equals(op) ? "e" : null;
                assertEquals(ns + " " + op, expected, call("run", ns, entities, op));
                assertThrowsSame(failure, () -> call("run", ns, failing, op));
            }
            for (String kind : new String[]{"optimistic", "pessimistic", "timeout"}) {
                for (int constructor = 0; constructor < 6; constructor++) {
                    assertNotNull(call("lockException", ns, kind, constructor, failure));
                }
            }
        }
        assertNotNull(call("applicationLockException", failure, true));

        for (String kind : new String[]{"session", "stateless", "unreadable"}) {
            Object session = hibernate("open", kind);
            hibernate("work", session, 2, 1, 1, 3);
            assertEquals(true, traced(() -> hibernate("close", session)));
        }

        Map<String, Object> none = Collections.<String, Object>emptyMap();
        assertNull(hibernate("flush", "unit", none, null));
        assertThrowsSame(failure, () -> hibernate("flush", "unit", none, failure));
    }

    /** The next statement of the thread is in no operation. */
    private void assertNoOperationLeft() {
        out.clear();
        call("sql", source);
        TraceRecord last = out.get(out.size() - 1);
        assertNull(describe(), attr(last, "jpa.operation"));
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() {
        startWithProcessors(p -> throwing, p -> throwing);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertNoOperationLeft();
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() {
        startWithProcessors(p -> returningNull, p -> returningNull);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertNoOperationLeft();
    }

    @Test
    public void processorsThatFailAfterTheirWorkLeaveNoState() {
        startWithProcessors(p -> rec -> throwing.process(p.process(rec)), p -> rec -> throwing.process(p.process(rec)));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertNoOperationLeft();
    }

    @Test
    public void exitProcessorsThatDropTheRecordAfterTheirWorkLeaveNoState() {
        // at entry a dropped record has no exit: the Module's entry processors never return null
        startWithProcessors(p -> p, p -> rec -> returningNull.process(p.process(rec)));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertNoOperationLeft();
    }

    @Test
    public void theModulesOwnProcessorsLeaveNoState() {
        startApplication();
        assertCallsUnchanged();
        assertNoOperationLeft();
        assertEquals(0, f.module(JpaModule.class).hibernate.sessions());
        assertNoSpyErrors();
    }
}
