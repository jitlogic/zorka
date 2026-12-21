package com.jitlogic.zorka.instrument.libs.webclient;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Base of the {@code libs/webclient} tests: an agent with {@code http}, {@code libs/webclient} and the fixture Module
 * {@code test/http-ext} (tracer and distributed tracing on, every trace kept), a capturing output, and the fakes of
 * spring-webflux's client, Spring's reactive connector, Reactor Netty's client and pools, with the fake application
 * ({@code com.example.webclient.WebClientScenarios}), loaded through the agent's transformer.
 */
public abstract class WebClientTestBase {

    protected static final String APP_TP = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    static final String[] PREFIXES = {"reactor.", "io.netty.", "org.springframework.web.reactive.",
        "org.springframework.http.", "com.example.webclient.", "com.example.http."};
    static final String APP = "com.example.webclient.WebClientScenarios";

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());
    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;

    /** Starts the agent with the given Modules ({@code test/http-ext} is added) and properties (key, value pairs). */
    protected void startWith(String[] modules, String... props) {
        if (savedScheduler == null) {
            savedScheduler = TaskScheduler.instance();
        }
        taskScheduler = TestTaskScheduler.instance();
        String[] ids = new String[modules.length + 1];
        System.arraycopy(modules, 0, ids, 0, modules.length);
        ids[modules.length] = "test/http-ext";
        InstrumentFixture.Builder b = InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), TestModules.http())
            .modules(ids).tracer(true).dtrace(true)
            .prop("tracer.propagation", "w3c")
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        f.agent().getTracerLib().output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return !(obj instanceof TraceRecord) || out.add((TraceRecord) obj);
            }
        });
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), PREFIXES);
    }

    protected void start(String... props) {
        startWith(new String[]{"http", "libs/webclient"}, props);
    }

    @After
    public void stopAgent() throws Exception {
        MainSubmitter.setSubmitter(null);
        MainSubmitter.setTracer(null);
        if (f != null) {
            f.close();
        }
        if (savedScheduler != null) {
            Field instance = TaskScheduler.class.getDeclaredField("instance");
            instance.setAccessible(true);
            instance.set(null, savedScheduler);
        }
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** A WebClient exchange subscribed on this thread. */
    @SuppressWarnings("unchecked")
    protected Map<String, Object> webClient(String method, String url, Map<String, String> headers) {
        return (Map<String, Object>) call("webClient", method, url, headers);
    }

    /** Reactor Netty used directly, subscribed on this thread, with a {@code send} function. */
    @SuppressWarnings("unchecked")
    protected Map<String, Object> direct(String method, String url, String appTraceparent) {
        return (Map<String, Object>) call("direct", method, url, true, appTraceparent);
    }

    /** One attempt, on another thread (the event loop); @return the headers sent */
    @SuppressWarnings("unchecked")
    protected Map<String, String> attempt(final Map<String, Object> flow) {
        final Object[] ret = new Object[1];
        onLoop(() -> ret[0] = call("attempt", flow));
        return (Map<String, String>) ret[0];
    }

    /** The response head of the last attempt, on another thread. */
    protected void respond(final Map<String, Object> flow, final int status) {
        onLoop(() -> call("respond", flow, status, "HTTP/1.1", null));
    }

    protected void fail(final Map<String, Object> flow, final Throwable t) {
        onLoop(() -> call("fail", flow, t));
    }

    protected void cancel(final Map<String, Object> flow, final String how) {
        onLoop(() -> call("cancel", flow, how));
    }

    /** Runs the body on a new thread and waits for it; its exception is rethrown. */
    protected static void onLoop(final Runnable body) {
        final Throwable[] err = new Throwable[1];
        Thread t = new Thread(() -> {
            try {
                body.run();
            } catch (Throwable e) {
                err[0] = e;
            }
        }, "reactor-http-nio-test");
        t.start();
        try {
            t.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        if (err[0] instanceof RuntimeException) {
            throw (RuntimeException) err[0];
        }
        if (err[0] != null) {
            throw new AssertionError(err[0]);
        }
    }

    /** Runs a collection cycle (gauges, expiry) of the agent's task scheduler. */
    protected void cycle() {
        taskScheduler.runCycle("*");
    }

    /** Runs a collection cycle (gauges, expiry) and reads a Zabbix key. */
    protected Object zabbix(String key) {
        taskScheduler.runCycle("*");
        return f.zabbix(key);
    }

    protected long clientCalls(String labels) {
        return ((Number) f.zabbix("http.client.calls[" + labels + "]")).longValue();
    }

    protected String name(int symbol) {
        return f.symbols().symbolName(symbol);
    }

    protected Map<String, Object> attrs(TraceRecord r) {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        if (r.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                ret.put(name(e.getKey()), e.getValue());
            }
        }
        return ret;
    }

    /** The Spans with the given {@code span.kind}. */
    protected List<TraceRecord> spans(String kind) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if (kind.equals(attrs(r).get("span.kind"))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected List<TraceRecord> clientSpans() {
        return spans("CLIENT");
    }

    protected TraceRecord onlyClientSpan() {
        List<TraceRecord> spans = clientSpans();
        if (spans.size() != 1) {
            throw new AssertionError("expected one client Span, got " + describe(out));
        }
        return spans.get(0);
    }

    protected static DTraceContext ctx(TraceRecord r) {
        return r.getMarker().getDstate();
    }

    protected String describe(List<TraceRecord> recs) {
        StringBuilder sb = new StringBuilder("[");
        synchronized (recs) {
            for (TraceRecord r : recs) {
                sb.append(r.getMarker() != null ? name(r.getMarker().getTraceId()) : "-").append(':')
                    .append(name(r.getClassId())).append('.').append(name(r.getMethodId())).append(' ')
                    .append(attrs(r)).append("; ");
            }
        }
        return sb.append(']').toString();
    }
}
