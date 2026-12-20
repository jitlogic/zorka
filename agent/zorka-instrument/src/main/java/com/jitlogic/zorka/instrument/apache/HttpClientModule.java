package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.CarrierAccess;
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

import java.net.URI;
import java.net.URISyntaxException;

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
                    tracer.begin(TraceTypes.HTTP, traceTime),
                    tracer.formatAttr("span.kind", "CLIENT"),
                    tracer.formatAttrs(ctx.agentAttrs(),
                        "url.full", "${METHOD.URI}", "http.request.method", "${METHOD.name}"),
                    dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, "METHOD", new Http3Carrier(ctx.dyn())) : null) : null)
            .onError(tracer.flags(Tracer.SUBMIT_TRACE))
            .onSubmit(
                trace ? spy.subchain(
                    tracer.formatAttr("http.response.status_code", "${METHOD.statusCode}"),
                    tracer.formatAttr("http.response.reason_phrase", "${METHOD.statusText}"),
                    tracer.copyAttrs(AttrCopy.pairs("METHOD", "requestHeaders").prefix("http.request.header.")
                        .lowerCase()),
                    tracer.copyAttrs(AttrCopy.pairs("METHOD", "responseHeaders").prefix("http.response.header.")
                        .lowerCase())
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
                    tracer.begin(TraceTypes.HTTP, traceTime),
                    tracer.formatAttr("span.kind", "CLIENT"),
                    tracer.formatAttrs(ctx.agentAttrs(), "http.request.method", "${REQ.requestLine.method}"),
                    target(ctx.dyn(), tracer),
                    dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, "REQ", new Http4Carrier(ctx.dyn())) : null
                ) : null)
            .onReturn(spy.fetchRetVal("RET"),
                trace ? spy.subchain(
                    tracer.formatAttr("http.response.status_code", "${RET.statusLine.statusCode}"),
                    tracer.formatAttr("http.response.reason_phrase", "${RET.statusLine.reasonPhrase}")
                ) : null)
            .onError(tracer.flags(Tracer.SUBMIT_TRACE))
            .onSubmit(
                trace ? spy.subchain(
                    tracer.copyAttrs(AttrCopy.pairs("RET", "allHeaders").prefix("http.response.header.").lowerCase()),
                    tracer.copyAttrs(AttrCopy.pairs("REQ", "allHeaders").prefix("http.request.header.").lowerCase())
                ) : null)
            .include(spy.byMethod(0, "org.apache.**", "doExecute",
                "org.apache.http.client.methods.CloseableHttpResponse",
                "org.apache.http.HttpHost", "org.apache.http.HttpRequest",
                "org.apache.http.protocol.HttpContext")));
    }

    /**
     * {@code url.full}, {@code server.address} and {@code server.port} of a httpclient 4.x request: the request-line
     * URI is relative as often as not, so it gets the target ({@code TGT.toURI()}) in front; a request with an
     * absolute URI and no target takes host and port from the URI; a missing port is the default of the scheme.
     */
    private static SpyProcessor target(final Dyn dyn, final Tracer tracer) {
        return rec -> {
            Object tgt = rec.get("TGT");
            Object u = dyn.get(rec.get("REQ"), "requestLine", "uri");
            String uri = u != null ? u.toString() : null;
            String host = null;
            String scheme = null;
            int port = -1;
            if (tgt != null) {
                Object h = dyn.get(tgt, "hostName");
                Object s = dyn.get(tgt, "schemeName");
                Object p = dyn.get(tgt, "port");
                host = h != null ? h.toString() : null;
                scheme = s != null ? s.toString() : null;
                port = p instanceof Number ? ((Number) p).intValue() : -1;
            }
            String full = uri;
            if (uri != null && (uri.startsWith("http://") || uri.startsWith("https://"))) {
                try {
                    URI parsed = new URI(uri);
                    host = host != null ? host : parsed.getHost();
                    scheme = scheme != null ? scheme : parsed.getScheme();
                    port = port >= 0 ? port : parsed.getPort();
                } catch (URISyntaxException e) {
                    // the URI stays as it is
                }
            } else if (uri != null && tgt != null) {
                Object base = dyn.call(tgt, "toURI");
                full = base != null ? base + uri : uri;
            }
            if (port < 0) {
                Integer dp = HttpModule.defaultPort(scheme);
                port = dp != null ? dp : port;
            }
            if (full != null) {
                tracer.newAttr("url.full", full);
            }
            if (host != null) {
                tracer.newAttr("server.address", host);
            }
            if (port >= 0) {
                tracer.newAttr("server.port", port);
            }
            return rec;
        };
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
