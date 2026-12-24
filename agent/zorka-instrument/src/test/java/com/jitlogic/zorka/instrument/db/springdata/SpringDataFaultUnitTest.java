package com.jitlogic.zorka.instrument.db.springdata;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Whatever the Module's processors do, the application's calls return and throw what they did. */
public class SpringDataFaultUnitTest extends SpringDataTestBase {

    private static final String AGGREGATES = "com.example.springdataapp.AggregateScenarios";
    private static final String REST = "com.example.springdataapp.RestScenarios";

    private final AtomicInteger faults = new AtomicInteger();

    private final SpyProcessor throwing = rec -> {
        faults.incrementAndGet();
        throw new IllegalStateException("injected fault");
    };

    /** What the application sees of every kind of call. */
    private String outcomes() {
        StringBuilder sb = new StringBuilder();
        IllegalStateException failure = new IllegalStateException("application");
        for (String method : new String[]{"findByName", "findLater", "findSuspended"}) {
            for (String query : new String[]{null, "PartTreeJpaQuery"}) {
                sb.append(repository(method, query, () -> "result")).append('\n');
                sb.append(thrown(() -> repository(method, query, () -> {
                    throw failure;
                }))).append('\n');
            }
        }
        sb.append(app.call(APP, "call3", "findLater", false, (Callable<?>) () -> "result")).append('\n'); // 3.x invoker
        for (String signature : new String[]{"save Object", "findById Object Class"}) {
            sb.append(app.call(AGGREGATES, "run", signature, (Runnable) () -> { }) != null).append('\n');
            sb.append(thrown(() -> app.call(AGGREGATES, "run", signature, (Runnable) () -> {
                throw failure;
            }))).append('\n');
        }
        sb.append(app.call(REST, "resolves")).append('\n');
        return sb.toString();
    }

    private static String thrown(Runnable call) {
        try {
            call.run();
            return "nothing";
        } catch (RuntimeException e) {
            return e.toString();
        }
    }

    /** Registers every Probe of the Module again, each processor replaced by what {@code wrap} makes of it. */
    private void unchangedWith(Function<SpyProcessor, SpyProcessor> wrap) {
        start();
        String expected = outcomes();
        assertTrue(expected, expected.contains("application") && expected.endsWith("true\n"));
        List<SpyDefinition> faulty = new ArrayList<SpyDefinition>();
        for (String name : probes()) {
            faulty.add(f.sdefs().get(name).mapProcessors(wrap::apply));
        }
        assertEquals("Probes", 6, faulty.size());
        f.agent().getSpyLib().add(faulty.toArray(new SpyDefinition[0]));

        assertEquals(expected, outcomes());
        assertTrue("the faulty processors ran", faults.get() > 0);
        assertNoStateLeft();
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() {
        unchangedWith(p -> throwing);
    }

    @Test
    public void processorsThatDropTheRecordLeaveTheCallsUnchanged() {
        unchangedWith(p -> rec -> {
            faults.incrementAndGet();
            return null;
        });
    }

    @Test
    public void processorsThatFailAfterTheirWorkLeaveNoState() {
        unchangedWith(p -> rec -> {
            p.process(rec);
            return throwing.process(rec);
        });
    }
}
