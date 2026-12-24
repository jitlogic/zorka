package com.jitlogic.zorka.instrument.libs.resilience4j;

import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcDispatchBase;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Module {@code libs/resilience4j} with {@code metrics}, over fakes of the library. */
public abstract class BreakerTestBase extends JdbcDispatchBase {

    static final String APP = "com.example.breakerapp.BreakerScenarios";

    static final String CALLS = "breaker_calls_total";
    static final String TRANSITIONS = "breaker_transitions_total";

    protected final GaugeScrape scrape = new GaugeScrape();

    @Override
    protected String[] prefixes() {
        return new String[]{"com.example.breakerapp.", "io.github.resilience4j."};
    }

    @Override
    protected void configure(InstrumentFixture.Builder builder) {
        GaugeScrape.props(builder).dtrace(true);
    }

    protected void start(String... props) {
        String[] all = new String[props.length + 2];
        all[0] = "modules";
        all[1] = "libs/resilience4j,metrics";
        System.arraycopy(props, 0, all, 2, props.length);
        start(BuiltinModules.catalog(), all);
        scrape.attach(f);
        TracerLib tracer = f.agent().getTracerLib();
        SpyLib spy = f.agent().getSpyLib();
        spy.add(spy.instance("OUTER").onEnter(tracer.begin("outer", 0)).include(spy.byMethod(APP, "traced")));
        MainSubmitter.setTracer(f.agent().getTracer());
    }

    @After
    public void closeScrape() throws Exception {
        MainSubmitter.setTracer(null);
        scrape.close();
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** Runs the body in an {@code outer} Span. @return that Span */
    protected TraceRecord traced(Callable<?> body) {
        out.clear();
        call("traced", body);
        List<TraceRecord> outer = spans("outer");
        assertEquals(describe(), 1, outer.size());
        return outer.get(0);
    }

    /** @return the {@code breaker} Spans in the order they ended */
    protected List<TraceRecord> breakers() {
        return spans("breaker");
    }

    private List<TraceRecord> spans(String type) {
        List<TraceRecord> spans = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if (type.equals(f.symbols().symbolName(r.getTraceId()))) {
                    spans.add(r);
                }
            }
        }
        return spans;
    }

    /** The only {@code breaker} Span, a child of {@code request}. */
    protected TraceRecord onlyBreaker(TraceRecord request) {
        List<TraceRecord> spans = breakers();
        assertEquals(describe(), 1, spans.size());
        assertChildOf(request, spans.get(0));
        return spans.get(0);
    }

    protected static void assertChildOf(TraceRecord parent, TraceRecord child) {
        assertEquals(parent.getMarker().getDstate().getTraceId1(), child.getMarker().getDstate().getTraceId1());
        assertEquals(parent.getMarker().getDstate().getSpanId(), child.getMarker().getDstate().getParentId());
        assertNotEquals(parent.getMarker().getDstate().getSpanId(), child.getMarker().getDstate().getSpanId());
    }

    /** Attributes and error mark of a {@code breaker} Span; {@code errorType} null for one without an error. */
    protected void assertBreaker(TraceRecord span, String name, String state, String outcome, String errorType) {
        assertEquals(describe(), "resilience4j " + name + " " + state + " " + outcome + " " + errorType,
            attr(span, "breaker.system") + " " + attr(span, "breaker.name") + " " + attr(span, "breaker.state")
                + " " + attr(span, "breaker.outcome") + " " + attr(span, "error.type"));
        assertEquals(describe(), errorType != null, span.getMarker().hasFlag(TraceMarker.ERROR_MARK));
        assertEquals("no Call Tree", 0, span.numChildren());
    }

    /** {@code breaker.calls} of a breaker after a collection cycle. */
    protected void assertCounted(String name, int success, int error, int rejected) {
        assertEquals("success error rejected of " + name, success + " " + error + " " + rejected,
            counted(name, "success") + " " + counted(name, "error") + " " + counted(name, "rejected"));
    }

    private int counted(String name, String outcome) {
        return (int) scrape.value(CALLS, "breaker_system=\"resilience4j\"", "breaker_name=\"" + name + "\"",
            "breaker_outcome=\"" + outcome + "\"");
    }

    protected int transitions(String name, String state) {
        return (int) scrape.value(TRANSITIONS, "breaker_system=\"resilience4j\"", "breaker_name=\"" + name + "\"",
            "breaker_state=\"" + state + "\"");
    }

    /** No call is left open on this thread. */
    protected void assertIdle() {
        assertTrue(f.module(Resilience4jModule.class).idle());
    }

    /** The call throws {@code expected}, as it is or as the cause of what the test's loader wraps it in. */
    protected static void assertThrowsSame(Throwable expected, Callable<?> call) {
        Throwable thrown = null;
        try {
            call.call();
        } catch (Throwable t) {
            thrown = t;
        }
        if (thrown == null) {
            fail("no exception");
        }
        while (thrown != expected && thrown.getCause() != null) {
            thrown = thrown.getCause();
        }
        assertSame(expected, thrown);
    }

    /** The breaker refuses the call. */
    protected void assertRejected(Callable<?> call) {
        try {
            call.call();
        } catch (Exception e) {
            assertEquals("io.github.resilience4j.circuitbreaker.CallNotPermittedException",
                e.getClass().getName());
            return;
        }
        fail("not rejected");
    }
}
