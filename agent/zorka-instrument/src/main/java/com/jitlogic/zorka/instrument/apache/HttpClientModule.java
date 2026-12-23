package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.http.HttpPoolGauges;

import java.util.concurrent.CancellationException;

/**
 * Apache HTTP clients (Module {@code apache/httpclient}), registered through the Probe Group {@code http.client} and
 * traced as {@code http.trace} / {@code http.trace.time} say: commons-httpclient 3.x ({@code APACHE_HTTPCLIENT3_EXECUTE})
 * as a thread Span; the classic clients of httpclient 4.x and httpcomponents 5.x ({@code doExecute}, attempts at their
 * {@code MainClientExec}, for httpclient 4.x also at {@code MinimalClientExec} and at the request director of
 * {@code DefaultHttpClient}; each attempt writes the trace context when the outer begin point holds no request headers)
 * as thread requests on the {@link HttpModule} client API; the async clients of httpcomponents
 * 5.x (exec chain clients and the Minimal ones) and HttpAsyncClient 4.x as keyed requests, ended by their future; and
 * the connection pool gauges of the four pool managers ({@link HttpPoolGauges}).
 */
public class HttpClientModule extends AgentModule {

    private static final String THIS = "THIS";
    private static final String TGT = "TGT";
    private static final String VER = "VER";
    private static final String HC4_HOST = "org.apache.http.HttpHost";
    private static final String HC4_REQUEST = "org.apache.http.HttpRequest";
    private static final String HC5_HOST = "org.apache.hc.core5.http.HttpHost";
    private static final String HC5_REQUEST = "org.apache.hc.core5.http.ClassicHttpRequest";

    private static final String ROUTED = "ROUTED";
    private static final String ROUTE = "ROUTE";
    private static final String KEY = "KEY";
    private static final String ORIG = "ORIG";
    private static final String SCOPE = "SCOPE";
    private static final String HANDLER = "HANDLER";
    private static final String RESULT = "RESULT";
    private static final String SETTLED = "SETTLED";
    private static final String HTTP_RESPONSE = "org.apache.hc.core5.http.HttpResponse";
    private static final String MESSAGE = "org.apache.hc.core5.http.Message";

    /** What a cancelled future ends its request with; no stack, as it is shared. */
    private static final CancellationException CANCELLED = new CancellationException();

    static {
        CANCELLED.setStackTrace(new StackTraceElement[0]);
    }

    private final Dyn dyn;
    private final ApacheHeaders headers;

    public HttpClientModule(ModuleContext ctx) {
        super(ctx);
        dyn = ctx.dyn();
        headers = new ApacheHeaders(dyn);
        TracerModule tm = ctx.require(TracerModule.class);
        HttpModule http = ctx.require(HttpModule.class);
        ModuleConfig cfg = ctx.config();
        cfg.obsolete("apache.httpclient.trace", "use http.trace");
        cfg.obsolete("apache.httpclient.trace.time", "use http.trace.time");
        boolean dtrace = tm.dtraceEnabled();

        httpClient3(http, dtrace);
        classicClients(http);
        hc5Async(http);
        hc4Async(http);
        pools(http);

        ZabbixModule.tagMetadata(ctx, "HTTP:CLIENT");
    }

