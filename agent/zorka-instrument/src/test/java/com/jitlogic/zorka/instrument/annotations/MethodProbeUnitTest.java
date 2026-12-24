package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** What no annotated class can bring about: an exit without the entry of its probe, an output that throws. */
public class MethodProbeUnitTest {

    private InstrumentFixture f;
    private GaugeScrape scrape;
    private MetricOutput calls;

    @Before
    public void setUp() {
        scrape = new GaugeScrape();
        f = GaugeScrape.props(InstrumentFixture.builder().modules("jvm", "metrics")).start();
        scrape.attach(f);
        ModuleContext ctx = f.slots().get(f.slots().size() - 1).context();
        SharedMetrics metrics = new SharedMetrics(ctx, ctx.metrics(), 2);
        calls = output(metrics.declare(SharedMetrics.Kind.COUNTER, "app.probe", "1", "app.probe",
            Collections.<String>emptyList()));
    }

    @After
    public void tearDown() throws Exception {
        f.close();
        scrape.close();
    }

    /** @param metric null for an output that throws */
    private static MetricOutput output(SharedMetrics.Metric metric) {
        return new MetricOutput(metric, "ANY", null, new Value.Constant(1L), new MetricOutput.LabelSource[0]);
    }

    private static MethodProbe probe(boolean hasEntry, MetricOutput... metrics) {
        return new MethodProbe(null, 0, hasEntry, hasEntry, false, null, new MethodProbe.SpanAttr[0],
            new MethodProbe.TraceAttr[0], null, metrics, new Value[0]);
    }

    private void assertCalls(int expected) {
        List<String> lines = scrape.collected();
        assertTrue(lines.toString(), lines.contains("app_probe_total " + expected));
    }

    @Test
    public void exitOfAnotherProbeIsNotCounted() {
        MethodProbe entered = probe(true, calls);
        MethodProbe other = probe(true, calls);
        Map<String, Object> record = new HashMap<String, Object>();
        assertSame(record, entered.enter(record));
        assertSame(record, entered.returned(record));
        assertSame(record, other.returned(record));
        assertSame(record, other.failed(record));
        assertCalls(1);
    }

    @Test
    public void exitWithoutAnEntryIsNotCounted() {
        probe(true, calls).returned(new HashMap<String, Object>());
        probe(false, calls).returned(new HashMap<String, Object>());
        assertCalls(1);
    }

    @Test
    public void metricThatFailsStopsNoOther() {
        probe(false, output(null), calls, output(null), calls).returned(new HashMap<String, Object>());
        assertCalls(2);
    }
}
