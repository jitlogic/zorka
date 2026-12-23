package com.jitlogic.zorka.instrument.db.jpa;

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

/** Module {@code db/jpa} with {@code jdbc} and {@code metrics}, over fakes of JPA, Hibernate and a JDBC driver. */
public abstract class JpaTestBase extends JdbcDispatchBase {

    static final String APP = "com.example.jpaapp.JpaScenarios";

    protected final GaugeScrape scrape = new GaugeScrape();

    private boolean tracing = true;

    @Override
    protected String[] prefixes() {
        return new String[]{PACKAGE, "com.example.jpaapp.", "jakarta.persistence.", "javax.persistence.",
            "org.hibernate."};
    }

    @Override
    protected void configure(InstrumentFixture.Builder builder) {
        GaugeScrape.props(builder).tracer(tracing);
    }

    protected void start(String... props) {
        String[] all = new String[props.length + 2];
        all[0] = "modules";
        all[1] = "jdbc,db/jpa,metrics";
        System.arraycopy(props, 0, all, 2, props.length);
        start(BuiltinModules.catalog(), all);
        scrape.attach(f);
        TracerLib tracer = f.agent().getTracerLib();
        SpyLib spy = f.agent().getSpyLib();
        spy.add(spy.instance("OUTER").onEnter(tracer.begin("outer", 0)).include(spy.byMethod(APP, "traced")));
        MainSubmitter.setTracer(f.agent().getTracer());
    }

    /** {@link #start} with the tracer off. */
    protected void startWithoutTracing(String... props) {
        tracing = false;
        start(props);
    }

    @After
    public void closeScrape() throws Exception {
        scrape.close();
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** Runs the body in an {@code outer} Span. */
    protected Object traced(Callable<?> body) {
        return app.call(APP, "traced", body);
    }

    /** The one Span emitted since the start. */
    protected TraceRecord outerSpan() {
        synchronized (out) {
            assertEquals(describe(), 1, out.size());
            return out.get(0);
        }
    }

    /** @return the names of the registered Probes of the Module */
    protected List<String> probes() {
        List<String> ret = new ArrayList<String>();
        for (String name : f.sdefs().keySet()) {
            if (name.startsWith("JPA_") || name.startsWith("HIBERNATE_")) {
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
