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
package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.apache.CamelRouteRuns.Run;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The Probes of Probe Group {@code camel}.
 *
 * <ul>
 *   <li>{@code CAMEL_ROUTE}: {@code Pipeline.process(Exchange, AsyncCallback)} of a {@code RoutePipeline}: begins the
 *       {@code integration} Span of an exchange that enters its first route. When the frame returns before the exchange is
 *       completed (routing goes on on another thread), the Span is detached under the exchange.</li>
 *   <li>{@code CAMEL_COMPLETE}: {@code UnitOfWork.done(Exchange)}, on any thread: the exchange is completed; ends a
 *       detached Span.</li>
 *   <li>{@code CAMEL_ENDPOINT}: {@code Producer.process}: an {@code integration} Span per send, inside a Span of the
 *       thread or, on a thread without one, of an exchange whose route Span is detached. It shows the scheme of the
 *       endpoint's URI and never the URI.</li>
 * </ul>
 *
 * <p>The return value of {@code process} says nothing about completion (it is always false). Application objects are
 * only read, through views; no processor throws.</p>
 */
final class CamelProbes {

    static final String ROUTE = "integration.route";
    static final String ENDPOINT = "integration.endpoint";
    static final String FUNCTION = "code.function.name";
    static final String CONTEXT = "camel.context.name";
    static final String REDELIVERIES = "integration.redelivery.count";
    static final String ERROR_TYPE = "error.type";

    private static final String EXCHANGE = "org.apache.camel.Exchange";
    private static final String CALLBACK = "org.apache.camel.AsyncCallback";
    private static final String PIPELINE = "org.apache.camel.processor.Pipeline";
    private static final String ROUTE_PIPELINE = "org.apache.camel.processor.RoutePipeline";
    private static final String UNIT_OF_WORK = "org.apache.camel.spi.UnitOfWork";
    private static final String PRODUCER = "org.apache.camel.Producer";
    private static final String COMPONENT = "org.apache.camel.component.";
    private static final String REDELIVERY_HEADER = "CamelRedeliveryCounter";

    /** Record field of a route's {@link Run}. */
    private static final String F_RUN = "RUN";
    /** Record field of what {@link #sending} held before this Span; {@link #F_SPAN} tells that the Span set it. */
    private static final String F_OUTER = "OUTER";
    /** Record field set once the Probe has begun its Span. */
    private static final String F_SPAN = "SPAN";
    /** Record field set when the Span of a send continues a detached route Span: it is begun already. */
    private static final String F_RESUMED = "RESUMED";

    /** In {@link #sending}: the innermost Camel Span of the thread is a route's. */
    private static final Object NO_SEND = new Object();

    private final ModuleContext ctx;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final CallMetric metric;
    private final boolean trace;
    private final boolean dtrace;
    private final int dtraceFlags;
    private final SpyProcessor markError;
    private final SpyProcessor detach;
    private final CamelRouteRuns runs = new CamelRouteRuns();

    /**
     * The exchange that the thread's innermost Camel endpoint Span sends, so that a producer called by another one with
     * the same exchange makes no second Span; {@link #NO_SEND} inside a route Span, nothing outside Camel Spans.
     */
    private final ThreadLocal<Object> sending = new ThreadLocal<Object>();

    CamelProbes(ModuleContext ctx, Metrics metrics, TracerModule tm) {
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.trace = tm.traceEnabled();
        this.dtrace = tm.dtraceEnabled();
        this.dtraceFlags = tm.dtraceInputFlags();
        this.metric = metrics.call("integration.route.duration", "s", "integration.route", ROUTE);
        this.markError = tracer.markError();
        this.detach = tracer.asyncDetach("EXCH");
    }

    SpyDefinition route() {
        return spy.instrument("CAMEL_ROUTE")
            .include(spy.byMethod(0, PIPELINE, "process", null, EXCHANGE, CALLBACK))
            .onEnter(args(spy.fetchArg("THIS", 0), spy.fetchArg("EXCH", 1),
                routeEnter(),
                dtrace ? incomingContext() : null,
                trace ? tracer.begin(TraceTypes.INTEGRATION) : null,
                dtrace ? tracer.dtraceInput(dtraceFlags, Tracer.DFK_CONSUMER) : null,
                trace ? contextName() : null,
                trace ? tracer.formatAttrs(ctx.agentAttrs()) : null,
                trace ? tracer.attr(ROUTE, ROUTE) : null,
                trace ? tracer.attr(CONTEXT, CONTEXT) : null,
                trace ? spanBegun(false) : null))
            .onReturn(routeExit())
            .onError(spy.fetchError("ERR"), routeExit());
    }

    SpyDefinition complete() {
        return spy.instrument("CAMEL_COMPLETE")
            .include(spy.byAnyInterfaceAndMethod(0, UNIT_OF_WORK, "done", null, EXCHANGE))
            .onEnter(spy.fetchArg("EXCH", 1), exchangeDone());
    }

