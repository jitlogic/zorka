package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.core.metrics.CallCell;
import com.jitlogic.zorka.core.metrics.MetricDefinition;
import com.jitlogic.zorka.core.metrics.MetricKind;
import com.jitlogic.zorka.core.metrics.MetricStore;
import com.jitlogic.zorka.core.metrics.Series;
import com.jitlogic.zorka.core.metrics.StoredCall;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** {@code asyncEnd} marks the record with the error of the Span it ended, for a {@code callStats} after it. */
public class AsyncEndErrorUnitTest extends AsyncSpanTestBase {

    private StoredCall metric;

    @Before
    public void setUpStats() throws Exception {
        MetricStore store = new MetricStore(() -> 1000);
        metric = (StoredCall) store.declare(new MetricDefinition(MetricKind.CALL, "t.duration", "s", null,
                new String[]{"a", "b"}), null);

        spy.add(spy.instance("endStats")
                .onEnter(spy.fetchArg("KEY", 1), spy.fetchArg("ERR", 2),
                        tracer.asyncGet("KEY", "a", "A"), tracer.asyncGet("KEY", "b", "B"),
                        tracer.asyncEnd("KEY", "ERR"),
                        spy.callStats(metric, Tracer.ASYNC_DURATION, "A", "B"))
                .include(spy.byMethod(FIX, "endStats")));
        spy.add(spy.instance("endPreset")
                .onEnter(spy.fetchArg("KEY", 1), spy.fetchArg("ERR", 2), spy.put(Spy.ERROR_TYPE, "rejected"),
                        tracer.asyncGet("KEY", "a", "A"), tracer.asyncGet("KEY", "b", "B"),
                        tracer.asyncEnd("KEY", "ERR"),
                        spy.callStats(metric, Tracer.ASYNC_DURATION, "A", "B"))
                .include(spy.byMethod(FIX, "endPreset")));
        fx = instantiate(agentInstance.getClassTransformer(), FIX);
    }

    private Object begin() {
        Object key = new Object();
        tracer.asyncSpanBegin("msg", key);
        tracer.asyncSpanAttr(key, "a", "kafka");
        tracer.asyncSpanAttr(key, "b", "orders");
        return key;
    }

    private List<String> series() {
        List<String> r = new ArrayList<String>();
        for (Series<CallCell> s : metric.series()) {
            r.add(String.join("/", s.labelValues()) + "|" + s.errorType() + "|" + s.cell().count());
        }
        return r;
    }

    @Test
    public void throwableErrorGivesTheClassNameAsErrorType() throws Exception {
        Object key = begin();

        invoke(fx, "endStats", key, new IllegalStateException("boom"));

        assertEquals(List.of("kafka/orders|java.lang.IllegalStateException|1"), series());
    }

    @Test
    public void errorThatIsNotAThrowableLeavesTheTypeToTheProbe() throws Exception {
        Object key = begin();

        invoke(fx, "endStats", key, "rejected");

        assertEquals(List.of("kafka/orders|_OTHER|1"), series());
    }

    @Test
    public void presetErrorTypeIsKeptForANonThrowableError() throws Exception {
        Object key = begin();

        invoke(fx, "endPreset", key, "rejected");

        assertEquals(List.of("kafka/orders|rejected|1"), series());
    }

    @Test
    public void noErrorGivesNoErrorType() throws Exception {
        Object key = begin();

        invoke(fx, "endStats", key, null);

        assertEquals(List.of("kafka/orders|null|1"), series());
    }

    @Test
    public void booleanFalseIsNotAnError() throws Exception {
        Object key = begin();

        invoke(fx, "endStats", key, Boolean.FALSE);

        assertEquals(List.of("kafka/orders|null|1"), series());
    }

    @Test
    public void secondEndOnTheSameKeyRecordsNothing() throws Exception {
        Object key = begin();
        invoke(fx, "endStats", key, new IllegalStateException("boom"));

        invoke(fx, "endStats", key, new IllegalStateException("again"));

        assertEquals(List.of("kafka/orders|java.lang.IllegalStateException|1"), series());
    }

    @Test
    public void spanThatWasNeverBegunRecordsNothing() throws Exception {
        invoke(fx, "endStats", new Object(), new IllegalStateException("boom"));

        assertTrue(series().isEmpty());
    }

    @Test
    public void theEndedSpanIsEmittedWithItsError() throws Exception {
        Object key = begin();
        invoke(fx, "endStats", key, new IllegalStateException("boom"));

        assertEquals(1, out.size());
        assertNotNull(out.get(0).getException());
    }
}
