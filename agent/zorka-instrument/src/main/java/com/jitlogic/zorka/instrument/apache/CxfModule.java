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
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.rest.RestModule;
import com.jitlogic.zorka.instrument.soap.SoapModule;

import javax.xml.namespace.QName;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Apache CXF tracing (Module {@code apache/cxf}): {@code CXF_SERVICE} (server side, SOAP and REST) and
 * {@code CXF_WS_CLIENT}. The XML capture of the script (never registered) is not ported.
 */
public class CxfModule extends AgentModule {

    public CxfModule(ModuleContext ctx) {
        super(ctx);
        SoapModule soap = ctx.require(SoapModule.class);
        RestModule rest = ctx.require(RestModule.class);
        TracerModule tm = ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();
        boolean stats = cfg.bool("cxf.stats", true);
        String mbean = cfg.string("cxf.stats.mbean", "zorka:type=ZorkaStats,name=CXF");
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        spy.add(spy.instrument("CXF_SERVICE")
            .onEnter(spy.fetchArg("MSG", 1),
                soap.trace() ? svcBegin(tracer, soap.traceTime(), rest.traceTime()) : null)
            .onError(tracer.markError())
            .onSubmit(
                soap.trace() ? svcSubmit(tracer, ctx.dyn()) : null,
                stats ? spy.zorkaStats("java", mbean, "stats", "SVC") : null)
            .include(spy.byMethod("org.apache.cxf.transport.ChainInitiationObserver", "onMessage")));

        spy.add(spy.instrument("CXF_WS_CLIENT")
            .onEnter(spy.fetchArg("MDESC", 2),
                soap.trace() ? spy.subchain(
                    tracer.begin("soap", soap.traceTime()),
                    tm.dtraceEnabled() ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "soap.method", "${MDESC.name}",
                        "soap.class.name", "${MDESC.declaringClass.name}")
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
     * Starts the {@code SOAP} or {@code REST} trace of a server message and records the content kinds
     * ({@code CONTENT_IN}, {@code CONTENT_OUT}). The CXF {@code Message} ({@code MSG}) is a {@link Map}.
     *
     * @param soapTraceTimeMs minimum trace time of SOAP traces, milliseconds ({@code soap.trace.time})
     * @param restTraceTimeMs minimum trace time of REST traces, milliseconds ({@code rest.trace.time})
     */
    static SpyProcessor svcBegin(final Tracer tracer, long soapTraceTimeMs, long restTraceTimeMs) {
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
                tracer.traceBegin("SOAP", soapTraceTime);
                rec.put("CONTENT_IN", "XML_IN");
                rec.put("CONTENT_OUT", "XML_OUT");
            } else if (get(msg, "org.apache.cxf.request.method") != null) {
                tracer.traceBegin("REST", restTraceTime);
                rec.put("CONTENT_IN", contentType(get(msg, "Content-Type"), "_IN"));
                rec.put("CONTENT_OUT", contentType(get(msg, "Accept"), "_OUT"));
            } else {
                rec.put("CONTENT_IN", "MSG_IN");
                rec.put("CONTENT_OUT", "MSG_OUT");
            }
            return rec;
        };
    }

    private static String contentType(Object ct, String suffix) {
        return ("text/xml".equals(ct) ? "XML" : "application/json".equals(ct) ? "JSON" : "MSG") + suffix;
    }

    /**
     * Attaches the request URL ({@code SERVICE}), the operation or query string ({@code METHOD}) and the HTTP method
     * of the incoming message to the trace. Ends quietly when the message has no exchange or in-message.
     */
    static SpyProcessor svcSubmit(final Tracer tracer, final Dyn dyn) {
        return rec -> {
            Object exchange = dyn.call(rec.get("MSG"), "getExchange");
            Object in = dyn.call(exchange, "getInMessage");
            if (!(in instanceof Map)) {
                return rec;
            }
            Map<?, ?> msgIn = (Map<?, ?>) in;

            Object service = msgIn.get("org.apache.cxf.request.url");
            if (service != null) {
                tracer.newAttr("SERVICE", service);
                rec.put("SERVICE", service);
            }

            Object operation = msgIn.get("javax.xml.ws.wsdl.operation");
            Object method;
            if (operation instanceof QName) {
                method = ((QName) operation).getLocalPart();
            } else if (operation != null) {
                method = dyn.call(operation, "getLocalPart"); // a QName class bundled with the application
            } else {
                Object qs = msgIn.get("org.apache.cxf.message.Message.QUERY_STRING");
                method = "?" + (qs != null ? qs : "");
            }
            if (method != null) {
                tracer.newAttr("METHOD", method);
                rec.put("METHOD", method);
            }

            Object httpMethod = msgIn.get("org.apache.cxf.request.method");
            if (httpMethod != null) {
                tracer.newAttr("HTTP_METHOD", httpMethod);
            }
            return rec;
        };
    }
}
