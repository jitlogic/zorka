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

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.rest.RestModule;
import com.jitlogic.zorka.instrument.soap.SoapModule;

import javax.xml.namespace.QName;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Apache CXF tracing (Module {@code apache/cxf}): {@code CXF_SOAP_SERVICE} and {@code CXF_REST_SERVICE} (server side)
 * and {@code CXF_WS_CLIENT}. Both server Probes hook {@code ChainInitiationObserver.onMessage}; each begins its
 * {@code http} Span, and records its metric, for messages of its own kind only: a SOAP message feeds
 * {@code soap.server.request.duration}, a REST one {@code jaxrs.server.request.duration}. For a message of the other
 * kind, or of neither, a Probe's enter chain drops the record, so its return, error and submit chains do not run:
 * nothing is traced, marked or counted. {@code CXF_SOAP_SERVICE} and {@code CXF_WS_CLIENT} are in the Probe Group
 * {@code soap} ({@link SoapModule#group()}), {@code CXF_REST_SERVICE} in {@code jaxrs} ({@link RestModule#group()}).
 * The XML capture of the script (never registered) is not ported.
 */
public class CxfModule extends AgentModule {

    /** Record field set by {@link #svcBegin}: {@link #SOAP} or {@link #REST}. */
    static final String KIND = "KIND";

    /** {@link #KIND} of messages of {@code org.apache.cxf.binding.soap.SoapMessage}. */
    static final String SOAP = "SOAP";

    /** {@link #KIND} of the other messages that carry the HTTP method ({@code org.apache.cxf.request.method}). */
    static final String REST = "REST";

    public CxfModule(ModuleContext ctx) {
        super(ctx);
        SoapModule soap = ctx.require(SoapModule.class);
        RestModule rest = ctx.require(RestModule.class);
        TracerModule tm = ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();
        boolean stats = cfg.bool("cxf.stats", true);
        cfg.obsolete("cxf.stats.mbean", "CXF statistics are the metrics soap.server.request.duration and "
            + "jaxrs.server.request.duration");
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        CallMetric soapDuration = stats ? soap.group().metrics().call("soap.server.request.duration", "s",
            "soap.server", "rpc.service", "rpc.method") : null;
        CallMetric restDuration = stats ? rest.group().metrics().call("jaxrs.server.request.duration", "s",
            "jaxrs.server", "http.request.method") : null;

        // the context of a server Span: CXF reads no headers, so it is that of a child of the Span around it
        SpyProcessor context = tm.dtraceEnabled() ? tracer.injectContext(Tracer.DFK_SERVER, null, null) : null;

        soap.group().add(spy.instrument("CXF_SOAP_SERVICE")
            .onEnter(spy.fetchArg("MSG", 1), svcBegin(tracer, SOAP, soap.trace(), soap.traceTime(), context))
            .onError(spy.fetchError("EX"), spy.format(Spy.ERROR_TYPE, "${EX.class.name}"), tracer.markError())
            .onSubmit(
                svcSubmit(tracer, ctx.dyn(), soap.trace()),
                stats ? spy.callStats(soapDuration, "T", "RPC_SERVICE", "RPC_METHOD") : null)
            .include(spy.byMethod("org.apache.cxf.transport.ChainInitiationObserver", "onMessage")));

        rest.group().add(spy.instrument("CXF_REST_SERVICE")
            .onEnter(spy.fetchArg("MSG", 1), svcBegin(tracer, REST, soap.trace(), rest.traceTime(), context))
            .onError(spy.fetchError("EX"), spy.format(Spy.ERROR_TYPE, "${EX.class.name}"), tracer.markError())
            .onSubmit(
                svcSubmit(tracer, ctx.dyn(), soap.trace()),
                stats ? spy.subchain(HttpModule.methodLabel("HTTP_METHOD", "METHOD_LABEL"),
                    spy.callStats(restDuration, "T", "METHOD_LABEL")) : null)
            .include(spy.byMethod("org.apache.cxf.transport.ChainInitiationObserver", "onMessage")));

        soap.group().add(spy.instrument("CXF_WS_CLIENT")
            .onEnter(spy.fetchArg("MDESC", 2),
                soap.trace() ? spy.subchain(
                    tracer.begin(TraceTypes.HTTP, soap.traceTime()),
                    tracer.formatAttr("span.kind", "CLIENT"),
                    tm.dtraceEnabled() ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "rpc.method", "${MDESC.name}",
                        "rpc.service", "${MDESC.declaringClass.name}")
                ) : null)
            .include(spy.byMethod("org.apache.cxf.jaxws.JaxWsClientProxy", "invoke")));

        ZabbixModule.tagMetadata(ctx, "CXF");
    }

    /** @return the value of the key, or null when the map has none or throws (a missing value) */
    private static Object get(Map<?, ?> map, String key) {
        try {
            return map.get(key);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * @return {@link #SOAP} for a {@code SoapMessage}, else {@link #REST} for a message with
     *         {@code org.apache.cxf.request.method}, else null; the order is that of a SOAP message over HTTP, which
     *         carries the method key too
     */
    static String kind(Map<?, ?> msg) {
        if ("org.apache.cxf.binding.soap.SoapMessage".equals(msg.getClass().getName())) {
            return SOAP;
        }
        return get(msg, "org.apache.cxf.request.method") != null ? REST : null;
    }

    /**
     * Classifies a server message and, when it is of {@code kind}, sets {@link #KIND}, {@code CONTENT_IN} and
     * {@code CONTENT_OUT} (they feed the metric choice, so this runs whether tracing is on or not) and, when
     * {@code trace}, begins its {@code http} trace ({@code span.kind=SERVER}). The CXF {@code Message}
     * ({@code MSG}) is a {@link Map}.
     *
     * @param kind        {@link #SOAP} or {@link #REST}
     * @param trace       begin the trace
     * @param traceTimeMs minimum trace time of the traces, milliseconds ({@code soap.trace.time} or
     *                    {@code rest.trace.time})
     * @param context     gives the trace begun here its trace context; null for none
     * @return the processor; it returns null (the Probe skips the call) for a message of another kind and for
     *         anything that is not a {@link Map}
     */
    static SpyProcessor svcBegin(final Tracer tracer, final String kind, final boolean trace, long traceTimeMs,
                                 final SpyProcessor context) {
        // Tracer.traceBegin takes nanoseconds; the configuration keys are milliseconds
        final long traceTime = TimeUnit.MILLISECONDS.toNanos(traceTimeMs);
        return rec -> {
            Object m = rec.get("MSG");
            if (!(m instanceof Map) || !kind.equals(kind((Map<?, ?>) m))) {
                return null;
            }
            Map<?, ?> msg = (Map<?, ?>) m;
            rec.put(KIND, kind);
            if (SOAP.equals(kind)) {
                rec.put("CONTENT_IN", "XML_IN");
                rec.put("CONTENT_OUT", "XML_OUT");
            } else {
                rec.put("CONTENT_IN", contentType(get(msg, "Content-Type"), "_IN"));
                rec.put("CONTENT_OUT", contentType(get(msg, "Accept"), "_OUT"));
            }
            if (trace) {
                begin(tracer, traceTime, context, rec);
            }
            return rec;
        };
    }

    private static void begin(Tracer tracer, long traceTime, SpyProcessor context, Map<String, Object> rec) {
        tracer.traceBegin(TraceTypes.HTTP, traceTime);
        tracer.newAttr("span.kind", "SERVER");
        // only after the Span is begun: without one it would work on the Span around the call
        if (context != null) {
            context.process(rec);
        }
    }

    private static String contentType(Object ct, String suffix) {
        return ("text/xml".equals(ct) ? "XML" : "application/json".equals(ct) ? "JSON" : "MSG") + suffix;
    }

    /**
     * Reads the incoming message into record fields, which the metric labels need whether tracing is on or not:
     * {@code RPC_SERVICE} (always null: CXF has no service name at this point), {@code RPC_METHOD} (the WSDL
     * operation, or null), {@code HTTP_METHOD}; with {@code trace} also attaches {@code url.full}, {@code rpc.method}
     * or {@code url.query} (the query string without {@code ?}), and {@code http.request.method} to the trace. Ends
     * quietly when the message has no exchange or in-message.
     */
    static SpyProcessor svcSubmit(final Tracer tracer, final Dyn dyn, final boolean trace) {
        return rec -> {
            Object exchange = dyn.call(rec.get("MSG"), "getExchange");
            Object in = dyn.call(exchange, "getInMessage");
            if (!(in instanceof Map)) {
                return rec;
            }
            Map<?, ?> msgIn = (Map<?, ?>) in;

            Object service = msgIn.get("org.apache.cxf.request.url");
            if (service != null && trace) {
                tracer.newAttr("url.full", service);
            }

            Object operation = msgIn.get("javax.xml.ws.wsdl.operation");
            if (operation == null) {
                operation = msgIn.get("jakarta.xml.ws.wsdl.operation"); // CXF 4
            }
            Object method = null;
            if (operation instanceof QName) {
                method = ((QName) operation).getLocalPart();
            } else if (operation != null) {
                method = dyn.call(operation, "getLocalPart"); // a QName class bundled with the application
            }
            rec.put("RPC_SERVICE", null);
            rec.put("RPC_METHOD", method);
            if (trace) {
                if (method != null) {
                    tracer.newAttr("rpc.method", method);
                } else {
                    Object qs = msgIn.get("org.apache.cxf.message.Message.QUERY_STRING");
                    if (qs != null && !qs.toString().isEmpty()) {
                        tracer.newAttr("url.query", qs);
                    }
                }
            }

            Object httpMethod = msgIn.get("org.apache.cxf.request.method");
            rec.put("HTTP_METHOD", httpMethod);
            if (httpMethod != null && trace) {
                tracer.newAttr("http.request.method", httpMethod);
            }
            return rec;
        };
    }
}
