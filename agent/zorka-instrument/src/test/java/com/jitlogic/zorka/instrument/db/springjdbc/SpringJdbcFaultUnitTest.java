package com.jitlogic.zorka.instrument.db.springjdbc;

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
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Whatever the Module's processors do, the application's calls return and throw what they did. */
public class SpringJdbcFaultUnitTest extends SpringJdbcTestBase {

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
        assertEquals(28, sdefs.size());
        for (SpyDefinition sdef : sdefs) {
            SpyDefinition wrapped = spy.instance(sdef.getName())
                .onEnter(wrapped(sdef, SpyLib.ON_ENTER, entry))
                .onReturn(wrapped(sdef, SpyLib.ON_RETURN, exit))
                .onError(wrapped(sdef, SpyLib.ON_ERROR, exit))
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

    /** One call of each API, with a result and with an exception. */
    private void assertCallsUnchanged() {
        IllegalStateException failure = new IllegalStateException("application");
        for (String[] op : new String[][]{{"JdbcTemplate", "update"}, {"NamedParameterJdbcTemplate", "query"},
            {"JdbcClient", "single"}, {"JdbcClient", "update"}, {"JdbcClient", "batch.update"}}) {
            assertEquals(op[1], call("run", op[0], op[1], source, null));
            try {
                call("run", op[0], op[1], source, failure);
                fail("no exception");
            } catch (RuntimeException e) {
                assertSame(failure, e);
            }
        }
        assertEquals("query", call("callback", source));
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
    public void processorsThatFailAfterTheirWorkLeaveNoFrame() {
        startWithProcessors(p -> rec -> throwing.process(p.process(rec)), p -> rec -> throwing.process(p.process(rec)));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertNoOperationLeft();
    }

    @Test
    public void exitProcessorsThatDropTheRecordAfterTheirWorkLeaveNoFrame() {
        // at entry a dropped record has no exit: the Module's entry processors never return null
        startWithProcessors(p -> p, p -> rec -> returningNull.process(p.process(rec)));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertNoOperationLeft();
    }
}
