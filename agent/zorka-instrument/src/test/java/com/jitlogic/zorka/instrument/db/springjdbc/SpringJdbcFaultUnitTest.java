package com.jitlogic.zorka.instrument.db.springjdbc;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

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

    /**
     * Registers every Probe of the Module again, with each of its processors replaced by what {@code entry} makes at
     * ENTER and {@code exit} at the other stages.
     */
    private void startWithProcessors(UnaryOperator<SpyProcessor> entry, UnaryOperator<SpyProcessor> exit) {
        start();
        assertEquals(28, probes().size());
        for (String name : probes()) {
            SpyDefinition sdef = f.sdefs().get(name);
            f.agent().getSpyLib().add(sdef.mapProcessors(
                p -> sdef.getProcessors(SpyLib.ON_ENTER).contains(p) ? entry.apply(p) : exit.apply(p)));
        }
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