    private void httpClient3(HttpModule http, boolean dtrace) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        boolean trace = http.trace();
        http.clientGroup().add(spy.instrument("APACHE_HTTPCLIENT3_EXECUTE")
            .onEnter(spy.fetchArg("METHOD", 2),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.HTTP, http.traceTime()),
                    tracer.formatAttr("span.kind", "CLIENT"),
                    tracer.formatAttrs(ctx.agentAttrs(), "http.request.method", "${METHOD.name}"),
                    fullUrl(ctx.dyn(), tracer, "METHOD", "URI"),
                    dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, "METHOD", new Http3Carrier(ctx.dyn())) : null) : null)
            .onError(tracer.flags(Tracer.SUBMIT_TRACE))
            .onSubmit(
                trace ? spy.subchain(
                    tracer.formatAttr("http.response.status_code", "${METHOD.statusCode}"),
                    tracer.formatAttr("http.response.reason_phrase", "${METHOD.statusText}"),
                    http.headers() ? tracer.copyAttrs(http.headerCopy(AttrCopy.pairs("METHOD", "requestHeaders"),
                        true)) : null,
                    http.headers() ? tracer.copyAttrs(http.headerCopy(AttrCopy.pairs("METHOD", "responseHeaders"),
                        false)) : null
                ) : null)
            .include(spy.byMethod(0, "org.apache.commons.httpclient.HttpClient", "executeMethod", "int",
                "org.apache.commons.httpclient.HostConfiguration",
                "org.apache.commons.httpclient.HttpMethod",
                "org.apache.commons.httpclient.HttpState")));
    }

    // httpcomponents 4.x and 5.x classic clients

    private void classicClients(HttpModule http) {
        Spy spy = ctx.spy();
        boolean trace = http.trace();
        http.clientGroup().add(
            spy.instrument("APACHE_HTTPCLIENT_4_DO_EXECUTE")
                .onEnter(spy.fetchArg(HttpModule.F_REQ, 2), spy.fetchArg(TGT, 1), hc4Request(HttpModule.F_REQ),
                    http.clientBegin(HttpModule.F_REQ, headers))
                .onReturn(spy.fetchRetVal(HttpModule.F_RESP), hc4Status(HttpModule.F_RESP))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.clientEnd(),
                    trace ? http.headerAttrs(HttpModule.F_REQ, headers, true) : null,
                    trace ? http.headerAttrs(HttpModule.F_RESP, headers, false) : null)
                .include(spy.bySuperclassAndMethod(0, "org.apache.http.impl.client.CloseableHttpClient", "doExecute",
                    null, HC4_HOST, HC4_REQUEST, "org.apache.http.protocol.HttpContext"))
                .guard(HttpModule.CLIENT_GUARD),
            // under an outer begin point without headers or URL the attempt injects and gives the URL
            hc4Attempt(http, spy.instrument("APACHE_HTTPCLIENT_4_ATTEMPT")
                .onEnter(spy.fetchArg(ROUTE, 1), spy.fetchArg(HttpModule.F_REQ, 2),
                    http.whenUrlWanted(hc4RoutedUrl()),
                    http.wireBegin(HttpModule.F_REQ, headers))
                .include(hc4ChainEnd(spy, "MainClientExec"), hc4ChainEnd(spy, "MinimalClientExec"))),
            hc4Attempt(http, spy.instrument("APACHE_HTTPCLIENT_4_DIRECTOR_ATTEMPT")
                .onEnter(spy.fetchArg(ROUTED, 1), routedRequest(http),
                    http.whenUrlWanted(spy.subchain(spy.get(ROUTE, ROUTED, "route"), hc4RoutedUrl())),
                    http.wireBegin(HttpModule.F_REQ, headers))
                .include(spy.byMethod(0, "org.apache.http.impl.client.DefaultRequestDirector", "tryExecute", null,
                    "org.apache.http.impl.client.RoutedRequest", "org.apache.http.protocol.HttpContext"))),
            spy.instrument("APACHE_HTTPCLIENT_5_DO_EXECUTE")
                .onEnter(spy.fetchArg(HttpModule.F_REQ, 2), spy.fetchArg(TGT, 1), hc5Request(HttpModule.F_REQ),
                    http.clientBegin(HttpModule.F_REQ, headers))
                .onReturn(spy.fetchRetVal(HttpModule.F_RESP), hc5Status(HttpModule.F_RESP))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.clientEnd(),
                    trace ? http.headerAttrs(HttpModule.F_REQ, headers, true) : null,
                    trace ? http.headerAttrs(HttpModule.F_RESP, headers, false) : null)
                .include(spy.bySuperclassAndMethod(0, "org.apache.hc.client5.http.impl.classic.CloseableHttpClient",
                    "doExecute", null, HC5_HOST, HC5_REQUEST, "org.apache.hc.core5.http.protocol.HttpContext"))
                .guard(HttpModule.CLIENT_GUARD),
            spy.instrument("APACHE_HTTPCLIENT_5_ATTEMPT")
                .onEnter(spy.fetchArg(HttpModule.F_REQ, 1),
                    http.whenUrlWanted(hc5Request(HttpModule.F_REQ)), http.wireBegin(HttpModule.F_REQ, headers))
                .onReturn(spy.fetchRetVal(HttpModule.F_RESP), hc5Status(HttpModule.F_RESP),
                    http.clientAttr(null, "network.protocol.version", VER))
                .onError(spy.fetchError(HttpModule.F_EX))
                .onSubmit(http.wireEnd())
                .include(spy.byMethod(0, "org.apache.hc.client5.http.impl.classic.MainClientExec", "execute", null,
                    HC5_REQUEST, null /* ExecChain$Scope: a $ is no pattern character */,
                    "org.apache.hc.client5.http.classic.ExecChain"))
                .guard(HttpModule.WIRE_GUARD));
    }

    /** {@code execute} of the last element of an httpclient 4.x exec chain. */
    private static SpyMatcher hc4ChainEnd(Spy spy, String cls) {
        return spy.byMethod(0, "org.apache.http.impl.execchain." + cls, "execute", null,
            "org.apache.http.conn.routing.HttpRoute", "org.apache.http.client.methods.HttpRequestWrapper",
            "org.apache.http.client.protocol.HttpClientContext",
            "org.apache.http.client.methods.HttpExecutionAware");
    }

    /** An httpclient 4.x attempt, a wire record: what follows its ENTER. */
    private SpyDefinition hc4Attempt(HttpModule http, SpyDefinition attempt) {
        return attempt
            .onReturn(ctx.spy().fetchRetVal(HttpModule.F_RESP), hc4Status(HttpModule.F_RESP))
            .onError(ctx.spy().fetchError(HttpModule.F_EX))
            .onSubmit(http.wireEnd())
            .guard(HttpModule.WIRE_GUARD);
    }

    /**
     * {@code REQ}: the request of the {@code RoutedRequest} in {@code ROUTED}, the object the director sends. Drops
     * the record outside an open client request: httpclient 4.1 and 4.2 have the director but their
     * {@code AbstractHttpClient} is no {@code CloseableHttpClient}, so no begin point gave method or address.
     */
    private SpyProcessor routedRequest(HttpModule http) {
        return rec -> {
            if (!http.clientActive()) {
                return null;
            }
            rec.put(HttpModule.F_REQ, dyn.get(rec.get(ROUTED), "request"));
            return rec;
        };
    }

    // httpcomponents 5.x async clients

    /**
     * A request of an async client is keyed by its future ({@code cancellableDependency} of the exec chain scope), an
     * Async Span begun where the caller's request and the future are both known (before any I/O), counting each hop at
     * {@code HttpAsyncMainClientExec.execute} (HTTP/1.1 and negotiated clients) or {@code H2AsyncMainClientExec.execute}
     * (HTTP/2 clients) and ended by the future's {@code completed}, {@code failed} or {@code cancel} (httpcore 5's
     * {@code BasicFuture}, also under {@code ComplexFuture}).
     *
     * <p>The Minimal clients ({@code MinimalHttpAsyncClient}, {@code MinimalH2AsyncClient}) have no exec chain: their
     * {@code execute(handler, pushHandlerFactory, context)}, called by {@code doExecute} on the caller's thread before
     * the connection lease, gives the future (captured by the handler's result callback) and the request its producer
     * sends; one hop each, no redirects or retries.</p>
     */
    private void hc5Async(HttpModule http) {
        Spy spy = ctx.spy();
        http.clientGroup().add(
            spy.instrument("APACHE_HTTPCLIENT_5_ASYNC_BEGIN")
                .onEnter(spy.fetchArg(SCOPE, 3), hc5AsyncRequest(), http.asyncClientBegin(KEY, ORIG, headers))
                .include(spy.byMethod(0, "org.apache.hc.client5.http.impl.async.InternalAbstractHttpAsyncClient",
                    "executeImmediate", null)),
            spy.instrument("APACHE_HTTPCLIENT_5_ASYNC_ATTEMPT")
                .onEnter(spy.fetchArg(HttpModule.F_REQ, 1), spy.fetchArg(SCOPE, 3), scopeKey(),
                    http.clientAttempt(KEY), http.injectIfAbsent(KEY, HttpModule.F_REQ, headers))
                .include(spy.byMethod(0, "org.apache.hc.client5.http.impl.async.HttpAsyncMainClientExec", "execute",
                    null), spy.byMethod(0, "org.apache.hc.client5.http.impl.async.H2AsyncMainClientExec", "execute",
                    null)),
            spy.instrument("APACHE_HTTPCLIENT_5_MINIMAL_BEGIN")
                .onEnter(spy.fetchArg(HANDLER, 1), hc5MinimalRequest(), http.asyncClientBegin(KEY, ORIG, headers))
                .include(minimal5(spy, "MinimalHttpAsyncClient"), minimal5(spy, "MinimalH2AsyncClient")));
        http.clientGroup().add(
            futureEnd(http, spy, "APACHE_HTTPCORE_5_FUTURE", "org.apache.hc.core5.concurrent.BasicFuture", true));
    }

    private static SpyMatcher minimal5(Spy spy, String cls) {
        return spy.byMethod(0, "org.apache.hc.client5.http.impl.async." + cls, "execute", null,
            "org.apache.hc.core5.http.nio.AsyncClientExchangeHandler", "org.apache.hc.core5.http.nio.HandlerFactory",
            "org.apache.hc.core5.http.protocol.HttpContext");
    }

    /**
     * {@code KEY}, {@code ORIG}, {@code METHOD} and {@code URL} of the exchange handler of a Minimal client in
     * {@code HANDLER}: a {@code BasicClientExchangeHandler} whose result callback is the one {@code doExecute} made
     * (its captured future {@code val$future}) and whose producer holds the request ({@code BasicRequestProducer}).
     * A handler of the application gives no key, so nothing.
     */
    private SpyProcessor hc5MinimalRequest() {
        return rec -> {
            Object handler = rec.get(HANDLER);
            Object key = dyn.field(dyn.field(handler, "resultCallback"), "val$future");
            if (key == null) {
                return rec;
            }
            Object req = dyn.field(dyn.field(handler, "requestProducer"), "request");
            rec.put(KEY, key);
            rec.put(ORIG, req);
            Object m = dyn.get(req, "method");
            if (m != null) {
                rec.put(HttpModule.F_METHOD, m);
            }
            String url = req != null ? hc5Url(dyn, null, req) : null;
            if (url != null) {
                rec.put(HttpModule.F_URL, url);
            }
            return rec;
        };
    }

    // Connection pools

    /**
     * The four pool managers (httpclient 4.x and HttpAsyncClient 4.x, httpcomponents 5.x classic and async), tracked
     * at constructor return into one gauge set: connections leased and available, the most they may hold and the
     * requests waiting, read on the collector thread through {@code getTotalStats()} (which takes the pool's lock
     * for the read). Constructors chain, so an object is tracked once per constructor that returns (the second
     * time is ignored).
     */
    private void pools(HttpModule http) {
        Spy spy = ctx.spy();
        HttpPoolGauges pools = new HttpPoolGauges(http.clientGroup().metrics())
            .active("totalStats", "leased").idle("totalStats", "available")
            .max("totalStats", "max").pending("totalStats", "pending");
        http.clientGroup().add(
            spy.instrument("APACHE_HTTPCLIENT_4_POOL")
                .onReturn(spy.fetchArg(THIS, 0), pools.trackState(spy, THIS, null))
                .include(spy.byMethod(0, "org.apache.http.impl.conn.PoolingHttpClientConnectionManager", "<init>", null),
                    spy.byMethod(0, "org.apache.http.impl.nio.conn.PoolingNHttpClientConnectionManager", "<init>", null)),
            spy.instrument("APACHE_HTTPCLIENT_5_POOL")
                .onReturn(spy.fetchArg(THIS, 0), pools.trackState(spy, THIS, null))
                .include(spy.byMethod(0, "org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager",
                        "<init>", null),
                    spy.byMethod(0, "org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManager",
                        "<init>", null)));
    }

    // HttpAsyncClient 4.x

    /**
     * A request of the HttpAsyncClient 4.x is keyed by its result future ({@code resultFuture} of the exchange
     * handler): begun at {@code MainClientExec.prepare} (the caller's thread, before the connection request; the
     * request's headers are copied after it), one attempt per {@code generateRequest}, the status of each hop at
     * {@code responseReceived}, ended by the future ({@code BasicFuture} of httpcore 4). A proxy tunnel's
     * {@code CONNECT}, built in a {@code generateRequest} call of its own, is no attempt.
     *
     * <p>{@code MinimalHttpAsyncClient} has no {@code InternalClientExec}: its exchange handler
     * ({@code MinimalClientExchangeHandlerImpl}, the same {@code resultFuture}) begins at {@code start()} (the caller's
     * thread, before the connection request) with the request and target of its producer
     * ({@code BasicAsyncRequestProducer}), one hop, the status at its {@code responseReceived}.</p>
     */
    private void hc4Async(HttpModule http) {
        Spy spy = ctx.spy();
        String exec = "org.apache.http.impl.nio.client.MainClientExec";
        String state = "org.apache.http.impl.nio.client.InternalState";
        String handler = "org.apache.http.impl.nio.client.AbstractClientExchangeHandler";
        String minimal = "org.apache.http.impl.nio.client.MinimalClientExchangeHandlerImpl";
        http.clientGroup().add(
            spy.instrument("APACHE_HTTPASYNCCLIENT_4_BEGIN")
                .onEnter(spy.fetchArg(TGT, 1), spy.fetchArg(ORIG, 2), spy.fetchArg(HANDLER, 4), handlerKey(),
                    hc4Request(ORIG), http.asyncClientBegin(KEY, ORIG, headers))
                .include(spy.byMethod(0, exec, "prepare", null, HC4_HOST, HC4_REQUEST, state, handler)),
            spy.instrument("APACHE_HTTPASYNCCLIENT_4_ATTEMPT")
                .onEnter(spy.fetchArg(HANDLER, 2), handlerKey())
                .onReturn(spy.fetchRetVal(HttpModule.F_REQ), notConnect(HttpModule.F_REQ), http.clientAttempt(KEY))
                .include(spy.byMethod(0, exec, "generateRequest", null, state, handler)),
            spy.instrument("APACHE_HTTPASYNCCLIENT_4_RESPONSE")
                .onEnter(spy.fetchArg(HttpModule.F_RESP, 1), spy.fetchArg(HANDLER, 3), handlerKey(),
                    hc4Status(HttpModule.F_RESP), http.clientStatus(KEY, HttpModule.F_STATUS))
                .include(spy.byMethod(0, exec, "responseReceived", null, "org.apache.http.HttpResponse", state,
                    handler)),
            spy.instrument("APACHE_HTTPASYNCCLIENT_4_MINIMAL_BEGIN")
                .onEnter(spy.fetchArg(HANDLER, 0), handlerKey(), hc4MinimalRequest(), hc4Request(ORIG),
                    http.asyncClientBegin(KEY, ORIG, headers))
                .include(spy.byMethod(0, minimal, "start", "void")),
            spy.instrument("APACHE_HTTPASYNCCLIENT_4_MINIMAL_RESPONSE")
                .onEnter(spy.fetchArg(HttpModule.F_RESP, 1), spy.fetchArg(HANDLER, 0), handlerKey(),
                    hc4Status(HttpModule.F_RESP), http.clientStatus(KEY, HttpModule.F_STATUS))
                .include(spy.byMethod(0, minimal, "responseReceived", null, "org.apache.http.HttpResponse")));
        http.clientGroup().add(
            futureEnd(http, spy, "APACHE_HTTPCORE_4_FUTURE", "org.apache.http.concurrent.BasicFuture", false));
    }

    /** Drops the record when the request in {@code reqField} is a {@code CONNECT} (a proxy tunnel's, no attempt). */
    private SpyProcessor notConnect(final String reqField) {
        return rec -> "CONNECT".equals(dyn.get(rec.get(reqField), "requestLine", "method")) ? null : rec;
    }

    /** {@code ORIG} and {@code TGT}: request and target of the producer of the Minimal exchange handler in {@code HANDLER}. */
    private SpyProcessor hc4MinimalRequest() {
        return rec -> {
            Object producer = dyn.field(rec.get(HANDLER), "requestProducer");
            rec.put(ORIG, dyn.field(producer, "request"));
            rec.put(TGT, dyn.field(producer, "target"));
            return rec;
        };
    }

    /** {@code KEY}: the {@code resultFuture} of the exchange handler in {@code HANDLER}. */
    private SpyProcessor handlerKey() {
        return rec -> {
            rec.put(KEY, dyn.field(rec.get(HANDLER), "resultFuture"));
            return rec;
        };
    }

    /** {@code KEY} (the future), {@code ORIG}, {@code METHOD} and {@code URL} of the scope in {@code SCOPE}. */
    private SpyProcessor hc5AsyncRequest() {
        return rec -> {
            Object scope = rec.get(SCOPE);
            Object orig = dyn.get(scope, "originalRequest");
            rec.put(KEY, dyn.get(scope, "cancellableDependency"));
            rec.put(ORIG, orig);
            Object m = dyn.get(orig, "method");
            if (m != null) {
                rec.put(HttpModule.F_METHOD, m);
            }
            String url = hc5Url(dyn, dyn.get(scope, "route", "targetHost"), orig);
            if (url != null) {
                rec.put(HttpModule.F_URL, url);
            }
            return rec;
        };
    }

    /** {@code KEY}: the future ({@code cancellableDependency}) of the scope in {@code SCOPE}. */
    private SpyProcessor scopeKey() {
        return rec -> {
            rec.put(KEY, dyn.get(rec.get(SCOPE), "cancellableDependency"));
            return rec;
        };
    }

    /**
     * The three ends of a {@code BasicFuture} (httpcore 4 or 5) as Probes {@code <prefix>_COMPLETED},
     * {@code _FAILED} and {@code _CANCEL}: only a call that returned {@code true} (the one that settled the future)
     * of a future that keys an open client request ends it. {@code completed} takes the status from the result when
     * it has one ({@code hc5}: {@code code} and {@code version} of a response or of the head of a message).
     */
    private SpyDefinition[] futureEnd(HttpModule http, Spy spy, String prefix, String cls, boolean hc5) {
        SpyProcessor settled = rec -> Boolean.TRUE.equals(rec.get(SETTLED)) ? rec : null;
        return new SpyDefinition[]{
            spy.instrument(prefix + "_COMPLETED")
                .onEnter(spy.fetchArg(KEY, 0), spy.fetchArg(RESULT, 1))
                .onReturn(spy.fetchRetVal(SETTLED), settled, http.clientKey(KEY),
                    hc5 ? hc5Result() : null,
                    hc5 ? http.clientAttr(KEY, "network.protocol.version", VER) : null,
                    http.asyncClientEnd(KEY, HttpModule.F_STATUS, null))
                .include(spy.byMethod(0, cls, "completed", "boolean", "java.lang.Object")),
            spy.instrument(prefix + "_FAILED")
                .onEnter(spy.fetchArg(KEY, 0), spy.fetchArg(HttpModule.F_EX, 1))
                .onReturn(spy.fetchRetVal(SETTLED), settled, http.clientKey(KEY),
                    http.asyncClientEnd(KEY, null, HttpModule.F_EX))
                .include(spy.byMethod(0, cls, "failed", "boolean", "java.lang.Exception")),
            spy.instrument(prefix + "_CANCEL")
                .onEnter(spy.fetchArg(KEY, 0))
                .onReturn(spy.fetchRetVal(SETTLED), settled, http.clientKey(KEY), spy.put(HttpModule.F_EX, CANCELLED),
                    http.asyncClientEnd(KEY, null, HttpModule.F_EX))
                .include(spy.byMethod(0, cls, "cancel", "boolean", "boolean"))};
    }

    /**
     * {@code STATUS} and {@code VER} of the result in {@code RESULT}: an {@code HttpResponse} (by the names of its
     * class's supertypes, nothing loaded), or a {@code Message} holding one in {@code head}. Any other result (an
     * application type a consumer made, with a {@code code} of its own or not) gives nothing.
     */
    private SpyProcessor hc5Result() {
        return rec -> {
            Object res = rec.get(RESULT);
            Object resp = res != null && MESSAGE.equals(res.getClass().getName()) ? dyn.get(res, "head") : res;
            if (resp == null || !isA(resp.getClass(), HTTP_RESPONSE)) {
                return rec;
            }
            Object st = dyn.get(resp, "code");
            if (st instanceof Number) {
                rec.put(HttpModule.F_STATUS, st);
                String ver = protocolVersion(dyn.get(resp, "version"));
                if (ver != null) {
                    rec.put(VER, ver);
                }
            }
            return rec;
        };
    }

    /** @return true when the class, a superclass or an interface of either (all the way up) is named {@code name} */
    static boolean isA(Class<?> c, String name) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            if (name.equals(k.getName())) {
                return true;
            }
            for (Class<?> i : k.getInterfaces()) {
                if (isA(i, name)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** {@code METHOD} and {@code URL} of the httpclient 4.x request in {@code reqField} (target in {@code TGT}). */
    private SpyProcessor hc4Request(final String reqField) {
        return rec -> {
            Object req = rec.get(reqField);
            Object m = dyn.get(req, "requestLine", "method");
            if (m != null) {
                rec.put(HttpModule.F_METHOD, m);
            }
            String url = hc4Url(dyn, rec.get(TGT), dyn.get(req, "requestLine", "uri"));
            if (url != null) {
                rec.put(HttpModule.F_URL, url);
            }
            return rec;
        };
    }

    /**
     * The URL of a httpclient 4.x request: the request-line URI when absolute; else the target ({@code toURI()}) in
     * front of it (the request-line URI is relative as often as not); a relative one without a target stays as it is.
     */
    static String hc4Url(Dyn dyn, Object target, Object requestUri) {
        String uri = requestUri != null ? requestUri.toString() : null;
        if (uri == null || uri.startsWith("http://") || uri.startsWith("https://") || target == null) {
            return uri;
        }
        Object base = dyn.call(target, "toURI");
        return base != null ? base + uri : uri;
    }

    /**
     * {@code METHOD} and {@code URL} of the attempt that sends {@code REQ} over the {@code HttpRoute} in {@code ROUTE}
     * (the request itself has no {@code getTarget()} in httpclient 4.3). From 4.4 on a route fills in the default port
     * of the scheme; it is left out of the URL, as in the URL of a request that names no port.
     */
    private SpyProcessor hc4RoutedUrl() {
        SpyProcessor request = hc4Request(HttpModule.F_REQ);
        return rec -> {
            Object target = dyn.get(rec.get(ROUTE), "targetHost");
            rec.put(TGT, target);
            request.process(rec);
            Object url = rec.get(HttpModule.F_URL);
            Object port = dyn.get(target, "port");
            Object scheme = dyn.get(target, "schemeName");
            if (url != null && scheme != null && port != null
                && port.equals(HttpModule.defaultPort(scheme.toString()))) {
                String base = String.valueOf(dyn.call(target, "toURI"));
                String suffix = ":" + port;
                if (base.endsWith(suffix) && url.toString().startsWith(base + "/")) {
                    rec.put(HttpModule.F_URL, base.substring(0, base.length() - suffix.length())
                        + url.toString().substring(base.length()));
                }
            }
            return rec;
        };
    }

    /** {@code METHOD} and {@code URL} of the httpclient 5.x request in {@code reqField} (target in {@code TGT}). */
    private SpyProcessor hc5Request(final String reqField) {
        return rec -> {
            Object req = rec.get(reqField);
            Object m = dyn.get(req, "method");
            if (m != null) {
                rec.put(HttpModule.F_METHOD, m);
            }
            String url = hc5Url(dyn, rec.get(TGT), req);
            if (url != null) {
                rec.put(HttpModule.F_URL, url);
            }
            return rec;
        };
    }

    /**
     * The URL of a httpclient 5.x request from its {@code scheme}, {@code authority} and {@code path}; a request
     * without an authority takes the target ({@code toURI()}) in front of its path.
     */
    static String hc5Url(Dyn dyn, Object target, Object req) {
        Object path = dyn.get(req, "path");
        String p = path != null ? path.toString() : "";
        Object authority = dyn.get(req, "authority");
        if (authority != null) {
            Object scheme = dyn.get(req, "scheme");
            Object ts = scheme == null ? dyn.get(target, "schemeName") : null;
            return (scheme != null ? scheme : ts != null ? ts : "http") + "://" + authority + p;
        }
        Object base = target != null ? dyn.call(target, "toURI") : null;
        return base != null ? base + p : path != null ? p : null;
    }

    private SpyProcessor hc4Status(final String respField) {
        return rec -> {
            Object st = dyn.get(rec.get(respField), "statusLine", "statusCode");
            if (st != null) {
                rec.put(HttpModule.F_STATUS, st);
            }
            return rec;
        };
    }

    /** {@code STATUS} ({@code code}) and {@code VER} ({@code network.protocol.version}) of a 5.x response. */
    private SpyProcessor hc5Status(final String respField) {
        return rec -> {
            Object resp = rec.get(respField);
            Object st = dyn.get(resp, "code");
            if (st != null) {
                rec.put(HttpModule.F_STATUS, st);
            }
            String ver = protocolVersion(dyn.get(resp, "version"));
            if (ver != null) {
                rec.put(VER, ver);
            }
            return rec;
        };
    }

    /** @return {@code 1.1} for {@code HTTP/1.1}, {@code 1.0}, {@code 2} for {@code HTTP/2.0}; null for anything else */
    static String protocolVersion(Object version) {
        String v = version != null ? version.toString() : null;
        if (v == null || !v.startsWith("HTTP/")) {
            return null;
        }
        v = v.substring(5);
        if ("1.1".equals(v) || "1.0".equals(v)) {
            return v;
        }
        return v.length() == 3 && v.charAt(0) >= '2' && v.charAt(0) <= '9' && ".0".equals(v.substring(1))
            ? v.substring(0, 1) : null;
    }

    /** {@code url.full} ({@link HttpModule#fullUrl}) of the object at {@code path} of record field {@code src}. */
    private static SpyProcessor fullUrl(final Dyn dyn, final Tracer tracer, final String src, final String... path) {
        return rec -> {
            String url = HttpModule.fullUrl(dyn.get(rec.get(src), path));
            if (url != null) {
                tracer.newAttr("url.full", url);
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

    /**
     * Headers of a httpcomponents 4.x request or a 5.x message ({@code getFirstHeader(String)},
     * {@code addHeader(String, String)} / {@code addHeader(String, Object)}).
     */
    private static final class ApacheHeaders implements CarrierAccess {
        private final Dyn dyn;

        ApacheHeaders(Dyn dyn) {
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
