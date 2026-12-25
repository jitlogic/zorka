/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;

/** The fakes of package {@code fake}, instrumented by a running agent and dispatched as in a real one. */
public abstract class JdbcDispatchBase {

    protected static final String PACKAGE = "com.jitlogic.zorka.instrument.db.jdbc.fake.";
    protected static final String URL = "jdbc:postgresql://u:secret@db1:5432/app?password=secret";
    /** The attribute of a fetch Span. */
    protected static final String ROWS = "db.response.returned_rows";

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected LogCapture log;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());
    private long spyErrors;

    protected void start(ModuleCatalog catalog, String... props) {
        log = LogCapture.start();
        InstrumentFixture.Builder b = InstrumentFixture.builder().catalog(catalog).modules("jdbc").tracer(true)
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        configure(b);
        f = b.start();
        f.agent().getTracerLib().output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return !(obj instanceof TraceRecord) || out.add((TraceRecord) obj);
            }
        });
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), prefixes());
        spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
    }

    /** Further settings of the fixture, for subclasses. */
    protected void configure(InstrumentFixture.Builder builder) {
    }

    /** @return the package prefixes of the classes the test's application loader transforms */
    protected String[] prefixes() {
        return new String[]{PACKAGE};
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
        if (log != null) {
            log.close();
        }
    }

    protected Object scenario(String method, Object... args) {
        return app.call(PACKAGE + "JdbcScenarios", method, args);
    }

    protected Object source(String kind, String url) {
        return scenario("source", kind, url);
    }

    @SuppressWarnings("unchecked")
    protected List<Object> run(Object source, String kind, String sql, int times) {
        return (List<Object>) scenario("run", source, kind, sql, times);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    protected Object attr(String name) {
        assertEquals(describe(), 1, out.size());
        Object v = attr(out.get(0), name);
        return v instanceof Integer ? Long.valueOf((Integer) v) : v;
    }

    /** @return the parameter attributes of a Span by key */
    protected Map<String, Object> values(TraceRecord r) {
        Map<String, Object> ret = new TreeMap<String, Object>();
        if (r.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                String name = f.symbols().symbolName(e.getKey());
                if (name.startsWith("db.query.parameter.")) {
                    ret.put(name.substring("db.query.parameter.".length()), e.getValue());
                }
            }
        }
        return ret;
    }

    /** @return the rows of each fetch Span recorded */
    protected List<Object> fetched() {
        List<Object> ret = new ArrayList<Object>();
        for (TraceRecord r : fetchSpans()) {
            ret.add(((Number) attr(r, ROWS)).longValue());
        }
        return ret;
    }

    protected List<TraceRecord> fetchSpans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                collect(r, ret);
            }
        }
        return ret;
    }

    private void collect(TraceRecord r, List<TraceRecord> into) {
        if (attr(r, ROWS) != null) {
            into.add(r);
        }
        if (r.getChildren() != null) {
            for (TraceRecord c : r.getChildren()) {
                collect(c, into);
            }
        }
    }

    protected long calls() {
        return ((Number) f.zabbix("db.client.calls[]")).longValue();
    }

    protected void assertNoSpyErrors() {
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }

    /** @return the recorded Spans with their attributes, one per line */
    protected String describe() {
        StringBuilder sb = new StringBuilder();
        synchronized (out) {
            for (TraceRecord r : out) {
                sb.append(f.symbols().symbolName(r.getClassId())).append('.')
                    .append(f.symbols().symbolName(r.getMethodId()));
                if (r.getAttrs() != null) {
                    for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                        sb.append(' ').append(f.symbols().symbolName(e.getKey())).append('=').append(e.getValue());
                    }
                }
                sb.append('\n');
            }
        }
        return sb.toString();
    }
}
