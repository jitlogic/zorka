package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.util.HashMap;
import java.util.Map;

/**
 * What the annotations of one method do on each call, on the application's thread. Every output is isolated: a failure in
 * one stops no other, is not logged (it would be on every call) and never reaches the application. Immutable; the state
 * of a call is a {@link Call} in its record.
 */
final class MethodProbe {

    /** Record field from which {@link SpanAttr#processor} takes the value. */
    static final String SPAN_FIELD = ".SPAN";

    /** An attribute of the method in the Call Tree, or of its own Span. */
    static final class TraceAttr {
        final int id;
        final Value value;

        /** @param id {@link Tracer#attrId} of the name */
        TraceAttr(int id, Value value) {
            this.id = id;
            this.value = value;
        }
    }

    /** An attribute of the nearest Span. */
    static final class SpanAttr {
        final SpyProcessor processor;
        final Value value;

        /** @param processor sets the attribute from {@link #SPAN_FIELD} */
        SpanAttr(SpyProcessor processor, Value value) {
            this.processor = processor;
            this.value = value;
        }
    }

    /** {@link Tracer#attrId} of the attributes that a Span of {@code @Trace} gets under fixed names. */
    static final class SpanIds {
        final int component;
        final int operation;
        final int threadId;
        final int threadName;
        final int errorType;

        SpanIds(Tracer tracer) {
            this.component = tracer.attrId("component");
            this.operation = tracer.attrId("app.operation");
            this.threadId = tracer.attrId("thread.id");
            this.threadName = tracer.attrId("thread.name");
            this.errorType = tracer.attrId("error.type");
        }
    }

    /** The Span of {@code @Trace}. */
    static final class SpanRule {
        final String type;
        final long minNanos;
        final Value when;
        final Value operation;
        final SpanIds ids;
        final SpyProcessor[] common;

        /**
         * @param minNanos shortest duration, negative for the tracer's
         * @param when     condition, null for always
         * @param common   what every Span of the agent also gets, run on a record of its own
         */
        SpanRule(String type, long minNanos, Value when, Value operation, SpanIds ids, SpyProcessor[] common) {
            this.type = type;
            this.minNanos = minNanos;
            this.when = when;
            this.operation = operation;
            this.ids = ids;
            this.common = common;
        }
    }

    private final Tracer tracer;
    private final int slots;
    /** False: there is no work at entry, and so no {@link Call} yet at exit. */
    private final boolean hasEntry;
    /** The duration is needed: by a metric, or as {@code time} in an expression, which alone puts it in the record. */
    private final boolean timed;
    private final boolean usesTime;
    private final SpanRule span;
    private final SpanAttr[] spanAttrs;
    private final TraceAttr[] traceAttrs;
    private final FailureRules failures;
    private final MetricOutput[] metrics;
    /** Values of the entry that only the exit uses. */
    private final Value[] kept;

    /**
     * @param timed    true when the duration is needed
     * @param usesTime true when an expression uses it, so {@code timed} is true as well
     * @param span     null without {@code @Trace}
     * @param failures null when nothing depends on the outcome
     */
    MethodProbe(Tracer tracer, int slots, boolean hasEntry, boolean timed, boolean usesTime, SpanRule span, SpanAttr[] spanAttrs,
                TraceAttr[] traceAttrs, FailureRules failures, MetricOutput[] metrics, Value[] kept) {
        this.tracer = tracer;
        this.slots = slots;
        this.hasEntry = hasEntry;
        this.timed = timed;
        this.usesTime = usesTime;
        this.span = span;
        this.spanAttrs = spanAttrs;
        this.traceAttrs = traceAttrs;
        this.failures = failures;
        this.metrics = metrics;
        this.kept = kept;
    }

    /** Processor of the entry. The record is always returned: without it the exit would be skipped. */
    Map<String, Object> enter(Map<String, Object> record) {
        try {
            Call call = new Call(this, slots);
            call.inTrace = inTrace();
            writeSpanAttrs(call, record); // before a Span of its own begins: afterwards the tracer finds only that one
            beginSpan(call, record);
            writeTraceAttrs(call, record);
            for (Value v : kept) {
                v.get(call, record);
            }
            record.put(Call.FIELD, call); // only now: an exit without it does nothing, one with half of it would lie
            if (timed) {
                call.start = System.nanoTime();
            }
        } catch (Throwable e) {
            // the call goes on without its annotations
        }
        return record;
    }

