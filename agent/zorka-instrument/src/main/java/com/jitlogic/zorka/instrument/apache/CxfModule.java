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
 * Apache CXF tracing (Module {@code apache/cxf}): {@code CXF_SERVICE} (server side, SOAP and REST) and
 * {@code CXF_WS_CLIENT}. Both are {@code http} traces; a SOAP message feeds {@code soap.server.request.duration}, a
 * REST one {@code jaxrs.server.request.duration}. The XML capture of the script (never registered) is not ported.
 */
public class CxfModule extends AgentModule {

    /** Record field set by {@link #svcBegin}: {@code SOAP}, {@code REST}, or absent for other messages. */
    static final String KIND = "KIND";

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
        CallMetric soapDuration = stats ? ctx.metrics().call("soap.server.request.duration", "s", "soap.server",
            "rpc.service", "rpc.method") : null;
        CallMetric restDuration = stats ? ctx.metrics().call("jaxrs.server.request.duration", "s", "jaxrs.server",
            "http.request.method") : null;

        spy.add(spy.instrument("CXF_SERVICE")
            .onEnter(spy.fetchArg("MSG", 1), svcBegin(tracer, soap.trace(), soap.traceTime(), rest.traceTime()))
            .onError(spy.fetchError("EX"), spy.format(Spy.ERROR_TYPE, "${EX.class.name}"), tracer.markError())
            .onSubmit(
                svcSubmit(tracer, ctx.dyn(), soap.trace()),
                stats ? spy.subchain(ofKind("SOAP"), spy.callStats(soapDuration, "T", "RPC_SERVICE", "RPC_METHOD"))
                    : null,
                stats ? spy.subchain(ofKind("REST"), HttpModule.methodLabel("HTTP_METHOD", "METHOD_LABEL"),
                    spy.callStats(restDuration, "T", "METHOD_LABEL")) : null)
            .include(spy.byMethod("org.apache.cxf.transport.ChainInitiationObserver", "onMessage")));

        spy.add(spy.instrument("CXF_WS_CLIENT")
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

    /** Passes on the records of that kind ({@link #KIND}); for the others the rest of the subchain is skipped. */
    private static SpyProcessor ofKind(final String kind) {
        return rec -> kind.equals(rec.get(KIND)) ? rec : null;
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
     * Classifies a server message ({@link #KIND}, {@code CONTENT_IN}, {@code CONTENT_OUT}: they feed the metric
     * choice, so this runs whether tracing is on or not) and, when {@code trace}, begins its {@code http} trace
     * ({@code span.kind=SERVER}) for a SOAP or REST message. The CXF {@code Message} ({@code MSG}) is a {@link Map}.
     *
     * @param trace           begin the trace
     * @param soapTraceTimeMs minimum trace time of SOAP traces, milliseconds ({@code soap.trace.time})
     * @param restTraceTimeMs minimum trace time of REST traces, milliseconds ({@code rest.trace.time})
     */
    static SpyProcessor svcBegin(final Tracer tracer, final boolean trace, long soapTraceTimeMs,
                                 long restTraceTimeMs) {
        // Tracer.traceBegin takes nanoseconds; the configuration keys are milliseconds
        final long soapTraceTime = TimeUnit.MILLISECONDS.toNanos(soapTraceTimeMs);
        final long restTraceTime = TimeUnit.MILLISECONDS.toNanos(restTraceTimeMs);
        return rec -> {
            Object m = rec.get("MSG");
            if (!(m instanceof Map)) {
                return rec;
            }
            Map<?, ?> msg = (Map<?, ?>) m;
            if ("org.apache.cxf.binding.soap.SoapMessage".equals(msg.getClass().getName())) {
                rec.put(KIND, "SOAP");
                rec.put("CONTENT_IN", "XML_IN");
                rec.put("CONTENT_OUT", "XML_OUT");
                begin(tracer, trace, soapTraceTime);
            } else if (get(msg, "org.apache.cxf.request.method") != null) {
                rec.put(KIND, "REST");
                rec.put("CONTENT_IN", contentType(get(msg, "Content-Type"), "_IN"));
                rec.put("CONTENT_OUT", contentType(get(msg, "Accept"), "_OUT"));
                begin(tracer, trace, restTraceTime);
            } else {
                rec.put("CONTENT_IN", "MSG_IN");
                rec.put("CONTENT_OUT", "MSG_OUT");
            }
            return rec;
        };
    }

    private static void begin(Tracer tracer, boolean trace, long traceTime) {
        if (trace) {
            tracer.traceBegin(TraceTypes.HTTP, traceTime);
            tracer.newAttr("span.kind", "SERVER");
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
