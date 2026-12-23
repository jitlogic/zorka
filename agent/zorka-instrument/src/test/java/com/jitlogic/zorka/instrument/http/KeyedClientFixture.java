package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.FakeServletResponse;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertTrue;

/**
 * Keyed client requests and claimed keys through the real submitter and guard ({@link NestedCalls}) with the
 * definitions of {@code test/http-ext} on {@code com.example.http.KeyedCalls}; every submitted Span captured.
 */
public final class KeyedClientFixture implements AutoCloseable {

    static final String KEYED = "com.example.http.KeyedCalls";

    /** Headers of an inbound request whose context has a trace state, for {@link #server(Map, Runnable)}. */
    public static final Map<String, String> UPSTREAM = upstream();

    private static Map<String, String> upstream() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("traceparent", "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01");
        m.put("tracestate", "up=1");
        return Collections.unmodifiableMap(m);
    }

    public final InstrumentFixture fixture;
    public final HttpModule http;
    public final NestedCalls calls;
    private final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    public KeyedClientFixture(boolean tracer, String... props) {
        this(tracer, new String[]{"http", "test/http-ext"}, props);
    }

    public KeyedClientFixture(boolean tracer, String[] modules, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().catalog(BuiltinModules.catalog(), TestModules.http())
            .tracer(tracer).dtrace(tracer).modules(modules)
            .prop("tracer.min.trace.time", "0").prop("tracer.propagation", "w3c");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        http = fixture.module(HttpModule.class);
        calls = new NestedCalls(fixture);
        if (tracer) {
            fixture.agent().getTracerLib().output(new ZorkaSubmitter<SymbolicRecord>() {
                @Override
                public boolean submit(SymbolicRecord obj) {
                    return out.add((TraceRecord) obj);
                }
            });
        }
    }

    /** Ages the ended request of {@code key} past its re-begin grace, so that a full registry may drop it. */
    static void pastGrace(HttpModule http, Object key) {
        ClientSlot s = http.clients().get(key);
        assertTrue("no ended request under the key", s != null && s.isEnded());
        s.endedAt.addAndGet(-ClientSlot.REBEGIN_GRACE_NANOS - 1);
    }

    public Object call(String sdef, String method, Object[] args, NestedCalls.Body body) {
        return call(sdef, KEYED, method, args, body);
    }

    /** {@link NestedCalls#call} with checked exceptions wrapped. */
    public Object call(String sdef, String className, String method, Object[] args, NestedCalls.Body body) {
        try {
            return calls.call(sdef, className, method, args, body);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    void begin(Object key, String url, Object carrier) {
        call("HTTP_EXT_KEYED_BEGIN", "begin", new Object[]{null, key, url, carrier}, null);
    }

    void end(Object key, Object status, Throwable ex) {
        call("HTTP_EXT_KEYED_END", "end", new Object[]{null, key, status, ex}, null);
    }

    void status(Object key, Object status) {
        call("HTTP_EXT_KEYED_STATUS", "status", new Object[]{null, key, status}, null);
    }

    void resends(Object key, int n) {
        call("HTTP_EXT_KEYED_RESENDS", "resends", new Object[]{null, key, n}, null);
    }

    void inject(Object key, Object carrier) {
        call("HTTP_EXT_KEYED_INJECT", "inject", new Object[]{null, key, carrier}, null);
    }

    void attempt(Object key) {
        call("HTTP_EXT_KEYED_ATTEMPT", "attempt", new Object[]{null, key}, null);
    }

    void injectAbsent(Object key, Object carrier) {
        call("HTTP_EXT_KEYED_INJECT_ABSENT", "injectAbsent", new Object[]{null, key, carrier}, null);
    }

    void claim(Object key) {
        call("HTTP_EXT_CLAIM", "claim", new Object[]{null, key}, null);
    }

    /** An outer client request ({@code HTTP_EXT_OUTER}, carrier {@code headers}) running the body; returns status. */
    Object outer(Map<String, String> headers, String url, NestedCalls.Body body) {
        try {
            return calls.call("HTTP_EXT_OUTER", "com.example.http.OuterClient", "execute",
                new Object[]{null, headers, url}, body);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    /** An outer client request without carrier, URL and method ({@code HTTP_EXT_OUTER_BARE}) running the body. */
    public Object bare(NestedCalls.Body body) {
        return call("HTTP_EXT_OUTER_BARE", "com.example.http.OuterClient", "executeBare", new Object[]{null}, body);
    }

    /** As {@link #bare}, but the call may send no HTTP ({@code HTTP_EXT_OUTER_OPTIONAL}). */
    public Object optional(NestedCalls.Body body) {
        return call("HTTP_EXT_OUTER_OPTIONAL", "com.example.http.OuterClient", "executeOptional", new Object[]{null},
            body);
    }

    /** A deferred wire client call ({@code HTTP_EXT_WIRE_DEFERRED}) on the request {@code req}, running the body. */
    Object deferred(Map<String, String> req, String url, NestedCalls.Body body) {
        try {
            return calls.call("HTTP_EXT_WIRE_DEFERRED", "com.example.http.WireClient", "sendDeferred",
                new Object[]{null, req, url}, body);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    /** A deferred wire client call counting no attempt ({@code HTTP_EXT_WIRE_UNCOUNTED}), running the body. */
    Object uncounted(Map<String, String> req, String url, NestedCalls.Body body) {
        try {
            return calls.call("HTTP_EXT_WIRE_UNCOUNTED", "com.example.http.WireClient", "sendUncounted",
                new Object[]{null, req, url}, body);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    /** A method whose outgoing requests another client Span stands for ({@code HTTP_EXT_COVER}) running the body. */
    void cover(NestedCalls.Body body) {
        call("HTTP_EXT_COVER", "cover", new Object[]{null}, body);
    }

    /** A servlet request running the body (a server Span above the client calls). */
    public void server(Runnable body) {
        server(Collections.<String, String>emptyMap(), body);
    }

    /** {@link #server(Runnable)} for a request with these headers, so the server Span can continue a context. */
    public void server(Map<String, String> headers, Runnable body) {
        FakeServletRequest req = new FakeServletRequest("/front", "GET", null);
        for (Map.Entry<String, String> e : headers.entrySet()) {
            req.header(e.getKey(), e.getValue());
        }
        try {
            calls.call("SERVLET_HTTP", "com.example.http.TestServlet", "service",
                new Object[]{new FakeServlet(), req, new FakeServletResponse(200)}, () -> {
                    body.run();
                    return null;
                });
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public List<TraceRecord> submitted() {
        synchronized (out) {
            return new ArrayList<TraceRecord>(out);
        }
    }

    /** @return the submitted Spans of Trace Type {@code http} with {@code span.kind=CLIENT} */
    public List<TraceRecord> clientSpans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        for (TraceRecord r : submitted()) {
            if ("CLIENT".equals(attrs(r).get("span.kind"))) {
                ret.add(r);
            }
        }
        return ret;
    }

    public Map<String, Object> attrs(TraceRecord r) {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        if (r.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                ret.put(fixture.symbols().symbolName(e.getKey()), e.getValue());
            }
        }
        return ret;
    }

    public long zabbix(String key) {
        return ((Number) fixture.zabbix(key)).longValue();
    }

    @Override
    public void close() {
        fixture.close();
    }
}
