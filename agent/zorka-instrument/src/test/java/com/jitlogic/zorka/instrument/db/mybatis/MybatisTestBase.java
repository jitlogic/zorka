package com.jitlogic.zorka.instrument.db.mybatis;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcDispatchBase;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcModule;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcOpFrames;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/** Module {@code db/mybatis} with {@code jdbc} and {@code metrics}, over fakes of MyBatis and a JDBC driver. */
public abstract class MybatisTestBase extends JdbcDispatchBase {

    static final String APP = "com.example.mybatisapp.MybatisScenarios";
    static final String DURATION = "mybatis_statement_duration_seconds_count";
    static final String SQL = "UPDATE t SET a = ?";

    protected final GaugeScrape scrape = new GaugeScrape();

    protected Object source;

    private boolean tracing = true;

    @Override
    protected String[] prefixes() {
        return new String[]{PACKAGE, "com.example.mybatisapp.", "org.apache.ibatis."};
    }

    @Override
    protected void configure(InstrumentFixture.Builder builder) {
        GaugeScrape.props(builder).tracer(tracing);
    }

    protected void start(String... props) {
        String[] all = new String[props.length + 2];
        all[0] = "modules";
        all[1] = "jdbc,db/mybatis,metrics";
        System.arraycopy(props, 0, all, 2, props.length);
        start(BuiltinModules.catalog(), all);
        scrape.attach(f);
        MainSubmitter.setTracer(f.agent().getTracer());
        source = source("pool", URL);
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

    protected Object mybatis(String method, Object... args) {
        return app.call(APP, method, args);
    }

    protected Object executor(String kind, Callable<?> work) {
        return mybatis("executor", kind, work);
    }

    protected Object statement(String id) {
        return mybatis("statement", id);
    }

    /** One execution of the statement through JDBC. */
    protected List<Object> jdbc() {
        return run(source, "executeUpdate()", SQL, 1);
    }

    protected int frames() {
        return JdbcOpFrames.depth(f.module(JdbcModule.class));
    }

    /** @return the {@code mybatis.statement.id} of each Span, in the order they closed */
    protected List<Object> statementIds() {
        List<Object> ret = new ArrayList<Object>();
        synchronized (out) {
            for (TraceRecord r : out) {
                ret.add(attr(r, "mybatis.statement.id"));
            }
        }
        return ret;
    }

    /** @return the names of the registered Probes of the Module */
    protected List<String> probes() {
        List<String> ret = new ArrayList<String>();
        for (String name : f.sdefs().keySet()) {
            if (name.startsWith("MYBATIS_")) {
                ret.add(name);
            }
        }
        return ret;
    }

    /** The Prometheus text after a collection cycle. */
    protected List<String> collected() {
        return scrape.collected();
    }

    /** @return the value of a sample; 0 without the series */
    protected double value(String name, String... labels) {
        return scrape.value(name, labels);
    }

    protected static String id(String statement) {
        return "mybatis_statement_id=\"" + statement + "\"";
    }
}
