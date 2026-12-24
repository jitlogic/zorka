package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.instrument.annotations.SharedMetrics.Kind;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/** Metrics by name, shared between methods, in the metric store of an agent. */
public class SharedMetricsUnitTest {

    private static final List<String> NONE = Collections.emptyList();

    private InstrumentFixture f;
    private ModuleContext ctx;
    private SharedMetrics metrics;

    @Before
    public void setUp() {
        f = InstrumentFixture.builder().modules("jvm").start();
        ctx = f.slots().get(f.slots().size() - 1).context();
        metrics = new SharedMetrics(ctx, ctx.metrics(), 2);
    }

    @After
    public void tearDown() {
        f.close();
    }

    private String refusal(Kind kind, String name, String unit, String family, List<String> labels) {
        try {
            metrics.declare(kind, name, unit, family, labels);
            fail("not refused");
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    @Test
    public void equalDeclarationsShareTheMetricAndItsLimits() {
        SharedMetrics.Metric a = metrics.declare(Kind.COUNTER, "app.a", "1", "app.a", Arrays.asList("x", "y"));
        SharedMetrics.Metric b = metrics.declare(Kind.COUNTER, "app.a", "1", "app.a", Arrays.asList("x", "y"));
        assertSame(a, b);
        assertNotNull(a.counter);
        assertEquals("one", a.limits[0].limit("one"));
        assertEquals("two", b.limits[0].limit("two"));
        assertEquals("_OTHER", a.limits[0].limit("three"));
        assertEquals("each label counts on its own", "three", a.limits[1].limit("three"));
    }

    @Test
    public void otherNamesAreOtherMetrics() {
        assertNotSame(metrics.declare(Kind.GAUGE, "app.a", "1", "app.a", NONE).gauge,
            metrics.declare(Kind.GAUGE, "app.b", "1", "app.b", NONE).gauge);
    }

    @Test
    public void differentDeclarationIsRefusedWithTheDifferenceAndTheFirstStays() {
        SharedMetrics.Metric first = metrics.declare(Kind.COUNTER, "app.a", "1", "app.a", Arrays.asList("x"));
        assertEquals("metric 'app.a' is already declared elsewhere as @Counter, not @Gauge",
            refusal(Kind.GAUGE, "app.a", "1", "app.a", Arrays.asList("x")));
        assertEquals("metric 'app.a' is already declared elsewhere with unit '1', not 'By'",
            refusal(Kind.COUNTER, "app.a", "By", "app.a", Arrays.asList("x")));
        assertEquals("metric 'app.a' is already declared elsewhere with family 'app.a', not 'b', with labels [x], not [x, y]",
            refusal(Kind.COUNTER, "app.a", "1", "b", Arrays.asList("x", "y")));
        assertSame(first, metrics.declare(Kind.COUNTER, "app.a", "1", "app.a", Arrays.asList("x")));
    }

    @Test
    public void metricOfTheAgentIsNotTouched() {
        ctx.metrics().gauge("agent.metric", "1", null);
        String refused = "the agent has another metric of the name 'agent.metric'";
        assertEquals(refused, refusal(Kind.COUNTER, "agent.metric", "1", "agent.metric", NONE));
        long errors = f.configErrors();
        assertEquals("remembered", refused, refusal(Kind.COUNTER, "agent.metric", "1", "agent.metric", NONE));
        assertEquals("the store is asked once", errors, f.configErrors());
    }

    @Test
    public void equalMetricOfTheAgentIsShared() {
        ctx.metrics().counter("agent.shared", "1", "agent.shared");
        assertNotNull(metrics.declare(Kind.COUNTER, "agent.shared", "1", "agent.shared", NONE).counter);
    }

    @Test
    public void nameThatIsTheSameInPrometheusIsRefusedAlsoForMetricsOfTheAgent() {
        ctx.metrics().call("agent.calls.duration", "s", null);
        String agents = "the metric 'agent.calls.duration' already has this name in Prometheus";
        assertEquals(agents, refusal(Kind.TIMED, "agent_calls.duration", "s", "a", NONE));
        assertEquals(agents, refusal(Kind.GAUGE, "agent.calls.duration.seconds.sum", "{x}", "b", NONE));
        long errors = f.configErrors();
        assertNotNull(metrics.declare(Kind.GAUGE, "agent.calls.duration.seconds.min", "{x}", "c", NONE).gauge);

        metrics.declare(Kind.COUNTER, "app.a", "1", "app.a", NONE);
        assertEquals("the metric 'app.a' already has this name in Prometheus",
            refusal(Kind.COUNTER, "app_a", "1", "app_a", NONE));
        assertNotNull("another unit, another name", metrics.declare(Kind.COUNTER, "app_a", "By", "app_a", NONE).counter);
        assertEquals("never reached the store", errors, f.configErrors());
    }
}
