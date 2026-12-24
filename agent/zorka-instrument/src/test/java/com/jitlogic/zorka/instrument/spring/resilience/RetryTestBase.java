package com.jitlogic.zorka.instrument.spring.resilience;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcDispatchBase;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;

import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** Module {@code spring/resilience} with {@code metrics}, over fakes of both retry libraries. */
public abstract class RetryTestBase extends JdbcDispatchBase {

    static final String APP = "com.example.retryapp.RetryScenarios";

    static final String CALLS = "retry_calls_total";
    static final String ATTEMPTS = "retry_attempts_total";

    private static final String[] ATTRS = {"retry.system", "retry.name", "retry.attempts", "retry.outcome"};

    protected final GaugeScrape scrape = new GaugeScrape();

    @Override
    protected String[] prefixes() {
        return new String[]{"com.example.retryapp.", "org.springframework.retry.",
            "org.springframework.core.retry."};
    }

    @Override
    protected void configure(InstrumentFixture.Builder builder) {
        GaugeScrape.props(builder).tracer(true);
    }

    protected void start(String... props) {
        String[] all = new String[props.length + 2];
        all[0] = "modules";
        all[1] = "spring/resilience,metrics";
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
        scrape.close();
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** Runs the body in an {@code outer} Span. @return that Span, the one emitted */
    protected TraceRecord traced(Callable<?> body) {
        out.clear();
        app.call(APP, "traced", body);
        synchronized (out) {
            assertEquals(describe(), 1, out.size());
            return out.get(0);
        }
    }

    /** @return system, name, attempts and outcome as the record has them */
    protected String retryAttrs(TraceRecord record) {
        StringBuilder sb = new StringBuilder();
        for (String name : ATTRS) {
            sb.append(sb.length() == 0 ? "" : " ").append(attr(record, name));
        }
        return sb.toString();
    }

    /** The attributes are on the Span, and on no Method Call of it. */
    protected void assertRetry(TraceRecord span, String system, String name, int attempts, String outcome) {
        assertEquals(describe(), system + " " + name + " " + attempts + " " + outcome, retryAttrs(span));
        assertNoneBelow(span);
    }

    protected void assertNoRetry(TraceRecord span) {
        assertEquals(describe(), "null null null null", retryAttrs(span));
        assertNoneBelow(span);
    }

    private void assertNoneBelow(TraceRecord record) {
        for (int i = 0; i < record.numChildren(); i++) {
            TraceRecord child = record.getChild(i);
            for (String name : ATTRS) {
                assertNull(describe(), attr(child, name));
            }
            assertNoneBelow(child);
        }
    }

    /** Both counters of one operation name, after a collection cycle. */
    protected void assertCounted(String system, String name, String outcome, int calls, int attempts) {
        String sys = "retry_system=\"" + system + "\"";
        String op = "retry_name=\"" + name + "\"";
        assertEquals(calls, scrape.value(CALLS, sys, op, "retry_outcome=\"" + outcome + "\""), 0);
        assertEquals(attempts, scrape.value(ATTEMPTS, sys, op), 0);
    }

    /** No series of either counter. */
    protected void assertNothingCounted() {
        assertEquals("[]", GaugeScrape.containing(scrape.collected(), "retry_").toString());
    }
}
