package com.jitlogic.zorka.instrument.db.springdata;

import com.jitlogic.zorka.api.SpyDefArg;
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
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;

/** Module {@code db/springdata} with {@code jdbc} and {@code metrics}, over fakes of Spring Data and a JDBC driver. */
public abstract class SpringDataTestBase extends JdbcDispatchBase {

    static final String APP = "com.example.springdataapp.SpringDataScenarios";

    static final String NAME = "spring.data.repository.name";
    static final String METHOD = "spring.data.repository.method";
    static final String KIND = "spring.data.query.kind";
    static final String STATEMENTS = "spring.data.statement.count";
    static final String OPERATION = "spring.data.aggregate.operation";
    static final String ENTITY = "spring.data.entity.name";

    static final String REPOSITORY_COUNT = "spring_data_repository_invocation_duration_seconds_count";
    static final String AGGREGATE_COUNT = "spring_data_aggregate_operation_duration_seconds_count";

    private final GaugeScrape scrape = new GaugeScrape();

    private boolean tracing = true;

    Object source;

    @Override
    protected String[] prefixes() {
        return new String[]{PACKAGE, "com.example.springdataapp.", "org.springframework.data."};
    }

    @Override
    protected void configure(InstrumentFixture.Builder builder) {
        GaugeScrape.props(builder).tracer(tracing);
    }

    void start(String... props) {
        List<String> all = new ArrayList<String>(Arrays.asList("modules", "jdbc,db/springdata,metrics"));
        all.addAll(Arrays.asList(props));
        start(BuiltinModules.catalog(), all.toArray(new String[0]));
        scrape.attach(f);
        TracerLib tracer = f.agent().getTracerLib();
        SpyLib spy = f.agent().getSpyLib();
        spy.add(spy.instance("OUTER").onEnter(outerSpan(tracer)).include(spy.byMethod(APP, "traced")));
        MainSubmitter.setTracer(f.agent().getTracer());
        source = source("pool", URL);
    }

    /** What begins the Span of {@link #traced}. */
    SpyDefArg[] outerSpan(TracerLib tracer) {
        return new SpyDefArg[]{tracer.begin("outer", 0)};
    }

    /** {@link #start} with the tracer off. */
    void startWithoutTracing(String... props) {
        tracing = false;
        start(props);
    }

    @After
    public void closeScrape() throws Exception {
        scrape.close();
    }

    /** One repository call; {@code query} null for a method of a fragment. */
    Object repository(String method, String query, Callable<?> body) {
        return app.call(APP, "call", method, query, body);
    }

    /** Runs the body in an {@code outer} Span. */
    Object traced(Callable<?> body) {
        return app.call(APP, "traced", body);
    }

    /** Statements of the application on a JDBC driver. */
    Callable<?> sql(int times) {
        return () -> run(source, "executeUpdate()", "DELETE FROM t", times);
    }

    /** Takes the Spans emitted since the last call, in the order they ended. */
    List<TraceRecord> spans() {
        synchronized (out) {
            List<TraceRecord> ret = new ArrayList<TraceRecord>(out);
            out.clear();
            return ret;
        }
    }

    /** The one Span emitted since the last call. */
    TraceRecord span() {
        List<TraceRecord> spans = spans();
        assertEquals(spans.toString(), 1, spans.size());
        return spans.get(0);
    }

    String type(TraceRecord span) {
        return f.symbols().symbolName(span.getMarker().getTraceId());
    }

    /** @return the names of the registered Probes of the Module */
    List<String> probes() {
        List<String> ret = new ArrayList<String>();
        for (String name : f.sdefs().keySet()) {
            if (name.startsWith("SD_")) {
                ret.add(name);
            }
        }
        return ret;
    }

    /** @return the value of a sample after a collection cycle; 0 without the series */
    double value(String name, String... labels) {
        return scrape.value(name, labels);
    }

    /** The next statement of the thread is in no repository call or aggregate operation, and no query is awaited. */
    void assertNoStateLeft() {
        spans();
        scenario("run", source, "executeUpdate()", "DELETE FROM t", 1);
        TraceRecord last = span();
        for (String name : new String[]{NAME, METHOD, OPERATION, ENTITY}) {
            assertEquals(name, null, attr(last, name));
        }
        assertEquals(null, f.module(SpringDataModule.class).probes.openCallOfThread());
    }
}