    /** Only with the tracer on. */
    SpyDefinition endpoint() {
        return spy.instrument("CAMEL_ENDPOINT")
            .include(
                spy.byAnyInterfaceAndMethod(0, PRODUCER, "process", null, EXCHANGE, Spy.SM_NOARGS),
                spy.byAnyInterfaceAndMethod(0, PRODUCER, "process", null, EXCHANGE, CALLBACK, Spy.SM_NOARGS),
                spy.byMethod(COMPONENT + "http.HttpProducer", "process"),
                spy.byMethod(COMPONENT + "direct.DirectProducer", "process"),
                spy.byMethod(COMPONENT + "direct.DirectBlockingProducer", "process"),
                spy.byMethod(COMPONENT + "directvm.DirectVmProducer", "process"),
                spy.byMethod(COMPONENT + "directvm.DirectVmBlockingProducer", "process"))
            .onEnter(args(spy.fetchArg("THIS", 0), spy.fetchArg("EXCH", 1),
                sendEnter(),
                spy.subchain(rec -> rec.containsKey(F_RESUMED) ? null : rec, tracer.begin(TraceTypes.INTEGRATION)),
                dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                endpointNames(),
                tracer.formatAttrs(ctx.agentAttrs()),
                tracer.attr(ENDPOINT, ENDPOINT),
                tracer.attr(FUNCTION, FUNCTION),
                spanBegun(true)))
            .onReturn(sendExit())
            .onError(spy.fetchError("ERR"), sendExit());
    }

    /**
     * Lets a send pass that is to be a Span: not one inside the Span of a send of the same exchange, and on a thread
     * without a Span only when the exchange has a detached route Span, which it then continues.
     */
    private SpyProcessor sendEnter() {
        return rec -> {
            Object exchange = rec.get("EXCH");
            if (tracer.inTrace()) {
                return exchange != null && sending.get() == exchange ? null : rec;
            }
            Run run = runs.get(exchange);
            if (run == null || !run.detached) {
                return null;
            }
            tracer.resumeContext(exchange, TraceTypes.INTEGRATION);
            if (!tracer.inTrace()) {
                return null;
            }
            // a Span begun by resumeContext has no thread name of its own, unlike the other sends
            tracer.newAttr("thread.name", Thread.currentThread().getName());
            rec.put(F_RESUMED, Boolean.TRUE);
            return rec;
        };
    }

    private SpyProcessor endpointNames() {
        return rec -> {
            Object producer = rec.get("THIS");
            Object uri = null;
            try {
                CamelEndpointView e = dyn.as(CamelProducerView.class, producer).getEndpoint();
                uri = e != null ? e.getEndpointUri() : null;
            } catch (Throwable e) {
                // never into the application
            }
            rec.put(ENDPOINT, scheme(uri));
            if (producer != null) {
                rec.put(FUNCTION, producer.getClass().getName() + ".process");
            }
            return rec;
        };
    }

    /** @return the scheme of an endpoint URI, {@code unknown} when it has no valid one */
    private static String scheme(Object uri) {
        String s = uri instanceof String ? (String) uri : "";
        int end = s.indexOf(':');
        for (int i = 0; i < end; i++) {
            char c = s.charAt(i);
            boolean letter = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
            if (!letter && (i == 0 || !(c >= '0' && c <= '9' || c == '+' || c == '.' || c == '-'))) {
                return "unknown";
            }
        }
        return end > 0 ? s.substring(0, end) : "unknown";
    }

    /** The error of a send is what it threw, else what an async producer left on the exchange. */
    private SpyProcessor sendExit() {
        return rec -> {
            spanEnded(rec);
            Object error = rec.get("ERR");
            if (error == null) {
                try {
                    error = dyn.as(CamelExchangeView.class, rec.get("EXCH")).getException();
                } catch (Throwable e) {
                    // never into the application
                }
            }
            if (error != null) {
                tracer.newAttr(ERROR_TYPE, error.getClass().getName());
                markError.process(rec);
            }
            return rec;
        };
    }

    /** Last at entry: the thread's innermost Camel Span is this one, a send of the exchange or a route. */
    private SpyProcessor spanBegun(boolean send) {
        return rec -> {
            rec.put(F_OUTER, sending.get());
            rec.put(F_SPAN, Boolean.TRUE);
            sending.set(send ? rec.get("EXCH") : NO_SEND);
            return rec;
        };
    }

    /** First at exit: undoes {@link #spanBegun}. */
    private void spanEnded(Map<String, Object> rec) {
        if (rec.containsKey(F_SPAN)) {
            Object outer = rec.get(F_OUTER);
            if (outer != null) {
                sending.set(outer);
            } else {
                sending.remove();
            }
        }
    }

