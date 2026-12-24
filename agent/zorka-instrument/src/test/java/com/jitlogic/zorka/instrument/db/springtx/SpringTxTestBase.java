package com.jitlogic.zorka.instrument.db.springtx;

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
import static org.junit.Assert.assertNull;

/** Module {@code db/springtx} with {@code metrics}, over fakes of spring-tx and two managers. */
public abstract class SpringTxTestBase extends JdbcDispatchBase {

    static final String APP = "com.example.springtxapp.SpringTxScenarios";

    static final String OUTCOME = "spring.tx.outcome";
    static final String CAUSE = "spring.tx.rollback_cause";

    static final String COUNT = "spring_tx_completion_duration_seconds_count";
    static final String COMMITS = "spring_tx_outcome=\"commit\"";
    static final String ROLLBACKS = "spring_tx_outcome=\"rollback\"";

    protected final GaugeScrape scrape = new GaugeScrape();

    private boolean tracing = true;

    @Override
    protected String[] prefixes() {
        return new String[]{"com.example.springtxapp.", "org.springframework.transaction.",
            "org.springframework.jdbc.datasource.", "org.springframework.jdbc.support."};
    }

    @Override
    protected void configure(InstrumentFixture.Builder builder) {
        GaugeScrape.props(builder).tracer(tracing);
    }

    protected void start(String... props) {
        String[] all = new String[props.length + 2];
        all[0] = "modules";
        all[1] = "db/springtx,metrics";
        System.arraycopy(props, 0, all, 2, props.length);
        start(BuiltinModules.catalog(), all);
        scrape.attach(f);
        TracerLib tracer = f.agent().getTracerLib();
        SpyLib spy = f.agent().getSpyLib();
        spy.add(spy.instance("OUTER").onEnter(tracer.begin("outer", 0)).include(spy.byMethod(APP, "traced")));
        MainSubmitter.setTracer(f.agent().getTracer());
    }

    /** {@link #start} with the tracer off. */
    protected void startWithoutTracing() {
        tracing = false;
        start(new String[0]);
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

    /** The outcome and the cause are on the Span, and on no Method Call of it. */
    protected void assertTransaction(TraceRecord span, String outcome, String cause) {
        assertEquals(describe(), outcome + " " + cause, attr(span, OUTCOME) + " " + attr(span, CAUSE));
        assertNoneBelow(span);
    }

    private void assertNoneBelow(TraceRecord record) {
        for (int i = 0; i < record.numChildren(); i++) {
            TraceRecord child = record.getChild(i);
            assertNull(describe(), attr(child, OUTCOME));
            assertNull(describe(), attr(child, CAUSE));
            assertNoneBelow(child);
        }
    }

    /** @return the names of the registered Probes of the Module */
    protected List<String> probes() {
        List<String> ret = new ArrayList<String>();
        for (String name : f.sdefs().keySet()) {
            if (name.startsWith("SPRING_TX_")) {
                ret.add(name);
            }
        }
        return ret;
    }

    /** The Prometheus text after a collection cycle. */
    protected List<String> collected() {
        scrape.cycle();
        return scrape.scrape();
    }

    /** @return the value of a sample; 0 without the series */
    protected double value(String name, String... labels) {
        List<String> lines = GaugeScrape.containing(collected(), name + "{");
        for (String label : labels) {
            lines = GaugeScrape.containing(lines, label);
        }
        return lines.isEmpty() ? 0 : GaugeScrape.sample(lines, name, labels);
    }
}