    /** Processor of the normal return. */
    Map<String, Object> returned(Map<String, Object> record) {
        return exit(record, false);
    }

    /** Processor of the exit with an exception. */
    Map<String, Object> failed(Map<String, Object> record) {
        return exit(record, true);
    }

    private Map<String, Object> exit(Map<String, Object> record, boolean threw) {
        try {
            long now = timed ? System.nanoTime() : 0;
            Call call;
            if (hasEntry) {
                Object entered = record.get(Call.FIELD);
                if (!(entered instanceof Call) || ((Call) entered).probe != this) {
                    return record; // the class was retransformed or the Module restarted during the call
                }
                call = (Call) entered;
            } else {
                call = new Call(this, slots);
                call.inTrace = inTrace();
            }
            call.ended = true;
            call.threw = threw;
            if (usesTime) {
                record.put("time", (now - call.start) / 1e6);
            }
            String errorType = failures != null ? failures.errorType(call, record) : null;
            writeSpanAttrs(call, record);
            writeTraceAttrs(call, record);
            endSpan(call, errorType);
            for (MetricOutput m : metrics) {
                try {
                    m.update(call, record, now - call.start, errorType);
                } catch (Throwable e) {
                    // only this one
                }
            }
        } catch (Throwable e) {
            // see enter()
        }
        return record;
    }

    private void beginSpan(Call call, Map<String, Object> record) {
        if (span == null) {
            return;
        }
        try {
            if (span.when == null || Boolean.TRUE.equals(span.when.get(call, record))) {
                call.began = tracer.traceBeginIfNone(span.type, span.minNanos);
                call.ownSpan = true;
                call.inTrace = true;
                if (call.began) {
                    tracer.newAttrById(span.ids.component, span.type);
                }
                Object operation = span.operation.get(call, record);
                if (operation != null) {
                    tracer.newAttrById(span.ids.operation, operation);
                }
                if (call.began) {
                    describeSpan();
                }
            }
        } catch (Throwable e) {
            // the attributes still go to the method
        }
    }

    /** Gives a Span begun here what {@link Tracer#begin} and the Probes of other Modules give theirs. */
    private void describeSpan() {
        Thread t = Thread.currentThread();
        tracer.newAttrById(span.ids.threadId, Long.toString(t.getId()));
        tracer.newAttrById(span.ids.threadName, t.getName());
        // not the record of the call: the tracer's fields could replace a parameter of that name
        Map<String, Object> own = new HashMap<String, Object>(4);
        for (SpyProcessor p : span.common) {
            p.process(own);
        }
    }

    /**
     * Has the Span of the method agree with the outcome. Without such a Span nothing is marked: the flag would go to the
     * nearest one, for example the HTTP request. An exception that is not ignored is marked by the tracer.
     */
    private void endSpan(Call call, String errorType) {
        if (failures == null || !call.ownSpan) {
            return;
        }
        try {
            if (call.threw) {
                if (errorType == null && call.began) {
                    tracer.traceErrorExpected();
                }
            } else if (errorType != null) {
                tracer.newFlags(Tracer.ERROR_MARK); // not SUBMIT_TRACE: a short call is dropped, failed or not
                tracer.newAttrById(span.ids.errorType, errorType);
            }
        } catch (Throwable e) {
            // the metrics still count the call
        }
    }

    private boolean inTrace() {
        return (spanAttrs.length > 0 || traceAttrs.length > 0) && tracer.inTrace();
    }

    /** Writes the attributes whose values belong to this end of the call. */
    private void writeSpanAttrs(Call call, Map<String, Object> record) {
        if (!call.inTrace) {
            return;
        }
        for (SpanAttr a : spanAttrs) {
            if (a.value.atExit() == call.ended) {
                try {
                    record.put(SPAN_FIELD, a.value.get(call, record)); // null is not recorded
                    a.processor.process(record);
                } catch (Throwable e) {
                    // only this one
                }
            }
        }
    }

    private void writeTraceAttrs(Call call, Map<String, Object> record) {
        if (!call.inTrace) {
            return;
        }
        for (TraceAttr a : traceAttrs) {
            if (a.value.atExit() == call.ended) {
                try {
                    Object value = a.value.get(call, record);
                    if (value != null) {
                        tracer.newAttrById(a.id, value);
                    }
                } catch (Throwable e) {
                    // only this one
                }
            }
        }
    }
}
