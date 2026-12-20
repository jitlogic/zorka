package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.test.support.CoreTestUtil;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Real dispatch for the HTTP span model tests: an {@link InstrumentFixture} (tracer and distributed tracing on,
 * {@code tracer.min.trace.time=0}) with the builtin catalog and the fixture Module {@code test/http-ext}, the agent's
 * real {@code DispatchingSubmitter} and tracer behind {@code MainSubmitter}, fixture classes instrumented by the
 * agent's class transformer, and the submitted traces captured.
 *
 * <p>Each instrumented class is defined in a class loader of its own, so fixture classes reach each other only
 * through types of the test class path (interfaces, stubs).</p>
 */
public final class HttpDispatchFixture implements AutoCloseable {

    private final InstrumentFixture fixture;
    private final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    private HttpDispatchFixture(InstrumentFixture fixture) {
        this.fixture = fixture;
        MainSubmitter.setTracer(fixture.agent().getTracer());
        MainSubmitter.setSubmitter(fixture.agent().getSubmitter());
        fixture.agent().getTracerLib().output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return out.add((TraceRecord) obj);
            }
        });
    }

    /**
     * @param modules Module ids ({@code test/http-ext} is always added)
     * @param props   extra properties, as key, value pairs
     */
    public static HttpDispatchFixture start(String[] modules, String... props) {
        String[] ids = new String[modules.length + 1];
        System.arraycopy(modules, 0, ids, 0, modules.length);
        ids[modules.length] = "test/http-ext";
        InstrumentFixture.Builder b = InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), TestModules.http())
            .tracer(true).dtrace(true).modules(ids)
            .prop("tracer.min.trace.time", "0")
            .prop("tracer.propagation", "w3c");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        return new HttpDispatchFixture(b.start());
    }

    public InstrumentFixture fixture() {
        return fixture;
    }

    /** @return a new instance of the class, instrumented by the agent's transformer */
    public Object instantiate(String className, Object... args) {
        try {
            return CoreTestUtil.instantiate(fixture.agent().getClassTransformer(), className, args);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot instantiate " + className, e);
        }
    }

    /** Calls a static method of the class, instrumented by the agent's transformer. */
    public Object invokeStatic(String className, String method, Object... args) {
        try {
            return CoreTestUtil.invokeStatic(fixture.agent().getClassTransformer(), className, method, args);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot invoke " + className + "." + method, e);
        }
    }

    /** @return the traces submitted so far (root records) */
    public List<TraceRecord> traces() {
        synchronized (out) {
            return new ArrayList<TraceRecord>(out);
        }
    }

    /**
     * @return the submitted Spans: the tracer submits each Span as a record of its own (a nested Span also stays in
     * its parent's call tree as a call), so this is {@link #traces()}
     */
    public List<TraceRecord> spans() {
        return traces();
    }

    /** @return attributes of a Span by name */
    public Map<String, Object> attrs(TraceRecord span) {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        if (span.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : span.getAttrs().entrySet()) {
                ret.put(fixture.symbols().symbolName(e.getKey()), e.getValue());
            }
        }
        return ret;
    }

    /** @return the Trace Type of a Span */
    public String type(TraceRecord span) {
        return fixture.symbols().symbolName(span.getMarker().getTraceId());
    }

    public Object zabbix(String query) {
        return fixture.zabbix(query);
    }

    public void clear() {
        out.clear();
    }

    /** Catalogs the fixture starts with. */
    public static ModuleCatalog[] catalogs() {
        return new ModuleCatalog[]{BuiltinModules.catalog(), TestModules.http()};
    }

    @Override
    public void close() {
        try {
            fixture.close();
        } finally {
            MainSubmitter.setSubmitter(null);
            MainSubmitter.setTracer(null);
        }
    }
}
