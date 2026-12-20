package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.jms.fake.JakartaDestinations;
import com.jitlogic.zorka.instrument.jms.fake.JavaxDestinations;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The {@code jms} Module with tracer, distributed tracing ({@code w3c} unless given) and no minimum trace time;
 * Probe calls through the real submitter and guards ({@link NestedCalls}), by Probe suffix in one namespace; every
 * submitted Span captured.
 */
final class JmsFixture implements AutoCloseable {

    static final String CLIENT = "com.example.jms.Client";

    final String ns;
    final InstrumentFixture fixture;
    final NestedCalls calls;
    private final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    JmsFixture(String ns, String... props) {
        this.ns = ns;
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).dtrace(true).modules("jms")
            .prop("tracer.min.trace.time", "0").prop("tracer.propagation", "w3c");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        calls = new NestedCalls(fixture);
        fixture.agent().getTracerLib().output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return out.add((TraceRecord) obj);
            }
        });
    }

    /** @return the Probe name of a suffix in this namespace ({@code SEND} → {@code JAVAX_JMS_SEND}) */
    String sdef(String suffix) {
        return suffix.startsWith("SPRING_") ? suffix : ns.toUpperCase() + "_JMS_" + suffix;
    }

    /** A call of the Probe {@code suffix} with {@code this} and the arguments in {@code args}. */
    Object call(String suffix, Object[] args, NestedCalls.Body body) {
        try {
            return calls.call(sdef(suffix), CLIENT, suffix.toLowerCase(), args, body);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    Object queue(String name) {
        return "javax".equals(ns) ? JavaxDestinations.queue(name) : JakartaDestinations.queue(name);
    }

    Object temporaryQueue(String name) {
        return "javax".equals(ns) ? JavaxDestinations.temporaryQueue(name) : JakartaDestinations.temporaryQueue(name);
    }

    Object temporaryTopic(String name) {
        return "javax".equals(ns) ? JavaxDestinations.temporaryTopic(name) : JakartaDestinations.temporaryTopic(name);
    }

    /** @return the submitted Spans, nested ones included, dropped ones excluded, in pre-order */
    List<TraceRecord> spans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                collect(r, ret);
            }
        }
        return ret;
    }

    private static void collect(TraceRecord r, List<TraceRecord> ret) {
        // A nested Span is submitted on its own and is part of its parent's Call Tree too
        if (r.hasFlag(TraceRecord.TRACE_BEGIN) && r.getMarker() != null && !containsSame(ret, r)
            && !r.getMarker().hasFlag(TraceMarker.DROP_TRACE)) {
            ret.add(r);
        }
        if (r.getChildren() != null) {
            for (TraceRecord c : r.getChildren()) {
                collect(c, ret);
            }
        }
    }

    private static boolean containsSame(List<TraceRecord> l, TraceRecord r) {
        for (TraceRecord x : l) {
            if (x == r || (x.getMarker() == r.getMarker())) {
                return true;
            }
        }
        return false;
    }

    /** @return the Spans whose {@code messaging.operation.type} is {@code op} */
    List<TraceRecord> spans(String op) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        for (TraceRecord r : spans()) {
            if (op.equals(attrs(r).get("messaging.operation.type"))) {
                ret.add(r);
            }
        }
        return ret;
    }

    TraceRecord only(String op) {
        List<TraceRecord> s = spans(op);
        if (s.size() != 1) {
            throw new AssertionError("expected one " + op + " Span, got " + describe());
        }
        return s.get(0);
    }

    Map<String, Object> attrs(TraceRecord r) {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        if (r.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                ret.put(fixture.symbols().symbolName(e.getKey()), e.getValue());
            }
        }
        return ret;
    }

    String type(TraceRecord r) {
        return fixture.symbols().symbolName(r.getMarker().getTraceId());
    }

    static DTraceContext ctx(TraceRecord r) {
        return r.getMarker().getDstate();
    }

    static boolean isError(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    String describe() {
        StringBuilder sb = new StringBuilder("[");
        for (TraceRecord r : spans()) {
            sb.append(type(r)).append(attrs(r)).append("; ");
        }
        return sb.append(']').toString();
    }

    /** @return the value of a Zabbix key, 0 for a series that does not exist yet */
    long zabbix(String key) {
        Object v = fixture.zabbix(key);
        return v instanceof Number ? ((Number) v).longValue() : 0L;
    }

    @Override
    public void close() {
        fixture.close();
    }
}
