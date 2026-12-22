package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.ZorkaSubmitter;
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
 * Base of the {@code http/spring-codec} tests: an agent with {@code http}, {@code libs/webflux},
 * {@code libs/webclient}, {@code http/spring-codec} and the fixture Module {@code test/http-ext} (tracer and
 * distributed tracing on, every trace kept), a capturing output, and the fakes of Spring MVC, spring-web's and
 * spring-core's codecs, WebFlux, WebClient and Reactor Netty with the fake applications ({@code com.example.codecs}),
 * loaded through the agent's transformer.
 */
public abstract class CodecTestBase {

    static final String[] PREFIXES = {"reactor.", "io.netty.", "org.springframework.web.", "org.springframework.http.",
        "org.springframework.core.", "com.example.codecs.", "com.example.http.", "com.example.webclient.",
        "com.example.webflux."};
    static final String[] MODULES = {"http", "libs/webflux", "libs/webclient", "http/spring-codec"};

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
        startWith(MODULES, props);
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

    /** Calls a public static method of a fake application class ({@code com.example.codecs.<cls>}). */
    protected Object call(String cls, String method, Object... args) {
        return app.call("com.example.codecs." + cls, method, args);
    }

    /** Runs a collection cycle and reads a Zabbix key as a number (0 for none). */
    protected long zabbix(String key) {
        taskScheduler.runCycle("*");
        Object v = f.zabbix(key);
        return v instanceof Number ? ((Number) v).longValue() : 0L;
    }

    protected Map<String, Object> attrs(TraceRecord r) {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        if (r.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                ret.put(f.symbols().symbolName(e.getKey()), e.getValue());
            }
        }
        return ret;
    }

    /** @return the submitted Spans with {@code span.kind} {@code kind} ({@code SERVER}, {@code CLIENT}) */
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

    /** @return the attributes of the one Span of {@code kind} */
    protected Map<String, Object> only(String kind) {
        List<TraceRecord> s = spans(kind);
        if (s.size() != 1) {
            throw new AssertionError("expected one " + kind + " Span, got " + s.size() + ": " + out);
        }
        return attrs(s.get(0));
    }
}
