package com.jitlogic.zorka.instrument.db.mybatis;

import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static com.jitlogic.zorka.instrument.test.support.FaultKit.wrapped;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Faults in the Probe of {@code db/mybatis}: processors that throw or return null. Every call keeps its result or its
 * exception and no frame of JDBC's logical operation stays open. {@code FaultInjectionUnitTest} runs the chains on
 * values of unexpected types.
 */
public class MybatisFaultUnitTest extends MybatisTestBase {

    private final AtomicInteger faults = new AtomicInteger();

    private final SpyProcessor throwing = rec -> {
        faults.incrementAndGet();
        throw new IllegalStateException("injected fault");
    };
    private final SpyProcessor returningNull = rec -> {
        faults.incrementAndGet();
        return null;
    };

    /** Registers the Probe again, with each of its processors replaced by what {@code wrap} makes. */
    private void startWithProcessors(Function<SpyProcessor, SpyProcessor> entry,
                                     Function<SpyProcessor, SpyProcessor> exit) {
        start();
        SpyLib spy = f.agent().getSpyLib();
        assertEquals(Arrays.asList("MYBATIS_EXECUTOR"), probes());
        SpyDefinition sdef = f.sdefs().get("MYBATIS_EXECUTOR");
        spy.add(spy.instance(sdef.getName())
            .guard(sdef.getGuard())
            .onEnter(wrapped(sdef, SpyLib.ON_ENTER, entry))
            .onReturn(wrapped(sdef, SpyLib.ON_RETURN, exit))
            .onError(wrapped(sdef, SpyLib.ON_ERROR, exit))
            .onSubmit(wrapped(sdef, SpyLib.ON_SUBMIT, exit))
            .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0])));
    }

    /** One call of each method, with a result and with an exception; then JDBC outside any statement. */
    private void assertCallsUnchanged() {
        IllegalStateException failure = new IllegalStateException("application");
        for (String kind : new String[]{"base", "cached", "proxied"}) {
            Object working = executor(kind, () -> {
                jdbc();
                return 1;
            });
            List<Object> rows = new ArrayList<Object>();
            Object querying = executor(kind, () -> rows);
            Object streaming = executor(kind, () -> null);
            Object failing = executor(kind, () -> {
                throw failure;
            });
            assertEquals(1, mybatis("call", working, "update", statement("a.b")));
            assertSame(rows, mybatis("call", querying, "query", statement("a.b")));
            assertNull(mybatis("call", streaming, "queryCursor", statement("a.b")));
            for (String method : new String[]{"update", "query", "queryCursor"}) {
                try {
                    mybatis("call", failing, method, statement("a.b"));
                    fail("no exception");
                } catch (IllegalStateException e) {
                    assertSame(failure, e);
                }
            }
        }
        assertEquals(0, frames());
        out.clear();
        jdbc();
        assertEquals(describe(), Arrays.<Object>asList((Object) null), statementIds());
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
    public void processorsThatFailAfterTheirWorkLeaveNoState() {
        startWithProcessors(p -> rec -> throwing.process(p.process(rec)), p -> rec -> throwing.process(p.process(rec)));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
    }

    @Test
    public void exitProcessorsThatDropTheRecordAfterTheirWorkLeaveNoState() {
        // at entry a dropped record has no exit: the Module's entry processors never return null
        startWithProcessors(p -> p, p -> rec -> returningNull.process(p.process(rec)));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
    }

    @Test
    public void theModulesOwnProcessorsLeaveNoState() {
        start();
        assertCallsUnchanged();
        assertNoSpyErrors();
    }
}
