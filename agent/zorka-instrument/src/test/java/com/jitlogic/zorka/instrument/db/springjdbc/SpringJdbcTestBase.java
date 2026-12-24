package com.jitlogic.zorka.instrument.db.springjdbc;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcDispatchBase;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** Module {@code db/springjdbc} with {@code jdbc}, over fakes of spring-jdbc and a JDBC driver. */
public abstract class SpringJdbcTestBase extends JdbcDispatchBase {

    static final String APP = "com.example.springjdbcapp.SpringJdbcScenarios";

    static final String OPERATION = "spring.jdbc.operation";

    protected Object source;

    private boolean tracing = true;

    @Override
    protected String[] prefixes() {
        return new String[]{PACKAGE, "com.example.springjdbcapp.", "org.springframework.jdbc."};
    }

    @Override
    protected void configure(InstrumentFixture.Builder builder) {
        builder.tracer(tracing);
    }

    protected void start(String... props) {
        String[] all = new String[props.length + 2];
        all[0] = "modules";
        all[1] = "jdbc,db/springjdbc";
        System.arraycopy(props, 0, all, 2, props.length);
        start(BuiltinModules.catalog(), all);
        source = source("pool", URL);
    }

    /** {@link #start} with the tracer off. */
    protected void startWithoutTracing() {
        tracing = false;
        start(new String[0]);
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** @return the names of the registered Probes of the Module */
    protected List<String> probes() {
        List<String> ret = new ArrayList<String>();
        for (String name : f.sdefs().keySet()) {
            if (name.startsWith("SPRING_JDBC_")) {
                ret.add(name);
            }
        }
        return ret;
    }

    /** @return the operation of each JDBC Span recorded since {@code out} was cleared */
    protected List<Object> operations() {
        List<Object> ret = new ArrayList<Object>();
        synchronized (out) {
            for (TraceRecord r : out) {
                ret.add(attr(r, OPERATION));
            }
        }
        return ret;
    }

    /** The next statement of the thread is in no operation. */
    protected void assertNoOperationLeft() {
        out.clear();
        call("sql", source, null);
        assertEquals(describe(), 1, out.size());
        assertNull(describe(), attr(out.get(0), OPERATION));
    }
}