    /** Lets only the first route of an exchange pass, with its new run; everything else drops the record. */
    private SpyProcessor routeEnter() {
        return rec -> {
            Object pipeline = rec.get("THIS");
            if (pipeline == null || !ROUTE_PIPELINE.equals(pipeline.getClass().getName())) {
                return null;
            }
            Run run = runs.enter(rec.get("EXCH"));
            if (run == null) {
                return null;
            }
            rec.put(F_RUN, run);
            try {
                run.routeId = text(dyn.as(CamelPipelineView.class, pipeline).getRouteId());
                rec.put(ROUTE, run.routeId);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** Copies the trace context headers of the message for {@code dtraceInput}, when the Span will start a trace. */
    private SpyProcessor incomingContext() {
        return rec -> {
            try {
                if (!tracer.inTrace()) {
                    CamelMessageView in = dyn.as(CamelExchangeView.class, rec.get("EXCH")).getIn();
                    if (in != null) {
                        for (String name : Tracer.CTX_HEADERS) {
                            Object v = in.getHeader(name);
                            if (v instanceof String) {
                                rec.put(name, v);
                            } else if (v instanceof byte[]) {
                                rec.put(name, new String((byte[]) v, StandardCharsets.UTF_8));
                            }
                        }
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    private SpyProcessor contextName() {
        return rec -> {
            try {
                CamelContextView c = dyn.as(CamelExchangeView.class, rec.get("EXCH")).getContext();
                rec.put(CONTEXT, c != null ? text(c.getName()) : null);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** End of the frame that began the Span: records a completed exchange, or detaches the Span of one that is not. */
    private SpyProcessor routeExit() {
        return rec -> {
            spanEnded(rec);
            Object o = rec.get(F_RUN);
            if (!(o instanceof Run)) {
                return rec;
            }
            Run run = (Run) o;
            Object exchange = rec.get("EXCH");
            if (!run.mapped() && run.completing()) {
                complete(run, exchange, rec.get("ERR"));
            }
            if (!run.completed()) {
                if (trace) {
                    detach.process(rec);
                }
                run.detached = true;
                if (run.completed()) {
                    apply(run, exchange, null);
                }
            } else {
                apply(run, exchange, rec);
            }
            return rec;
        };
    }

    /** The exchange is completed: for a run whose frame is left, records it; else the frame will. */
    private SpyProcessor exchangeDone() {
        return rec -> {
            Object exchange = rec.get("EXCH");
            Run run = runs.get(exchange);
            if (run != null && run.completing()) {
                complete(run, exchange, null);
                if (run.detached) {
                    apply(run, exchange, null);
                }
            }
            return null;
        };
    }

    /** Stores the redelivery count and the error of the exchange (else {@code thrown}) in the run. */
    private void complete(Run run, Object exchange, Object thrown) {
        long redeliveries = 0;
        Object error = null;
        try {
            CamelExchangeView e = dyn.as(CamelExchangeView.class, exchange);
            error = e.getException();
            CamelMessageView in = e.getIn();
            Object count = in != null ? in.getHeader(REDELIVERY_HEADER) : null;
            redeliveries = count instanceof Number ? ((Number) count).longValue() : 0;
        } catch (Throwable e) {
            // never into the application
        }
        run.complete(redeliveries, error != null ? error : thrown);
    }

    /**
     * Records a completed run, once, and forgets it.
     *
     * @param frame record of the route's frame when the Span is still the frame's; null for a detached Span
     */
    private void apply(Run run, Object exchange, Map<String, Object> frame) {
        if (!run.apply()) {
            return;
        }
        Object error = run.takeError();
        String errorType = error != null ? error.getClass().getName() : null;
        Object redeliveries = run.redeliveries() > 0 ? run.redeliveries() : null;
        if (trace && frame != null) {
            if (redeliveries != null) {
                tracer.newAttr(REDELIVERIES, redeliveries);
            }
            if (errorType != null) {
                tracer.newAttr(ERROR_TYPE, errorType);
                markError.process(frame);
            }
        } else if (trace) {
            tracer.asyncSpanAttr(exchange, REDELIVERIES, redeliveries);
            tracer.asyncSpanAttr(exchange, ERROR_TYPE, errorType);
            tracer.asyncSpanEnd(exchange, error);
        }
        metric.record(run.duration(), errorType, run.routeId);
        runs.drop(exchange, run);
    }

    /** @return {@code toString()} of the value, null when there is none */
    private static String text(Object o) {
        return o != null ? o.toString() : null;
    }

    /** The arguments that are not null. */
    private static SpyDefArg[] args(SpyDefArg... args) {
        List<SpyDefArg> ret = new ArrayList<SpyDefArg>();
        for (SpyDefArg a : args) {
            if (a != null) {
                ret.add(a);
            }
        }
        return ret.toArray(new SpyDefArg[0]);
    }
}
