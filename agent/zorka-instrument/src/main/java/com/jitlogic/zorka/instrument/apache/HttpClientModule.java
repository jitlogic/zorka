package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Apache HTTP clients (was {@code apache/httpclient.bsh}): commons-httpclient 3.x ({@code APACHE_HTTPCLIENT3_EXECUTE})
 * and httpcomponents 4.x ({@code APACHE_HTTPCLIENT_4_DO_EXECUTE}) requests as {@code http} traces.
 */
public class HttpClientModule extends AgentModule {

    private static final String DTRACE = "DTRACE";

    public HttpClientModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();
        boolean trace = cfg.bool("apache.httpclient.trace", tm.traceEnabled());
        long traceTime = cfg.longValue("apache.httpclient.trace.time", tm.minTraceTime());
        boolean dtrace = tm.dtraceEnabled();

        httpClient3(trace, traceTime, dtrace);
        httpClient4(trace, traceTime, dtrace);

        ZabbixModule.tagMetadata(ctx, "HTTP:CLIENT");
    }

    private void httpClient3(boolean trace, long traceTime, boolean dtrace) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        spy.add(spy.instrument("APACHE_HTTPCLIENT3_EXECUTE")
            .onEnter(spy.fetchArg("METHOD", 2),
                trace ? spy.subchain(
                    tracer.begin("http", traceTime),
                    tracer.formatAttrs(ctx.agentAttrs(), "http.url", "${METHOD.URI}", "http.method", "${METHOD.name}"),
                    dtrace ? tracer.dtraceOutput(0, Tracer.DFK_CLIENT) : null,
                    dtrace ? dtraceReq3x(ctx.dyn()) : null) : null)
            .onReturn(spy.fetchRetVal("RET"), trace ? tracer.attr("RET", "RET") : null)
            .onError(tracer.flags(Tracer.SUBMIT_TRACE))
            .onSubmit(
                trace ? spy.subchain(
                    tracer.formatAttr("http.status_code", "${METHOD.statusCode}"),
                    tracer.formatAttr("http.status_line", "${METHOD.getStatusLine}"),
                    tracer.copyAttrs(AttrCopy.pairs("METHOD", "requestHeaders").prefix("http.header.out.")),
                    tracer.copyAttrs(AttrCopy.pairs("METHOD", "responseHeaders").prefix("http.header.in."))
                ) : null)
            .include(spy.byMethod(0, "org.apache.commons.httpclient.HttpClient", "executeMethod", "int",
                "org.apache.commons.httpclient.HostConfiguration",
                "org.apache.commons.httpclient.HttpMethod",
                "org.apache.commons.httpclient.HttpState")));
    }

    private void httpClient4(boolean trace, long traceTime, boolean dtrace) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        spy.add(spy.instrument("APACHE_HTTPCLIENT_4_DO_EXECUTE")
            .onEnter(spy.fetchArg("REQ", 2), spy.fetchArg("TGT", 1),
                trace ? spy.subchain(
                    tracer.begin("http", traceTime),
                    tracer.formatAttrs(ctx.agentAttrs(),
                        "http.method", "${REQ.requestLine.method}", "http.url", "${REQ.requestLine.uri}",
                        "peer.host", "${TGT.hostName}", "peer.port", "${TGT.port}"),
                    dtrace ? tracer.dtraceOutput(0, Tracer.DFK_CLIENT) : null,
                    dtrace ? dtraceReq4x(ctx.dyn()) : null
                ) : null)
            .onReturn(spy.fetchRetVal("RET"),
                trace ? spy.subchain(
                    tracer.formatAttr("http.status_code", "${RET.statusLine.statusCode}"),
                    tracer.formatAttr("http.status_line", "${RET.statusLine.reasonPhrase}")
                ) : null)
            .onError(tracer.flags(Tracer.SUBMIT_TRACE))
            .onSubmit(
                trace ? spy.subchain(
                    tracer.copyAttrs(AttrCopy.pairs("RET", "allHeaders").prefix("http.header.in.")),
                    tracer.copyAttrs(AttrCopy.pairs("REQ", "allHeaders").prefix("http.header.out."))
                ) : null)
            .include(spy.byMethod(0, "org.apache.**", "doExecute",
                "org.apache.http.client.methods.CloseableHttpResponse",
                "org.apache.http.HttpHost", "org.apache.http.HttpRequest",
                "org.apache.http.protocol.HttpContext")));
    }

    /** Adds the trace context headers of the record to the 3.x method ({@code addRequestHeader(String, String)}). */
    private static SpyProcessor dtraceReq3x(final Dyn dyn) {
        return rec -> {
            Object m = rec.get("METHOD");
            if (m != null) {
                copyCtx(rec, (k, v) -> dyn.call(m, "addRequestHeader", k, v));
            }
            return rec;
        };
    }

    /** Adds the trace context headers of the record to the 4.x request ({@code addHeader(String, String)}). */
    private static SpyProcessor dtraceReq4x(final Dyn dyn) {
        return rec -> {
            Object m = rec.get("REQ");
            if (rec.get(DTRACE) != null && m != null) {
                copyCtx(rec, (k, v) -> dyn.call(m, "addHeader", k, v));
            }
            return rec;
        };
    }

    /** Hands the trace context entries (names in {@code Tracer.CTX_HEADERS}, or {@code uberctx-*}) to a sink. */
    private static void copyCtx(Map<String, Object> rec, BiConsumer<String, Object> sink) {
        List<Map.Entry<String, Object>> entries = new ArrayList<Map.Entry<String, Object>>(rec.entrySet());
        for (Map.Entry<String, Object> e : entries) {
            String k = e.getKey();
            if (e.getValue() != null && (Tracer.CTX_HEADERS.contains(k) || k.startsWith(Tracer.DH_UBER_CTX))) {
                sink.accept(k, e.getValue());
            }
        }
    }
}
