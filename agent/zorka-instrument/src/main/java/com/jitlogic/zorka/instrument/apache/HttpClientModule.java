package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

/**
 * Apache HTTP clients (Module {@code apache/httpclient}): commons-httpclient 3.x ({@code APACHE_HTTPCLIENT3_EXECUTE})
 * and httpcomponents 4.x ({@code APACHE_HTTPCLIENT_4_DO_EXECUTE}) requests as {@code http} traces.
 */
public class HttpClientModule extends AgentModule {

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
                    dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, "METHOD", new Http3Carrier(ctx.dyn())) : null) : null)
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
                    dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, "REQ", new Http4Carrier(ctx.dyn())) : null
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

    /** Headers of a commons-httpclient 3.x method ({@code getRequestHeader(String)}, {@code addRequestHeader(String, String)}). */
    private static final class Http3Carrier implements CarrierAccess {
        private final Dyn dyn;

        Http3Carrier(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public String get(Object carrier, String name) {
            Object h = dyn.call(carrier, "getRequestHeader", name);
            Object v = h != null ? dyn.call(h, "getValue") : null;
            return v != null ? v.toString() : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            dyn.callOrThrow(carrier, "addRequestHeader", name, value);
        }
    }

    /** Headers of a httpcomponents 4.x request ({@code getFirstHeader(String)}, {@code addHeader(String, String)}). */
    private static final class Http4Carrier implements CarrierAccess {
        private final Dyn dyn;

        Http4Carrier(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public String get(Object carrier, String name) {
            Object h = dyn.call(carrier, "getFirstHeader", name);
            Object v = h != null ? dyn.call(h, "getValue") : null;
            return v != null ? v.toString() : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            dyn.callOrThrow(carrier, "addHeader", name, value);
        }
    }
}
