package com.jitlogic.zorka.instrument.spring.integration;

import com.example.siapp.OrderGateway;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.After;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * Base of the {@code spring/integration} tests that send messages through the instrumented fakes: an agent with the
 * Module, {@code http} and the fixture Module {@code test/http-ext} (the outer Span of {@link #outer}), tracer and
 * distributed tracing on, every trace and call kept, a capturing output and the loader of the fakes.
 */
public abstract class SiTestBase {

    protected static final String APP = "com.example.siapp.SiApp";
    protected static final String ENDPOINT = "integration.endpoint";
    protected static final String TYPE = "integration.component.type";
    protected static final Runnable NOTHING = () -> { };

    protected InstrumentFixture f;
    protected TransformingLoader app;
    private final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** Starts the agent with these properties (key, value pairs) on top of the base's. */
    protected void start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), TestModules.http())
            .modules(modules()).tracer(true).dtrace(true)
            .prop("tracer.propagation", "w3c")
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0")
            .prop("metrics", "yes").prop("zorka.mbs.autoregister", "no");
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
        app = new TransformingLoader(f.agent(), prefixes());
    }

    /** Modules of the agent, in the order they are created. */
    protected String[] modules() {
        return new String[]{"spring/integration", "http", "test/http-ext", "metrics"};
    }

    /** Packages of the classes {@link #app} loads and instruments. */
    protected String[] prefixes() {
        return new String[]{"org.springframework.integration.", "com.example.siapp.", "com.example.http."};
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
    }

    // ---- calls of the application ----

    protected void handle(String name, Runnable body) {
        app.call(APP, "handle", named(name), named("service-activator"), message(), body);
    }

    protected void produce(String name, Message<?> message, Runnable flow) {
        app.call(APP, "produce", named(name), message, (Consumer<Message<?>>) m -> flow.run());
    }

    /** One request through an inbound gateway; {@code flow} gives the reply. */
    protected Object exchange(String method, String name, Object request, Supplier<Object> flow) {
        return app.call(APP, "exchange", method, named(name), request, (Function<Object, Object>) r -> flow.get());
    }

    /** One call of a method of {@link OrderGateway} (or of {@code Object}); {@code flow} gives the reply. */
    protected Object invoke(String method, Supplier<Object> flow) {
        return invoke(named("orderGateway"), invocation(method), flow);
    }

    protected Object invoke(Supplier<String> name, MethodInvocation invocation, Supplier<Object> flow) {
        return app.call(APP, "invoke", name, OrderGateway.class, invocation,
            (Function<Object, Object>) r -> flow.get());
    }

    protected static MethodInvocation invocation(String method) {
        for (Class<?> c : new Class<?>[]{OrderGateway.class, Object.class}) {
            for (Method m : c.getMethods()) {
                if (m.getName().equals(method)) {
                    return invocation(m);
                }
            }
        }
        throw new IllegalArgumentException(method);
    }

    protected static MethodInvocation invocation(Method method) {
        return new MethodInvocation() {
            @Override
            public Method getMethod() {
                return method;
            }

            @Override
            public Object[] getArguments() {
                return new Object[]{"order"};
            }

            @Override
            public Object proceed() {
                throw new UnsupportedOperationException();
            }
        };
    }

    protected Object poll(String name, Supplier<Message<?>> source, Runnable flow) {
        return app.call(APP, "poll", named(name), source, (Consumer<Message<?>>) m -> flow.run());
    }

    protected void outer(Runnable body) {
        app.call(APP, "outer", body);
    }

    protected static Supplier<String> named(String s) {
        return () -> s;
    }

    /** A flow that fails with this very exception. */
    protected static <T> Supplier<T> failing(RuntimeException e) {
        return () -> {
            throw e;
        };
    }

    /** Runs a call that is to fail with this very exception. */
    protected static void assertThrows(RuntimeException expected, Runnable call) {
        try {
            call.run();
        } catch (RuntimeException e) {
            assertEquals(expected, e);
            return;
        }
        fail("no exception");
    }

    /** A message with these headers (name, value pairs). */
    protected static Message<Object> message(Object... headers) {
        Map<String, Object> h = new HashMap<String, Object>();
        for (int i = 0; i < headers.length; i += 2) {
            h.put((String) headers[i], headers[i + 1]);
        }
        return new Message<Object>() {
            @Override
            public Object getPayload() {
                return "payload";
            }

            @Override
            public MessageHeaders getHeaders() {
                return new MessageHeaders(h);
            }
        };
    }

    // ---- what the agent recorded ----

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    protected String type(TraceRecord r) {
        return f.symbols().symbolName(r.getMarker().getTraceId());
    }

    /** The emitted Spans of a Trace Type; a nested Span is emitted on its own. In emission order. */
    protected List<TraceRecord> spans(String traceType) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if (traceType.equals(type(r))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected List<TraceRecord> spans() {
        return spans("integration");
    }

    /** The only Span of an endpoint. */
    protected TraceRecord span(String endpoint) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        for (TraceRecord r : spans()) {
            if (endpoint.equals(attr(r, ENDPOINT))) {
                ret.add(r);
            }
        }
        assertEquals("Spans of " + endpoint, 1, ret.size());
        return ret.get(0);
    }

    protected static DTraceContext ctx(TraceRecord r) {
        return r.getMarker().getDstate();
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    protected static void assertChildOf(TraceRecord parent, TraceRecord child) {
        assertEquals(ctx(parent).getTraceIdHex(), ctx(child).getTraceIdHex());
        assertEquals(ctx(parent).getSpanIdHex(), ctx(child).getParentIdHex());
    }

    /** Value of a Zabbix key; 0 when the series is not there. */
    protected long metric(String key) {
        Object v = f.zabbix(key);
        return v instanceof Number ? ((Number) v).longValue() : 0;
    }
}
