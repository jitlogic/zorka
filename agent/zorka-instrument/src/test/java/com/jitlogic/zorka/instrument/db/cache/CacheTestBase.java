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
package com.jitlogic.zorka.instrument.db.cache;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;

/**
 * Base of the {@code db/cache} tests: the agent with the Module, the Prometheus output, a capturing tracer output and
 * a Probe that begins an {@code outer} Span at {@code CacheScenarios.traced}, over the fakes of Spring's caches
 * loaded through the agent's transformer.
 */
public abstract class CacheTestBase {

    static final String APP = "com.example.cacheapp.CacheScenarios";

    private static final String[] PREFIXES = {"org.springframework.cache.", "com.example.cacheapp."};

    protected final GaugeScrape scrape = new GaugeScrape();
    protected InstrumentFixture f;
    protected TransformingLoader app;
    private final List<TraceRecord> out = new ArrayList<TraceRecord>();

    protected void start(String... props) {
        startWith("db/cache", props);
    }

    protected void startWith(String module, String... props) {
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder().tracer(true)
            .modules(module, "metrics"))
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
        TracerLib tracer = f.agent().getTracerLib();
        tracer.output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                synchronized (out) {
                    if (obj instanceof TraceRecord) {
                        out.add((TraceRecord) obj);
                    }
                    return true;
                }
            }
        });
        SpyLib spy = f.agent().getSpyLib();
        spy.add(spy.instance("OUTER").onEnter(tracer.begin("outer", 0)).include(spy.byMethod(APP, "traced")));
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), PREFIXES);
    }

    @After
    public void stopAgent() throws Exception {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
        scrape.close();
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** Runs the body in an {@code outer} Span. */
    protected Object traced(Callable<?> body) {
        return app.call(APP, "traced", body);
    }

    /** The one {@code outer} Span emitted since the start. */
    protected TraceRecord outerSpan() {
        synchronized (out) {
            assertEquals(1, out.size());
            return out.get(0);
        }
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    /** The Prometheus text after a collection cycle. */
    protected List<String> collected() {
        scrape.cycle();
        return scrape.scrape();
    }

    /** @return the value of {@code cache_requests_total}; 0 without the series */
    protected double requests(String cache, String result) {
        return value("cache_requests_total", "cache_name=\"" + cache + "\"", "cache_result=\"" + result + "\"");
    }

    /** @return the value of {@code cache_operations_total}; 0 without the series */
    protected double operations(String cache, String operation) {
        return value("cache_operations_total", "cache_name=\"" + cache + "\"",
            "cache_operation_name=\"" + operation + "\"");
    }

    private double value(String name, String... labels) {
        List<String> lines = GaugeScrape.containing(collected(), name + "{");
        for (String label : labels) {
            lines = GaugeScrape.containing(lines, label);
        }
        return lines.isEmpty() ? 0 : GaugeScrape.sample(lines, name, labels);
    }

    /** Hits, misses, puts, evicts and clears of a cache. */
    protected void assertCounts(String cache, int hits, int misses, int puts, int evicts, int clears) {
        assertEquals("hits, misses, puts, evicts, clears of " + cache,
            hits + " " + misses + " " + puts + " " + evicts + " " + clears,
            (int) requests(cache, "hit") + " " + (int) requests(cache, "miss") + " "
                + (int) operations(cache, "put") + " " + (int) operations(cache, "evict") + " "
                + (int) operations(cache, "clear"));
    }
}
