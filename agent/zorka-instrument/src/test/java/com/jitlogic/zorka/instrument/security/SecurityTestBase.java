package com.jitlogic.zorka.instrument.security;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.integ.HttpTextEndpoint;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import javax.management.MBeanServerBuilder;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Base of the {@code security} Module tests that drive real instrumented calls through the fakes: an agent with
 * the Module, {@code http} and the fixture Module {@code test/http-ext} (the outer Span of the {@code parent} flag),
 * every trace kept, a capturing output, the Prometheus text and the loader of the fakes.
 */
public abstract class SecurityTestBase {

    /** Packages of the fakes and of the fake application, loaded through the agent's transformer. */
    static final String[] PREFIXES = {"org.springframework.security.", "org.apereo.cas.client.", "com.example.securityapp.",
        "com.example.http."};

    static final String APP = "com.example.securityapp.SecurityScenarios";

    /** Modules the agent starts with; a test that builds Probes itself leaves {@code security} out. */
    protected String[] modules = {"security", "http", "test/http-ext", "metrics"};

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());
    private HttpTextEndpoint endpoint;
    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;

    /** Starts the agent with the tracer on and these properties (key, value pairs) on top of the base's. */
    protected void start(String... props) {
        start(true, props);
    }

    /** Starts the agent with these properties (key, value pairs) on top of the base's. */
    protected void start(boolean tracer, String... props) {
        savedScheduler = TaskScheduler.instance();
        taskScheduler = TestTaskScheduler.instance();
        InstrumentFixture.Builder b = InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), TestModules.http())
            .modules(modules).tracer(tracer)
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0")
            .prop("metrics", "yes").prop("prometheus", "yes").prop("zorka.mbs.autoregister", "no")
            .prop("metrics.attr.exclude", "host");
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
        ZorkaLib zorka = f.agent().getZorkaLib();
        zorka.registerMbs("java", new MBeanServerBuilder().newMBeanServer("test", null, null));
        PerfMonLib perfmon = f.agent().getPerfMonLib();
        Map<String, String> cattr = zorka.mapCfg("metrics.attr.set");
        endpoint = perfmon.httpTextEndpoint("/metrics", 20000, "\n");
        f.agent().getTracerLib().output(perfmon.prometheusPushOutput(zorka.mapCfg("prometheus"), cattr,
            perfmon.attrFilter(cattr, zorka.listCfg("metrics.attr.include"), zorka.listCfg("metrics.attr.exclude")),
            perfmon.sampleFilter(zorka.mapCfg("metrics.filter.include"), zorka.mapCfg("metrics.filter.exclude")),
            endpoint));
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
        if (savedScheduler != null) {
            Field instance = TaskScheduler.class.getDeclaredField("instance");
            instance.setAccessible(true);
            instance.set(null, savedScheduler);
        }
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> authenticate(String mechanism, String outcome, String principal,
                                               String credentials, String flags) {
        return (Map<String, Object>) app.call(APP, "authenticate", mechanism, outcome, principal, credentials,
            flags);
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> authorize(String shape, String decision, String principal, String flags) {
        return (Map<String, Object>) app.call(APP, "authorize", shape, decision, principal, flags);
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> validate(String type, String outcome, String token, String flags) {
        return (Map<String, Object>) app.call(APP, "validate", type, outcome, token, flags);
    }

    protected String name(int symbol) {
        return f.symbols().symbolName(symbol);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    /** Emitted Spans of a Trace Type, in emission order. */
    protected List<TraceRecord> spans(String traceType) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if (r.getMarker() != null && traceType.equals(name(r.getMarker().getTraceId()))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected TraceRecord onlySpan(String traceType) {
        List<TraceRecord> spans = spans(traceType);
        if (spans.size() != 1) {
            throw new AssertionError("expected one " + traceType + " Span, got " + describe(out));
        }
        return spans.get(0);
    }

    protected long zabbix(String key) {
        Object v = f.zabbix(key);
        return v instanceof Number ? ((Number) v).longValue() : -1L;
    }

    protected Object zabbixRaw(String key) {
        return f.zabbix(key);
    }

    /** Lines of the Prometheus text without comments. */
    protected List<String> scrape() {
        taskScheduler.runCycle("*");
        String text = endpoint.handle(HttpMessage.GET("/metrics")).getBodyAsString();
        List<String> lines = new ArrayList<String>();
        for (String l : text.split("\n")) {
            if (!l.isEmpty() && !l.startsWith("#")) {
                lines.add(l);
            }
        }
        return lines;
    }

    /**
     * Value of the one line of {@code metric} that has exactly these labels (each {@code name="value"}, besides
     * attribute labels of the agent); 0 when there is none.
     */
    protected static double value(List<String> lines, String metric, String... labels) {
        double ret = 0;
        int found = 0;
        for (String l : lines) {
            if (!l.startsWith(metric + "{")) {
                continue;
            }
            String body = l.substring(metric.length() + 1, l.indexOf('}'));
            List<String> got = new ArrayList<String>();
            for (String part : body.split(",")) {
                if (part.startsWith("security_") || part.startsWith("error_type")) {
                    got.add(part);
                }
            }
            if (got.size() == labels.length && got.containsAll(Arrays.asList(labels))) {
                ret = Double.parseDouble(l.substring(l.lastIndexOf(' ') + 1));
                found++;
            }
        }
        if (found > 1) {
            throw new AssertionError("more than one line for " + Arrays.asList(labels) + ": " + lines);
        }
        return ret;
    }

    /**
     * The attributes and the stored exceptions (as {@code <class>: <message>}, causes included) of every submitted
     * record and of all of its Call Tree.
     */
    protected List<String> recordedTexts() {
        List<String> ret = new ArrayList<String>();
        synchronized (out) {
            for (TraceRecord r : out) {
                addTexts(r, ret);
            }
        }
        return ret;
    }

    private void addTexts(TraceRecord record, List<String> ret) {
        if (record.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : record.getAttrs().entrySet()) {
                ret.add(name(e.getKey()) + "=" + e.getValue());
            }
        }
        for (SymbolicException e = (SymbolicException) record.getException(); e != null; e = e.getCause()) {
            ret.add(name(e.getClassId()) + ": " + e.getMessage());
        }
        for (int i = 0; i < record.numChildren(); i++) {
            addTexts(record.getChild(i), ret);
        }
    }

    protected String describe(List<TraceRecord> recs) {
        StringBuilder sb = new StringBuilder("[");
        synchronized (recs) {
            for (TraceRecord r : recs) {
                sb.append(r.getMarker() != null ? name(r.getMarker().getTraceId()) : "-").append(':')
                    .append(name(r.getClassId())).append('.').append(name(r.getMethodId())).append(' ');
                if (r.getAttrs() != null) {
                    for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                        sb.append(name(e.getKey())).append('=').append(e.getValue()).append(' ');
                    }
                }
                sb.append("; ");
            }
        }
        return sb.append(']').toString();
    }
}
