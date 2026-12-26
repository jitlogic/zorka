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

package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.MetricsModule;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiConsumer;

/**
 * The shared HTTP span model (Module {@code http}): the Probe Groups {@code http.server} and {@code http.client},
 * the begin points every HTTP server and client Probe builds its chain around, the state of each server request
 * (attribute setters for other Modules, one terminal event under one CAS), the client slot of each thread, the
 * privacy rules and the core HTTP metrics ({@code http.server.request.duration}, {@code http.server.active_requests},
 * {@code http.client.request.duration}). Instruments generic servlets ({@code SERVLET_HTTP}, javax and jakarta).
 *
 * <p>A server begin point fills the {@code F_*} fields, puts {@link #serverBegin} last in ENTER and
 * {@link #serverEnd} first in ON_SUBMIT, and carries {@code .guard(SERVER_GUARD)}; its RETURN and ERROR chains
 * never drop the record and set {@link #F_STATUS} (and {@link #F_EX}). Client begin points do the same with
 * {@link #clientBegin}/{@link #clientEnd} ({@link #CLIENT_GUARD}) or {@link #wireBegin}/{@link #wireEnd}
 * ({@link #WIRE_GUARD}).</p>
 */
public class HttpModule extends AgentModule {

    /** Guard name of server begin points. */
    public static final String SERVER_GUARD = "http.server";
    /** Guard name of outer client begin points. */
    public static final String CLIENT_GUARD = "http.client";
    /** Guard name of wire clients. */
    public static final String WIRE_GUARD = "http.client.wire";

    /** {@code http.route} metric label of a request for which nothing set a route; never a Span attribute. */
    public static final String UNMATCHED_ROUTE = "(unmatched)";

    /** Name of the client pool gauge (unit {@code {connection}}), declared by the pool-owning client leaves. */
    public static final String OPEN_CONNECTIONS = "http.client.open_connections";
    /** Label of {@link #OPEN_CONNECTIONS}: {@code idle} or {@code active}. */
    public static final String CONNECTION_STATE = "http.connection.state";
    /** Label of {@link #OPEN_CONNECTIONS}: the pool name. */
    public static final String POOL_NAME = "http.client.connection.pool.name";

    /** Record field: the request object (servlet request, client request). */
    public static final String F_REQ = "REQ";
    /** Record field: the response object. */
    public static final String F_RESP = "RESP";
    /** Record field: the request method. */
    public static final String F_METHOD = "METHOD";
    /** Record field: the server request path, without the query. */
    public static final String F_URI = "URI";
    /** Record field: the client request URL ({@code String}, {@code URI} or {@code URL}). */
    public static final String F_URL = "URL";
    /** Record field: the response status. */
    public static final String F_STATUS = "STATUS";
    /** Record field: the error thrown. */
    public static final String F_EX = "EX";
    /** Record field (server, optional): {@code url.scheme}. */
    public static final String F_SCHEME = "SCHEME";
    /** Record field (server, optional): {@code server.address}. */
    public static final String F_HOST = "HOST";
    /** Record field (server, optional): {@code server.port}. */
    public static final String F_PORT = "PORT";
    /** Record field (server, optional): {@code client.address}. */
    public static final String F_PEER = "PEER";
    /** Record field (server, optional): the protocol, e.g. {@code HTTP/1.1}. */
    public static final String F_PROTO = "PROTO";
    /** Record field (server, optional): {@code user_agent.original}. */
    public static final String F_UA = "UA";
    /** Record field (server, optional): {@code http.request.body.size}. */
    public static final String F_REQ_SIZE = "REQ_SIZE";
    /**
     * Record field (client, optional): {@code TRUE} when the message of {@code EX} may hold a secret. From
     * {@link #clientEnd} or {@link #wireEnd} on, no record holds the message of that exception or of one of its causes,
     * also wrapped: neither {@code exception.message} of any Span nor the exception stored in a Call Tree. It needs no
     * client Span. Records written before that are covered only by {@code tracer.exception.message.exclude}: a trace
     * that begins and ends below the hooked method, and with {@code tracer.type = streaming}, which writes an
     * exception when the innermost frame throws it, every frame below the hooked method.
     */
    public static final String F_HIDE_MESSAGE = "HTTP_HIDE_MESSAGE";
    /**
     * Record field (client, optional): {@code TRUE} when the call may send no HTTP request at all (a model in the JVM,
     * an answer from a cache). Such an outer request that returns without a wire call is no call in
     * {@code http.client.request.duration}; every other one is.
     */
    public static final String F_HTTP_OPTIONAL = "HTTP_OPTIONAL";

    /**
     * Server fields read only by {@link #serverBegin}, which removes them: the record stays as long as the request is
     * open.
     */
    private static final String[] BEGIN_FIELDS = {F_SCHEME, F_HOST, F_PORT, F_PEER, F_PROTO, F_UA, F_REQ_SIZE};

    /** Longest chain of causes looked at for {@link #F_HIDE_MESSAGE}. */
    private static final int MAX_CAUSES = 32;

    /** Least number of exceptions (each cause counts) remembered for {@link #F_HIDE_MESSAGE}. */
    private static final int MIN_HIDDEN_ERRORS = 1000;

    /**
     * Span attribute of an async server request: how it ended ({@code complete}, {@code error}, {@code abort}; servlet
     * async adds {@code timeout}).
     */
    public static final String ASYNC_OUTCOME = "zorka.http.async.outcome";

    /** Span attribute and metric label: how a streaming response ended. */
    static final String STREAM_CLOSE = "http.response.stream.close";

    /** Superclass of Spring's exchange decorators, compared by name (no class is loaded). */
    private static final TypeCheck EXCHANGE = TypeCheck.of("org.springframework.web.server.ServerWebExchange");
    private static final TypeCheck EXCHANGE_DECORATOR =
        TypeCheck.of("org.springframework.web.server.ServerWebExchangeDecorator");
    /** {@link Tracer#CTX_HEADERS}, read for every server request. */
    private static final String[] CTX_HEADERS = Tracer.CTX_HEADERS.toArray(new String[0]);
    /** Most decorators {@link #webExchange} unwraps. */
    private static final int MAX_UNWRAP = 16;

    /** Record field holding the {@link ServerRequest} of a begin point's record. */
    static final String F_SERVER_STATE = "HTTP_SERVER_STATE";
    /** Record field marking a redispatch of an open async request (holds its {@link ServerRequest}). */
    static final String F_REDISPATCH = "HTTP_REDISPATCH";
    /** Record field holding the {@link ClientSlot} the record owns. */
    static final String F_CLIENT_SLOT = "HTTP_CLIENT_SLOT";
    /** Record field holding the {@link ClientSlot} of an inner wire record. */
    static final String F_WIRE_INNER = "HTTP_WIRE_INNER";
    /** Record field holding the thread's slot from before {@link #interceptorsBegin} or {@link #chainEndBegin}. */
    private static final String F_CLIENT_PREVIOUS = "HTTP_CLIENT_PREVIOUS";
    private static final String F_COVERED = "HTTP_COVERED";
    private static final String F_COVER_PREVIOUS = "HTTP_COVER_PREVIOUS";
    /** Record field holding the map that captures the client Span's context for "inject at wire". */
    private static final String F_CTX_CAPTURE = "HTTP_CTX_CAPTURE";

    /** Headers of a trace context that a carrier set by the application may already hold. */
    private static final String[] CTX_PRESENT = {"traceparent", "b3", "x-b3-traceid", "uber-trace-id"};

    /** Carrier over the {@code Map<String, String>} that captures injected headers. */
    private static final CarrierAccess CAPTURE = new CarrierAccess() {
        @Override
        public String get(Object carrier, String name) {
            return carrier instanceof Map ? (String) ((Map<?, ?>) carrier).get(name) : null;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void set(Object carrier, String name, String value) {
            if (carrier instanceof Map) {
                ((Map<String, String>) carrier).put(name, value);
            }
        }
    };

    private static final String TAG_DESC_HINT = "the Zabbix discovery of zorka.tag.calls lists tag names only";

    /** Header names never captured, even when listed in {@code http.headers.include}. */
    static final List<String> NEVER_HEADERS = Collections.unmodifiableList(Arrays.asList(
        "authorization", "proxy-authorization", "cookie", "set-cookie"));

    /** Methods of RFC 9110 and PATCH: the other ones are {@code _OTHER} in the metric labels. */
    private static final Set<String> KNOWN_METHODS = new HashSet<String>(Arrays.asList(
        "GET", "HEAD", "POST", "PUT", "DELETE", "CONNECT", "OPTIONS", "TRACE", "PATCH"));

    private final boolean trace;
    private final boolean stats;
    private final boolean dtrace;
    private final int dtraceInputFlags;
    private final ProbeGroup serverGroup;
    private final ProbeGroup clientGroup;
    private final CallMetric serverDuration;
    private final CallMetric streamDuration;
    private final CallMetric clientDuration;
    private final CallMetric tagDuration;
    private final LongAdder activeRequests = new LongAdder();
    private final boolean params;
    private final boolean cookies;
    private final boolean headers;
    private final long traceTime;
    private final Set<String> errorCodes;
    /** Agent attributes for async server Spans, by name: name and value alternate. */
    private final String[] agentAttrPairs;

    private final String paramPrefix;
    private final List<String> paramIncludes;
    private final List<String> paramExcludes;
    private final int paramMaxLen;

    private final String cookieInPrefix;
    private final String cookieOutPrefix;
    private final List<String> cookieIncludes;
    private final List<String> cookieExcludes;
    private final int cookieMaxLen;

    private final String headerInPrefix;
    private final String headerOutPrefix;
    private final List<String> headerIncludes;
    private final List<String> headerNames;
    private final int headerMaxLen;

    private final SpyProcessor uriQualifier;
    private final SpyProcessor redirQualifier;
    private final SpyProcessor tagsChain;
    private final SpyProcessor markRecordError;
    private final CarrierAccess servletHeaders;
    private final ReactiveMessages messages;
    private final DynView<DecoratorView> decoratorView;
    private final DynView<ExchangeView> exchangeView;

    private final RequestRegistry<ServerRequest> registry;
    /**
     * Age limit (ms) of an open stream request, its stream state and its Async Span, in place of
     * {@code tracer.async.timeout}: {@code http.stream.timeout}, so that a stream whose end is never seen leaves.
     */
    private final long streamTimeoutMs;
    /** Stream states under their stream keys (emitters, hints maps); an overflow is counted. */
    private final RequestRegistry<HttpStream> streams;
    /** Client keys: keyed requests under their keys, and keys claimed to a thread's request. */
    private final RequestRegistry<ClientSlot> clients;
    /** Exceptions of ended client requests with {@link #F_HIDE_MESSAGE}, and their causes. */
    private final RequestRegistry<HiddenError> hiddenErrors;
    /** Says which messages the tracer does not record, see {@link #message}; also asks {@link #hiddenErrors}. */
    private final TracerModule tracerModule;
    private final ThreadLocal<ServerRequest> boundServer = new ThreadLocal<ServerRequest>();
    private final ThreadLocal<ClientSlot> clientSlot = new ThreadLocal<ClientSlot>();

    public HttpModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        TracerModule tm = ctx.require(TracerModule.class);
        tracerModule = tm;
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        cfg.obsolete("http.instrument.servlet", "use http.server.instrument");
        cfg.obsolete("http.stats.congestion", "requests in progress are the metric http.server.active_requests");
        cfg.obsolete("http.headers.exclude", "use http.headers.include");
        cfg.obsolete("http.stats.mbean", "HTTP statistics are the metric http.server.request.duration");

        serverGroup = ctx.group("http.server");
        clientGroup = ctx.group("http.client");

        dtrace = tm.dtraceEnabled();
        dtraceInputFlags = tm.dtraceInputFlags();
        stats = cfg.bool("http.stats", true);
        serverDuration = stats ? serverGroup.metrics().call("http.server.request.duration", "s", "http.server",
            "http.request.method", "http.route", "http.response.status_code") : null;
        streamDuration = stats ? serverGroup.metrics().call("http.server.stream.duration", "s", "http.server.stream",
            "http.request.method", "http.route", STREAM_CLOSE) : null;
        clientDuration = stats ? clientGroup.metrics().call("http.client.request.duration", "s", "http.client",
            "http.request.method", "server.address", "http.response.status_code") : null;

        streamTimeoutMs = Math.max(cfg.longValue("http.stream.timeout", 86400000L),
            cfg.longValue("tracer.async.timeout", 300000L));
        registry = new RequestRegistry<ServerRequest>(cfg.intValue("tracer.async.max", 10000),
            cfg.longValue("tracer.async.timeout", 300000L) * 1000000L, System::nanoTime, this::expired);
        clients = new RequestRegistry<ClientSlot>(cfg.intValue("tracer.async.max", 10000),
            cfg.longValue("tracer.async.timeout", 300000L) * 1000000L, System::nanoTime, s -> s.end());
        streams = new RequestRegistry<HttpStream>(cfg.intValue("tracer.async.max", 10000),
            cfg.longValue("tracer.async.timeout", 300000L) * 1000000L, System::nanoTime, s -> { },
            MetricsModule::countAsyncOverflow);
        // it holds exceptions, no Async Spans: a small tracer.async.max must not make it forget them
        hiddenErrors = new RequestRegistry<HiddenError>(
            Math.max(MIN_HIDDEN_ERRORS, cfg.intValue("tracer.async.max", 10000)), Long.MAX_VALUE,
            System::nanoTime, e -> { });
        tm.hideMessagesIf(t -> hiddenErrors.get(t) != null); // an empty registry allocates nothing

        if (stats) {
            final GaugeMetric active = serverGroup.metrics().gauge("http.server.active_requests", "{request}",
                "http.server.active_requests");
            serverGroup.metrics().onCollect(() -> {
                registry.sweep();
                clients.sweep();
                streams.sweep();
                hiddenErrors.sweep();
                active.set(activeRequests.sum());
            });
        }

        trace = cfg.bool("http.trace", tm.traceEnabled());
        traceTime = cfg.longValue("http.trace.time", tm.minTraceTime());

        params = cfg.bool("http.params", false);
        paramPrefix = cfg.string("http.params.prefix", "http.request.param.");
        paramIncludes = cfg.list("http.params.include");
        paramExcludes = cfg.list("http.params.exclude");
        paramMaxLen = cfg.intValue("http.param.maxlen", 256);

        cookies = cfg.bool("http.cookies", false);
        cookieInPrefix = cfg.string("http.cookies.iprefix", "http.request.cookie.");
        cookieOutPrefix = cfg.string("http.cookies.oprefix", "http.response.cookie.");
        cookieIncludes = cfg.list("http.cookies.include");
        cookieExcludes = cfg.list("http.cookies.exclude");
        cookieMaxLen = cfg.intValue("http.cookie.maxlen", 128);

        headerInPrefix = cfg.string("http.headers.iprefix", "http.request.header.");
        headerOutPrefix = cfg.string("http.headers.oprefix", "http.response.header.");
        headerIncludes = allowedHeaders(cfg.list("http.headers.include"));
        List<String> names = new ArrayList<String>();
        for (String h : headerIncludes) {
            if (!h.startsWith("~")) {
                names.add(h.toLowerCase(Locale.ROOT));
            }
        }
        headerNames = Collections.unmodifiableList(names);
        headers = cfg.bool("http.headers", false) && !headerIncludes.isEmpty();
        headerMaxLen = cfg.intValue("http.headers.maxlen", 256);

        List<String> uriExcludes = new ArrayList<String>(
            cfg.list("http.trace.exclude", "/favicon.ico", "/actuator/prometheus"));
        uriExcludes.addAll(TracerModule.ownPaths(ctx));
        uriQualifier = spy.stringMatcher("URI", cfg.list("http.trace.include"), uriExcludes);

        errorCodes = Collections.unmodifiableSet(cfg.set("http.error.codes"));
        agentAttrPairs = agentAttrPairs(ctx.agentAttrs());
        markRecordError = spy.markError();
        servletHeaders = new ServletHeaders(ctx.dyn());
        messages = new ReactiveMessages(ctx.dyn());
        decoratorView = ctx.dyn().view(DecoratorView.class);
        exchangeView = ctx.dyn().view(ExchangeView.class);

        redirQualifier = cfg.has("http.redir.errors")
            ? spy.subchain(
                spy.stringMatcher("REDIRECT", cfg.list("http.redir.errors"), Collections.<String>emptyList()),
                tracer.traceFlags("HTTP", Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK))
            : null;

        ZabbixModule.tagMetadata(ctx, "HTTP");

        cfg.obsolete("http.tags.0.desc", TAG_DESC_HINT);
        for (int i = 1; cfg.has("http.tags." + i + ".uri"); i++) {
            cfg.obsolete("http.tags." + i + ".desc", TAG_DESC_HINT);
        }
        boolean tags = stats && cfg.bool("http.tags", false);
        tagDuration = tags ? ctx.metrics().call("zorka.tag.duration", "s", "zorka.tag",
            "zorka.tag.group", "zorka.tag") : null;
        tagsChain = tags ? tagsChain(cfg, spy) : null;

        servlet(spy, tracer);
    }

    /** @return the agent attributes with a value, sorted by name: name and value alternate */
    private static String[] agentAttrPairs(Map<String, String> attrs) {
        List<String> ret = new ArrayList<String>();
        if (attrs == null) {
            return new String[0];
        }
        for (Map.Entry<String, String> e : new TreeMap<String, String>(attrs).entrySet()) {
            if (e.getValue() != null) {
                ret.add(e.getKey());
                ret.add(e.getValue());
            }
        }
        return ret.toArray(new String[0]);
    }

    /** @return the include list without the never-captured names (case-insensitive) */
    private static List<String> allowedHeaders(List<String> includes) {
        List<String> ret = new ArrayList<String>();
        for (String h : includes) {
            if (!NEVER_HEADERS.contains(h.toLowerCase(Locale.ROOT))) {
                ret.add(h);
            }
        }
        return Collections.unmodifiableList(ret);
    }

    /** One flat chain: the tag by the first matching {@code http.tags.N.uri}, counted in {@code zorka.tag.duration}. */
    private SpyProcessor tagsChain(ModuleConfig cfg, Spy spy) {
        ctx.log().info("Enabling HTTP tagging ...");
        List<SpyProcessor> chain = new ArrayList<SpyProcessor>();
        chain.add(spy.put("TAG", cfg.string("http.tags.0", "OTHER")));
        for (int i = 1; cfg.has("http.tags." + i + ".uri"); i++) {
            String uri = cfg.string("http.tags." + i + ".uri", null);
            String tag = cfg.string("http.tags." + i, null);
            ctx.log().info("HTTP_TAG: " + uri + " -> " + tag);
            chain.add(spy.transform("TAG", "URI", uri, tag));
        }
        chain.add(spy.put("TAG_GROUP", "http"));
        chain.add(spy.callStats(tagDuration, "T", "TAG_GROUP", "TAG"));
        ZabbixModule.tagMetadata(ctx, "HTTP:TAGS");
        return spy.subchain(chain.toArray(new SpyProcessor[0]));
    }

    /** {@code SERVLET_HTTP}: generic {@code Servlet.service}, javax and jakarta, a server begin point. */
    private void servlet(Spy spy, Tracer tracer) {
        // Null slots are skipped by the agent.
        serverGroup.add(spy.instrument("SERVLET_HTTP")
            .onEnter(
                spy.fetchArg("THIS", 0), spy.fetchArg(F_REQ, 1), spy.fetchArg(F_RESP, 2),
                servletRequest(),
                serverBegin(F_REQ, servletHeaders))
            .onReturn(spy.format(F_STATUS, "${RESP.status}"))
            .onError(spy.fetchError(F_EX), spy.format(F_STATUS, "${RESP.status}"))
            .onSubmit(
                serverEnd(),
                spy.get("USER", F_REQ, "remoteUser"),
                trace ? spy.subchain(
                    tracer.formatAttr("servlet.info", "${THIS.servletInfo}"),
                    tracer.attr("enduser.id", "USER"),
                    cookies ? cookiesProcessor(true, true) : null,
                    headers ? headersProcessor(true, true) : null,
                    params ? paramProcessor() : null
                ) : null,
                !headers && redirQualifier != null ? redirect(ctx.dyn(), this) : null,
                redirQualifier,
                tagsChain)
            .include(
                spy.byAnyInterfaceAndMethod(0, "javax.servlet.Servlet", "service", "void",
                    "javax.servlet.ServletRequest", "javax.servlet.ServletResponse"),
                spy.byAnyInterfaceAndMethod(0, "jakarta.servlet.Servlet", "service", "void",
                    "jakarta.servlet.ServletRequest", "jakarta.servlet.ServletResponse"))
            .guard(SERVER_GUARD));
    }

    // Groups

    /** @return Probe Group {@code http.server}: every HTTP server Probe is added through it */
    public ProbeGroup serverGroup() {
        return serverGroup;
    }

    /** @return Probe Group {@code http.client}: every HTTP client Probe is added through it */
    public ProbeGroup clientGroup() {
        return clientGroup;
    }

    // Accessors

    /** @return {@code http.trace}: trace HTTP requests (default: {@code tracer}) */
    public boolean trace() {
        return trace;
    }

    /** @return {@code http.stats}: collect request metrics (default yes) */
    public boolean stats() {
        return stats;
    }

    /** @return {@code http.params}: copy request parameters (default no) */
    public boolean params() {
        return params;
    }

    /** @return {@code http.cookies}: copy cookies (default no) */
    public boolean cookies() {
        return cookies;
    }

    /**
     * @return header capture is on: {@code http.headers} (default no) and a non-empty {@code http.headers.include}
     *         once the never-captured names ({@code authorization}, {@code proxy-authorization}, {@code cookie},
     *         {@code set-cookie}) are taken out
     */
    public boolean headers() {
        return headers;
    }

    /** @return {@code http.trace.time} in ms (default: {@code tracer.min.trace.time}) */
    public long traceTime() {
        return traceTime;
    }

    /** @return {@code http.error.codes}: status codes that mark a request as an error (unmodifiable) */
    public Set<String> errorCodes() {
        return errorCodes;
    }

    /**
     * @return filter on {@code URI} by {@code http.trace.include} / {@code http.trace.exclude}; it also drops the own
     *         pages of an Embedded Agent's application
     */
    public SpyProcessor uriQualifier() {
        return uriQualifier;
    }

    /** @return marks the trace as an error when {@code REDIRECT} matches {@code http.redir.errors}; null when unset */
    public SpyProcessor redirQualifier() {
        return redirQualifier;
    }

    /** @return tags the request by {@code http.tags.N.uri} and counts it by tag; null when {@code http.tags} is off */
    public SpyProcessor tagsChain() {
        return tagsChain;
    }

    // Probes without request state (servers/wls, servers/grizzly)

    /**
     * @return counts the request in {@code http.server.active_requests}; null without {@code http.stats}. For server
     *         Probes without request state: put it in {@code onEnter} after every filter, and {@link #serverStats()}
     *         in {@code onSubmit}.
     */
    public SpyProcessor serverEnter() {
        return stats ? rec -> {
            activeRequests.increment();
            return rec;
        } : null;
    }

    /**
     * @return records the request in {@code http.server.request.duration} with route {@value #UNMATCHED_ROUTE} and
     *         takes it out of {@code http.server.active_requests} (use it in {@code onSubmit}, with
     *         {@link #serverEnter()}): the label values are the {@code METHOD} field normalised by
     *         {@link #methodLabel} (into {@code METHOD_LABEL}) and {@code STATUS}; an error is the error stage of the
     *         record with {@code ERROR_TYPE} as the type. Null without {@code http.stats}. Put it after
     *         {@link #statusError} and ahead of nothing that drops records.
     */
    public SpyProcessor serverStats() {
        Spy spy = ctx.spy();
        return stats ? spy.subchain(methodLabel(F_METHOD, "METHOD_LABEL"),
            spy.put("ROUTE_LABEL", UNMATCHED_ROUTE),
            rec -> {
                activeRequests.decrement();
                return rec;
            },
            spy.callStats(serverDuration, "T", "METHOD_LABEL", "ROUTE_LABEL", F_STATUS)) : null;
    }

    /**
     * @return marks the request as an error (the record, and the trace when {@code traceMark}) when {@code STATUS}
     *         is in {@code http.error.codes}; its {@code ERROR_TYPE} is then the status, unless an exception set
     *         it already
     */
    public SpyProcessor statusError(boolean traceMark) {
        Spy spy = ctx.spy();
        return spy.subchain(
            spy.valSetFilter(F_STATUS, errorCodes),
            rec -> {
                if (rec.get(Spy.ERROR_TYPE) == null) {
                    rec.put(Spy.ERROR_TYPE, rec.get(F_STATUS));
                }
                return rec;
            },
            spy.markError(),
            traceMark ? ctx.tracer().markError() : null);
    }

    /**
     * @return for {@code onError}, after {@code spy.fetchError("EX")}: {@code ERROR_TYPE} is the exception class
     *         name; with tracing, the trace is submitted and has {@code error.type} and {@code exception.message}
     */
    public SpyProcessor errorAttrs() {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.subchain(
            spy.format(Spy.ERROR_TYPE, "${EX.class.name}"),
            trace ? spy.subchain(
                uriQualifier,
                tracer.flags(Tracer.SUBMIT_TRACE),
                tracer.formatAttr("error.type", "${EX.class.name}"),
                rec -> {
                    String msg = message(rec.get(F_EX));
                    if (msg != null) {
                        tracer.newAttr("exception.message", msg);
                    }
                    return rec;
                }
            ) : null);
    }

    /** @return sets {@code span.kind=SERVER} on the Span just begun */
    public SpyProcessor serverKind() {
        return ctx.tracer().formatAttr("span.kind", "SERVER");
    }

    // Server requests

    /**
     * @return ENTER processor reading the javax or jakarta servlet request in {@link #F_REQ} (through {@link Dyn})
     *         into the server fields: {@code METHOD}, {@code URI}, {@code SCHEME}, {@code HOST}, {@code PORT},
     *         {@code PEER}, {@code PROTO}, {@code UA}, {@code REQ_SIZE}; absent values are not put
     */
    public SpyProcessor servletRequest() {
        final DynView<ServletRequestView> view = ctx.dyn().view(ServletRequestView.class);
        return rec -> {
            ServletRequestView v = view.of(rec.get(F_REQ));
            if (v != null) {
                put(rec, F_METHOD, v.getMethod());
                put(rec, F_URI, v.getRequestURI());
                put(rec, F_SCHEME, v.getScheme());
                put(rec, F_HOST, v.getServerName());
                put(rec, F_PORT, v.getServerPort());
                put(rec, F_PEER, v.getRemoteAddr());
                put(rec, F_PROTO, v.getProtocol());
                put(rec, F_UA, v.getHeader("user-agent"));
                put(rec, F_REQ_SIZE, v.getContentLengthLong());
            }
            return rec;
        };
    }

    private static void put(Map<String, Object> rec, String field, Object value) {
        if (value != null) {
            rec.put(field, value);
        }
    }

    /** @return read-only carrier over a servlet request or response ({@code getHeader}); {@code set} does nothing */
    public CarrierAccess servletHeaders() {
        return servletHeaders;
    }

    /**
     * Last ENTER processor of a server begin point (definition with {@code .guard(SERVER_GUARD)}): a record marked
     * as a redispatch by {@link #serverDispatch} passes through unchanged and begins nothing (no exclude check, no
     * request state, no Span); else drops the record of a request whose {@code URI} is excluded by
     * {@code http.trace.include/exclude}; else opens the request state, binds the thread to it, counts it in
     * {@code http.server.active_requests} and, with {@code http.trace}, begins the {@code http} Span with the server
     * attributes; with distributed tracing it reads the trace context headers through {@code access} from the
     * carrier in {@code carrierField}. Removes the server fields that nothing reads later ({@code SCHEME},
     * {@code HOST}, {@code PORT}, {@code PEER}, {@code PROTO}, {@code UA}, {@code REQ_SIZE}).
     *
     * @param carrierField record field of the request headers carrier (null: none)
     * @param access       reads the carrier
     */
    public SpyProcessor serverBegin(final String carrierField, final CarrierAccess access) {
        Tracer tracer = ctx.tracer();
        final SpyProcessor begin = trace ? tracer.begin(TraceTypes.HTTP, traceTime) : null;
        final SpyProcessor agentAttrs = trace ? tracer.formatAttrs(ctx.agentAttrs()) : null;
        final SpyProcessor dtraceIn = trace && dtrace && carrierField != null && access != null
            ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_SERVER) : null;
        return rec -> {
            if (rec.get(F_REDISPATCH) != null) {
                return rec;
            }
            if (uriQualifier.process(rec) == null) {
                return null;
            }
            Object m = rec.get(F_METHOD);
            ServerRequest r = new ServerRequest(System.nanoTime(), m != null ? m.toString() : null, trace);
            boundServer.set(r);
            rec.put(F_SERVER_STATE, r);
            activeRequests.increment();
            if (trace) {
                begin.process(rec);
                agentAttrs.process(rec);
                final Tracer t = ctx.tracer();
                serverAttrs(t::newAttr, rec);
                if (dtraceIn != null) {
                    Object carrier = rec.get(carrierField);
                    if (carrier != null) {
                        for (String h : CTX_HEADERS) {
                            String v = getHeader(access, carrier, h);
                            if (v != null) {
                                rec.put(h, v);
                            }
                        }
                    }
                    dtraceIn.process(rec);
                }
            }
            for (String f : BEGIN_FIELDS) {
                rec.remove(f);
            }
            return rec;
        };
    }

    private static String getHeader(CarrierAccess access, Object carrier, String name) {
        try {
            return access.get(carrier, name);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The server attributes from the record's server fields, into a sink (the thread's Span or an Async Span). */
    private static void serverAttrs(BiConsumer<String, Object> sink, Map<String, Object> rec) {
        sink.accept("span.kind", "SERVER");
        strAttr(sink, "http.request.method", rec.get(F_METHOD));
        strAttr(sink, "url.path", rec.get(F_URI));
        strAttr(sink, "url.scheme", rec.get(F_SCHEME));
        strAttr(sink, "server.address", rec.get(F_HOST));
        Object port = rec.get(F_PORT);
        if (port instanceof Number && ((Number) port).intValue() > 0) {
            sink.accept("server.port", port);
        }
        strAttr(sink, "client.address", rec.get(F_PEER));
        Object proto = rec.get(F_PROTO);
        if (proto != null) {
            sink.accept("network.protocol.version", protocolVersion(proto.toString()));
        }
        strAttr(sink, "user_agent.original", rec.get(F_UA));
        Object size = rec.get(F_REQ_SIZE);
        if (size instanceof Number && ((Number) size).longValue() >= 0) {
            sink.accept("http.request.body.size", ((Number) size).longValue());
        }
    }

    /** @return the part after the slash; for the usual protocols a constant, not a new String per request */
    private static String protocolVersion(String protocol) {
        switch (protocol) {
            case "HTTP/1.1":
                return "1.1";
            case "HTTP/2.0":
                return "2.0";
            case "HTTP/1.0":
                return "1.0";
            default:
                return protocol.substring(protocol.indexOf('/') + 1);
        }
    }

    private static void strAttr(BiConsumer<String, Object> sink, String name, Object value) {
        if (value != null) {
            sink.accept(name, value.toString());
        }
    }

    private static void newAttr(Tracer tracer, String name, Object value) {
        if (value != null) {
            tracer.newAttr(name, value.toString());
        }
    }

    /**
     * First ON_SUBMIT processor of a server begin point: unbinds the thread; for a request not made pending by
     * {@link #serverAsync}, the terminal event (status from {@code STATUS}, error from {@code EX}); flushes the
     * request's attributes onto the thread's Span when the terminal event has happened (and ends a detached Span
     * of a pending request whose terminal event came first). A redispatch ({@link #serverDispatch}) unbinds the
     * thread, keeps the dispatch's exception ({@code EX}) as the request's error unless it already has one or has
     * ended, and drops the record, so the rest of the chain does not run for it.
     */
    public SpyProcessor serverEnd() {
        return rec -> {
            Object rd = rec.get(F_REDISPATCH);
            if (rd instanceof ServerRequest) {
                boundServer.remove();
                firstError((ServerRequest) rd, rec.get(F_EX));
                return null;
            }
            Object o = rec.get(F_SERVER_STATE);
            if (!(o instanceof ServerRequest)) {
                return rec;
            }
            ServerRequest r = (ServerRequest) o;
            boundServer.remove();
            if (!r.pending && terminal(r, rec.get(F_STATUS), rec.get(F_EX), null, rec)) {
                r.ended();
            }
            if (r.dispatched() && flushOnThread(r) && r.pending) {
                // the terminal event came before the dispatch's end: the detached Span is still attached to this
                // thread, which writes it; the end is deferred by the tracer to the frame's return
                Object k = r.asyncKey();
                if (k != null) {
                    ctx.tracer().asyncSpanEnd(k, r.error instanceof Throwable ? r.error : r.errorType);
                }
            }
            return rec;
        };
    }

    /**
     * Frees {@code key} when a lingering request (an ended stream request) still holds it: a recycled request
     * object must never stay unregistered.
     *
     * @return true (for use in conditions)
     */
    private boolean freeLingering(Object key) {
        ServerRequest old = registry.get(key);
        if (old != null && old.lingering && old.isClaimed()) {
            registry.remove(old);
        }
        return true;
    }

    /** @return true when the calling thread is bound to a server request, open or ended (tests) */
    boolean threadBound() {
        return boundServer.get() != null;
    }

    /** @return true while the calling thread is bound to an open server request */
    public boolean serverActive() {
        ServerRequest r = boundServer.get();
        return r != null && !r.isClaimed();
    }

    /** @return sets attribute {@code attrName} of the thread's server request from record field {@code srcField} */
    public SpyProcessor serverAttr(final String attrName, final String srcField) {
        return rec -> {
            setServerAttr(attrName, rec.get(srcField));
            return rec;
        };
    }

    /** Sets an attribute of the server Span of the request bound to the calling thread; nothing without one. */
    public void setServerAttr(String attrName, Object value) {
        ServerRequest r = boundServer.get();
        if (r != null) {
            r.attr(attrName, value);
        }
    }

    /** Sets an attribute of the server Span of the request registered under {@code key} (else the thread's). */
    public void setServerAttr(Object key, String attrName, Object value) {
        ServerRequest r = request(key);
        if (r != null) {
            r.attr(attrName, value);
        }
    }

    /** {@link #serverMetric(Object, CallMetric, String...)} for the request bound to the calling thread. */
    public void serverMetric(CallMetric metric, String... labelValues) {
        metric(boundServer.get(), metric, labelValues);
    }

    /**
     * Registers one extra call metric on the open request under {@code key} (else the thread's); nothing without one.
     * The request's terminal event records it once, whatever {@code http.stats} says and also for a streaming
     * response: with the duration of the whole request and its {@code error.type}. A later call for the same request
     * replaces the earlier one; an expired request records nothing.
     */
    public void serverMetric(Object key, CallMetric metric, String... labelValues) {
        metric(request(key), metric, labelValues);
    }

    private static void metric(ServerRequest r, CallMetric metric, String[] labelValues) {
        if (r != null && metric != null && !r.isClaimed()) {
            r.metric = new ServerRequest.Metric(metric, labelValues);
        }
    }

    /** @return sets the route template ({@code http.route}) of the thread's request from {@code srcField} */
    public SpyProcessor serverRoute(final String srcField) {
        return rec -> {
            Object v = rec.get(srcField);
            setServerRoute(v != null ? v.toString() : null);
            return rec;
        };
    }

    /** Sets the route template ({@code http.route}) of the thread's request; null changes nothing. */
    public void setServerRoute(String template) {
        route(boundServer.get(), template);
    }

    /** Sets the route template of the request registered under {@code key} (else the thread's). */
    public void setServerRoute(Object key, String template) {
        route(request(key), template);
    }

    private static void route(ServerRequest r, String template) {
        if (r != null && template != null && !r.isClaimed()) {
            r.route = template;
        }
    }

    /** @return sets the error (a {@code Throwable} or an {@code error.type} string) of the thread's request */
    public SpyProcessor serverError(final String srcField) {
        return rec -> {
            setServerError(rec.get(srcField));
            return rec;
        };
    }

    /** Sets the error of the thread's request: a request that ends without an exception (handled exception). */
    public void setServerError(Object error) {
        error(boundServer.get(), error);
    }

    /** Sets the error of the request registered under {@code key} (else the thread's). */
    public void setServerError(Object key, Object error) {
        error(request(key), error);
    }

    /**
     * Sets an exception a framework's error handler saw for the request under {@code key} (else the thread's): it
     * becomes the request's error only when the terminal event's status is 500 or more, or there is none (the
     * exception's own status is never read: the handler decides the response).
     */
    public void setServerErrorCandidate(Object key, Object error) {
        ServerRequest r = request(key);
        if (r != null && error != null && !r.isClaimed()) {
            r.errorCandidate = error;
        }
    }

    private static void error(ServerRequest r, Object error) {
        if (r != null && error != null && !r.isClaimed()) {
            r.error = error;
        }
    }

    /** Registers the thread's open request under one more key (a hand-off target); removed at the terminal event. */
    public void serverKey(Object key) {
        ServerRequest r = boundServer.get();
        if (r != null && !r.isClaimed()) {
            registry.put(key, r);
        }
    }

    /**
     * On the request thread: the request stays pending under {@code key} after this dispatch, so the dispatch's
     * {@link #serverEnd} is no terminal event; {@link #endServer} ends it. Nothing when the registry is full (the
     * request then ends with its dispatch).
     */
    public void serverAsync(Object key) {
        ServerRequest r = boundServer.get();
        if (r != null && !r.isClaimed() && freeLingering(key) && registry.put(key, r)) {
            r.asyncKey(key);
            r.containerAsync = true;
            r.pending = true;
        }
    }

    /** @return true while a request is registered under {@code key} and not ended */
    public boolean serverOpen(Object key) {
        ServerRequest r = registry.get(key);
        return r != null && !r.isClaimed();
    }

    /** Binds the calling thread to the open request under {@code key} (a later dispatch), for the thread forms. */
    public void bindServer(Object key) {
        ServerRequest r = registry.get(key);
        if (r != null && !r.isClaimed()) {
            boundServer.set(r);
        }
    }

    /** Unbinds the calling thread from its server request. */
    public void unbindServer() {
        boundServer.remove();
    }

    // Async server requests (WEBFLUX): a request with no thread binding, ended by endServer

    /**
     * Async server begin point, for servers whose request is no thread's call (Reactor Netty): drops nothing; skips a
     * request whose {@code URI} is excluded by {@code http.trace.include/exclude}, and one met while the thread is
     * bound to a server request ({@link #serverActive()}: a servlet-hosted stack). Else opens the request state under
     * the key in {@code keyField} (no thread binding, so {@link #endServer} ends it from any thread), counts it in
     * {@code http.server.active_requests} and, with {@code http.trace}, begins an {@code http} Async Span keyed by it
     * with the server attributes of the server fields ({@code METHOD}, {@code URI}, {@code SCHEME}, {@code HOST},
     * {@code PORT}, {@code PEER}, {@code PROTO}, {@code UA}, {@code REQ_SIZE}); with distributed tracing the trace
     * context of the carrier in {@code carrierField}, read through {@code access}, is its remote parent.
     *
     * @param keyField     record field of the primary key (the server's own request object)
     * @param carrierField record field of the request headers carrier (null: none)
     * @param access       reads the carrier
     */
    public SpyProcessor serverBeginAsync(final String keyField, final String carrierField, final CarrierAccess access) {
        return rec -> {
            try {
                if (serverActive() || uriQualifier.process(rec) == null) {
                    return rec;
                }
                Object m = rec.get(F_METHOD);
                beginAsync(rec.get(keyField), m != null ? m.toString() : null,
                    carrierField != null ? rec.get(carrierField) : null, access, rec);
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * Direct form of {@link #serverBeginAsync(String, String, CarrierAccess)}: the key is the carrier, no server field
     * is read (add attributes with the keyed setters).
     *
     * @return true when a request was opened under {@code key}; false for a null key, one already registered, or a
     * full registry, which counts in {@code AsyncOverflow}
     */
    public boolean serverBeginAsync(Object key, CarrierAccess access) {
        return beginAsync(key, null, key, access, null);
    }

    private boolean beginAsync(Object key, String method, Object carrier, CarrierAccess access,
                               Map<String, Object> fields) {
        if (key == null || !freeLingering(key) || registry.get(key) != null) {
            return false;
        }
        ServerRequest r = new ServerRequest(System.nanoTime(), method, trace);
        if (!registry.put(key, r)) {
            countRefused(registry, key);
            return false;
        }
        r.asyncKey(key);
        r.pending = true;
        r.dispatched();
        activeRequests.increment();
        if (trace) {
            final Tracer tracer = ctx.tracer();
            tracer.asyncSpanBeginFrom(TraceTypes.HTTP, key, dtrace ? carrier : null, access);
            for (int i = 0; i < agentAttrPairs.length; i += 2) {
                tracer.asyncSpanAttr(key, agentAttrPairs[i], agentAttrPairs[i + 1]);
            }
            if (fields != null) {
                serverAttrs((n, v) -> tracer.asyncSpanAttr(key, n, v), fields);
            } else {
                tracer.asyncSpanAttr(key, "span.kind", "SERVER");
            }
        }
        return true;
    }

    /** Registers the open request under {@code existingKey} under one more key, from any thread. */
    public void serverKey(Object existingKey, Object newKey) {
        ServerRequest r = existingKey != null ? registry.get(existingKey) : null;
        if (r != null && !r.isClaimed()) {
            registry.put(newKey, r);
        }
    }

    // Streaming responses (STREAMING)

    /**
     * Attaches a stream state to the request bound to the calling thread (MVC {@code ResponseBodyEmitter.initialize})
     * and maps {@code streamKey} to it: the key's unattached state ({@link #earlyStream}: made by early sends, or now),
     * so a concurrent send counts into the same state. Sets {@code http.response.streaming} on the request now. A
     * request that is a stream already keeps its state: the further key is mapped to it, with what its early sends
     * counted.
     *
     * @return the request's stream state (an existing one for a second attach); null without an open request
     */
    public HttpStream serverStream(Object streamKey) {
        ServerRequest r = boundServer.get();
        if (r == null || r.isClaimed()) {
            return null;
        }
        if (r.stream != null) {
            return mapStream(streamKey, r.stream);
        }
        // the key's state, made and mapped now when there is none: a send of another thread racing with this
        // attach (6.2+: initialize sets the handler after this point) makes or finds the same one, never a second
        HttpStream early = earlyStream(streamKey);
        HttpStream s = attach(r, early != null && early.request == null ? early : null, false);
        // null: no key, or refused by a full registry (counted once)
        return early != null ? mapStream(streamKey, s) : s;
    }

    /**
     * Attaches a stream state to the open request under {@code requestKey} (WebFlux writers; client requests have
     * none) and maps {@code streamKey} to it, unless it is null or an empty {@code Map}. Sets
     * {@code http.response.streaming} on the request now.
     *
     * @param sse an SSE response: element encodes then count bytes, not events
     * @return the request's stream state (an existing one for a second attach); null without an open request
     */
    public HttpStream serverStream(Object requestKey, Object streamKey, boolean sse) {
        ServerRequest r = requestKey != null ? registry.get(requestKey) : null;
        if (r == null || r.isClaimed()) {
            return null;
        }
        return mapStream(streamKey, attach(r, null, sse));
    }

    /**
     * An open stream is exempt from {@code tracer.async.timeout}: the request, the state and the Async Span get the
     * limit {@code http.stream.timeout}.
     *
     * @return the request's stream state: the one it has, else {@code early} (null: a new one), attached now
     */
    private HttpStream attach(ServerRequest r, HttpStream early, boolean sse) {
        HttpStream s;
        synchronized (r) {
            s = r.stream;
            if (s != null) {
                return s;
            }
            s = early != null ? early : new HttpStream(System.nanoTime(), sse);
            s.request = r;
            s.maxAge = TimeUnit.MILLISECONDS.toNanos(streamTimeoutMs);
            // before r.stream: a terminal event that sees the stream restamps after this
            r.maxAge = s.maxAge;
            r.stream = s;
            r.attr("http.response.streaming", Boolean.TRUE);
        }
        extendStreamSpan(r, r.asyncKey());
        return s;
    }

    /**
     * Gives the Async Span of a stream request the stream's limit. Called once {@code r.stream} is written, or once
     * the Span is under its key: an attach and a detach on two threads cannot both miss. Nothing without a key, or
     * when the key has no Async Span yet.
     */
    private void extendStreamSpan(ServerRequest r, Object key) {
        if (trace && r.traced && key != null) {
            ctx.tracer().asyncSpanTimeout(key, streamTimeoutMs);
        }
    }

    /**
     * Maps the key to an attached state; an unattached one it had (early sends) is replaced and its counts are added.
     * A key of another request's stream stays with it.
     *
     * @return {@code s}
     */
    private HttpStream mapStream(Object streamKey, HttpStream s) {
        if (isKey(streamKey) && !streams.put(streamKey, s)) {
            HttpStream early = streams.get(streamKey);
            if (early != null && early.request == null && streams.replace(streamKey, early, s)) {
                early.request = s.request;
                s.add(early);
            }
        }
        return s;
    }

    /**
     * Maps {@code newKey} to the stream state of {@code oldKey} (WebFlux: hints the encoders merge with the Reactor
     * context); nothing when {@code oldKey} has none, or {@code newKey} is no key or the same object.
     */
    public void streamAlias(Object oldKey, Object newKey) {
        if (newKey == oldKey || !isKey(newKey)) {
            return;
        }
        HttpStream s = stream(oldKey);
        if (s != null) {
            streams.put(newKey, s);
        }
    }

    /**
     * A send of the stream failed (MVC: an {@code IOException}, the client went away): ends its async request through
     * the terminal event with outcome {@code abort} (close {@code disconnect}, {@code error.type} from {@code error});
     * a later end by the container loses the race. As every stream request, it then lingers, ended, under its async
     * key (see {@code terminal}): a redispatch on it begins nothing.
     *
     * @return true when this call ended the request; false without an attached async request or when it has ended
     */
    public boolean streamFailed(HttpStream stream, Object error) {
        ServerRequest r = stream != null ? stream.request : null;
        if (r == null || r.isClaimed()) {
            return false;
        }
        Object key = r.asyncKey();
        if (key == null) {
            return false;
        }
        return endServer(key, null, error, "abort");
    }

    /** @return the stream state under {@code streamKey}, or null (none, null key, empty map) */
    public HttpStream stream(Object streamKey) {
        return isKey(streamKey) ? streams.get(streamKey) : null;
    }

    /**
     * @return the stream state under {@code streamKey}, made unattached when there is none (MVC sends before
     *         {@code ResponseBodyEmitter.initialize}); null when the registry is full or for no key
     */
    public HttpStream earlyStream(Object streamKey) {
        if (!isKey(streamKey)) {
            return null;
        }
        HttpStream s = streams.get(streamKey);
        if (s != null) {
            return s;
        }
        s = new HttpStream(System.nanoTime(), false);
        if (streams.put(streamKey, s)) {
            return s;
        }
        s = streams.get(streamKey);
        return s;
    }

    private static boolean isKey(Object streamKey) {
        return streamKey != null && !(streamKey instanceof Map && ((Map<?, ?>) streamKey).isEmpty());
    }

    /** @return UTF-8 length of {@code cs}, counted without encoding; 0 for null */
    public static long utf8Length(CharSequence cs) {
        if (cs == null) {
            return 0;
        }
        long n = 0;
        int len = cs.length();
        for (int i = 0; i < len; i++) {
            char c = cs.charAt(i);
            if (c < 0x80) {
                n++;
            } else if (c < 0x800) {
                n += 2;
            } else if (Character.isHighSurrogate(c) && i + 1 < len && Character.isLowSurrogate(cs.charAt(i + 1))) {
                n += 4;
                i++;
            } else {
                n += 3;
            }
        }
        return n;
    }

    /**
     * @return the registry key of a Spring {@code ServerWebExchange} or of any decorator of it: the unwrapped exchange
     *         ({@code ServerWebExchangeDecorator.getDelegate()} until not a decorator) when a request is registered
     *         under it, else the native request of its {@code getRequest()} (the server's own request: a Reactor
     *         Netty request, or a servlet request of a servlet-hosted stack), else the unwrapped exchange; null for
     *         null. Keyed setters given a key without a request use the thread's request.
     */
    public Object webExchange(Object exchange) {
        if (exchange == null) {
            return null;
        }
        Object x = exchange;
        for (int i = 0; i < MAX_UNWRAP && EXCHANGE_DECORATOR.is(x); i++) {
            Object d = decoratorView.of(x).getDelegate();
            if (d == null) {
                break;
            }
            x = d;
        }
        if (registry.get(x) != null) {
            return x;
        }
        Object nat = messages.nativeRequest(EXCHANGE.is(x) ? exchangeView.of(x).getRequest()
            : ctx.dyn().get(x, "request"));
        return nat != null ? nat : x;
    }

    /**
     * Terminal event of the request under {@code key}, from any thread: status, error, metric, keys removed; when
     * its dispatch has returned, the attributes go to the key's Async Span, which is ended.
     *
     * @param status response status, or null (the one known, if any)
     * @param error  a {@code Throwable}, an {@code error.type} string, or null
     * @return true only for the call that ended the request
     */
    public boolean endServer(Object key, Object status, Object error) {
        return endServer(key, status, error, null);
    }

    /**
     * {@link #endServer(Object, Object, Object)} that also sets {@value #ASYNC_OUTCOME} to {@code outcome} (when not
     * null), only for the call that ended the request: a terminal event that lost the race never overwrites it.
     *
     * @return true only for the call that ended the request
     */
    public boolean endServer(Object key, Object status, Object error, String outcome) {
        ServerRequest r = registry.get(key);
        if (r != null && r.lingering && r.isClaimed()) {
            registry.remove(r);
            return false;
        }
        if (r == null || !terminal(r, status, error, outcome, null)) {
            return false;
        }
        if (outcome != null) {
            r.attr(ASYNC_OUTCOME, outcome);
        }
        if (r.ended()) {
            Object k = r.asyncKey();
            flushAsync(r, k != null ? k : key);
        }
        return true;
    }

    private ServerRequest request(Object key) {
        ServerRequest r = key != null ? registry.get(key) : null;
        return r != null ? r : boundServer.get();
    }

    /**
     * The terminal event, once per request: status, error, keys, active requests and the request metric, or for a
     * streaming response the stream attributes and the stream metric instead; then the metric registered through
     * {@link #serverMetric}, if any.
     *
     * @param outcome how an async request ended ({@code complete}, {@code timeout}, {@code abort}, {@code error});
     *                null: the {@value #ASYNC_OUTCOME} attribute set already, if any
     * @return true for the call that claimed it
     */
    private boolean terminal(ServerRequest r, Object status, Object error, String outcome, Map<String, Object> rec) {
        // a stream request pending servlet async lingers, ended, under its async key: whichever end came first
        // (container hook, failed send), the container's later redispatch of it must begin nothing. Decided before
        // the claim, so no thread sees it claimed but not yet lingering (lingering counts only once claimed).
        Object asyncKey = r.asyncKey();
        boolean linger = r.stream != null && asyncKey != null && r.containerAsync;
        if (linger) {
            r.lingering = true;
        }
        if (!r.claim()) {
            return false;
        }
        if (linger) {
            // ended: it lingers for tracer.async.timeout from now, not for what is left of the stream's limit
            registry.restamp(r);
        }
        if (status != null) {
            r.status = status;
        }
        if (error != null) {
            r.error = error;
        }
        String st = r.status != null ? r.status.toString() : null;
        if (r.error == null && r.errorCandidate != null && (st == null || statusCode(st) >= 500)) {
            r.error = r.errorCandidate;
        }
        Object err = r.error;
        String errorType = err instanceof Throwable ? err.getClass().getName()
            : err != null ? err.toString() : st != null && errorCodes.contains(st) ? st : null;
        r.errorType = errorType;
        if (linger) {
            registry.removeExcept(r, asyncKey);
        } else {
            registry.remove(r);
        }
        activeRequests.decrement();
        long duration = System.nanoTime() - r.start;
        HttpStream stream = r.stream;
        if (stream != null) {
            endStream(r, stream, errorType, outcome);
        } else if (serverDuration != null) {
            serverDuration.record(duration, errorType, normMethod(r.method),
                r.route != null ? r.route : UNMATCHED_ROUTE, st);
        }
        if (rec != null && errorType != null) {
            rec.put(Spy.ERROR_TYPE, errorType);
            markRecordError.process(rec);
        }
        ServerRequest.Metric metric = r.metric;
        if (metric != null) {
            try {
                metric.metric.record(duration, errorType, metric.labelValues);
            } catch (RuntimeException e) {
                // the metric of another Module never stops the end of the request
            }
        }
        return true;
    }

    /** The stream part of the terminal event: attributes, close reason, stream metric, stream keys removed. */
    private void endStream(ServerRequest r, HttpStream stream, String errorType, String outcome) {
        Object o = outcome != null ? outcome : r.attr(ASYNC_OUTCOME);
        String close = closeReason(o != null ? o.toString() : null, errorType, stream.failed());
        r.attr("http.response.stream.events", stream.events());
        r.attr("http.response.stream.size", stream.size());
        r.attr(STREAM_CLOSE, close);
        streams.remove(stream);
        if (streamDuration != null) {
            streamDuration.record(System.nanoTime() - stream.start, errorType, normMethod(r.method),
                r.route != null ? r.route : UNMATCHED_ROUTE, close);
        }
    }

    /**
     * @return {@code http.response.stream.close} of a stream: by the async outcome ({@code abort} is a client that
     *         went away); without one, {@code error} for an error, else {@code complete}; a completion after a send
     *         that failed with an {@code IOException} is {@code disconnect}
     */
    static String closeReason(String outcome, String errorType, boolean sendFailed) {
        if ("timeout".equals(outcome)) {
            return "timeout";
        }
        if ("abort".equals(outcome)) {
            return "disconnect";
        }
        if ("error".equals(outcome) || outcome == null && errorType != null) {
            return "error";
        }
        return sendFailed ? "disconnect" : "complete";
    }

    /** An expired (or no longer reachable) request: out of the active requests, no metric. */
    private void expired(ServerRequest r) {
        if (r.claim()) {
            activeRequests.decrement();
            HttpStream stream = r.stream;
            if (stream != null) {
                streams.remove(stream);
            }
        }
    }

    /** @return true when this call flushed (the attributes written, or none for an untraced request) */
    private boolean flushOnThread(ServerRequest r) {
        if (!r.startFlush()) {
            return false;
        }
        if (!r.traced) {
            return true;
        }
        Tracer tracer = ctx.tracer();
        r.forEachAttr(tracer::newAttr);
        if (r.status != null) {
            tracer.newAttr("http.response.status_code", r.status.toString());
        }
        if (r.route != null) {
            tracer.newAttr("http.route", r.route);
        }
        if (r.errorType != null) {
            tracer.newAttr("error.type", r.errorType);
            String msg = message(r.error);
            if (msg != null) {
                tracer.newAttr("exception.message", msg);
            }
            tracer.newFlags(Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK);
        }
        return true;
    }

    /**
     * Message of an application exception, or {@code null}: also when {@code getMessage} throws, and for an exception
     * whose message the tracer does not record ({@link #F_HIDE_MESSAGE}, {@code tracer.exception.message.exclude}).
     */
    private String message(Object err) {
        if (!(err instanceof Throwable) || tracerModule.hidesMessage((Throwable) err)) {
            return null;
        }
        try {
            return ((Throwable) err).getMessage();
        } catch (Throwable e) {
            return null; // also an Error: a recursive getMessage gives a StackOverflowError
        }
    }

    /**
     * Hides the messages of the exception of a {@link #F_HIDE_MESSAGE} record, and of its causes, from every record
     * submitted later. Also without a client slot: a client Span is no condition for the message to be a secret.
     */
    private void hideMessage(Map<String, Object> rec) {
        Object err = rec.get(F_EX);
        if (!(err instanceof Throwable) || !Boolean.TRUE.equals(rec.get(F_HIDE_MESSAGE))) {
            return;
        }
        HiddenError entry = new HiddenError();
        Throwable t = (Throwable) err;
        for (int i = 0; t != null && i < MAX_CAUSES; i++) {
            hiddenErrors.put(t, entry);
            t = cause(t);
        }
    }

    private static Throwable cause(Throwable t) {
        try {
            return t.getCause();
        } catch (Throwable e) {
            return null; // the application's own getCause
        }
    }

    private void flushAsync(ServerRequest r, Object key) {
        if (!r.startFlush()) {
            return;
        }
        Tracer tracer = ctx.tracer();
        if (r.traced) {
            r.forEachAttr((name, value) -> tracer.asyncSpanAttr(key, name, value));
            if (r.status != null) {
                tracer.asyncSpanAttr(key, "http.response.status_code", r.status.toString());
            }
            if (r.route != null) {
                tracer.asyncSpanAttr(key, "http.route", r.route);
            }
            if (r.errorType != null) {
                tracer.asyncSpanAttr(key, "error.type", r.errorType);
                String msg = message(r.error);
                if (msg != null) {
                    tracer.asyncSpanAttr(key, "exception.message", msg);
                }
            }
        }
        tracer.asyncSpanEnd(key, r.error instanceof Throwable ? r.error : r.errorType);
    }

    // Servlet async (servlet containers)

    /**
     * ENTER processor of a servlet container's begin point, before {@link #servletRequest()} and
     * {@link #serverBegin}: handles a dispatch whose request key (record field {@code keyField}) is the key of an
     * open async request. A genuine redispatch ({@code redispatch} says so, or always when it is null: containers
     * whose keys are never reused) binds the thread to the request for the dispatch, resumes the request's
     * detached Span as a child Span of Trace Type {@code async} on this frame (when {@code resume}) and marks the
     * record, so {@link #serverBegin} begins nothing and {@link #serverEnd} unbinds, keeps the dispatch's
     * exception as the request's first error and drops the record. Otherwise the key belongs
     * to a stale request (a recycled request object whose terminal event was lost): it is ended first (outcome
     * {@code error}, {@code error.type} {@code _OTHER}) and the dispatch begins a new request. Sync requests pay
     * only for an empty-registry check.
     *
     * @param keyField   record field of the request key
     * @param redispatch true for a genuine redispatch of the open request (read only when the key is open); null:
     *                   every dispatch on an open key is one
     * @param resume     resume the detached Span here ({@code false}: the container resumes it elsewhere)
     */
    public SpyProcessor serverDispatch(final String keyField, final AsyncProbe redispatch, final boolean resume) {
        return serverDispatch(keyField, redispatch, resume ? rec -> true : null);
    }

    /**
     * As {@link #serverDispatch(String, AsyncProbe, boolean)}; a redispatch makes the {@code async} child Span only
     * when {@code resume} holds for the record (null: never), e.g. not for a container's error-page dispatch.
     */
    public SpyProcessor serverDispatch(final String keyField, final AsyncProbe redispatch, final AsyncProbe resume) {
        return rec -> {
            try {
                Object key = rec.get(keyField);
                ServerRequest r = registry.get(key);
                if (r != null && r.lingering && r.isClaimed()) {
                    if (redispatch == null || probe(redispatch, rec)) {
                        // a redispatch of an ended stream request (Decision 14): begins nothing, binds nothing
                        rec.put(F_REDISPATCH, r);
                    } else {
                        // a recycled key: a new request
                        registry.remove(r);
                    }
                    return rec;
                }
                if (r == null || r.isClaimed()) {
                    return rec;
                }
                if (redispatch != null && !probe(redispatch, rec)) {
                    r.attr(ASYNC_OUTCOME, "error");
                    endServer(key, null, "_OTHER");
                    return rec;
                }
                boundServer.set(r);
                rec.put(F_REDISPATCH, r);
                if (resume != null && trace && !r.errorPending && probe(resume, rec)) {
                    ctx.tracer().resumeContext(key, TraceTypes.ASYNC);
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * RETURN and ERROR processor of a servlet container's begin point, after {@code STATUS} (and {@code EX}): for the
     * first dispatch of a request whose container says {@code started} (async started), the request stays pending
     * under the key in {@code keyField} ({@link #serverAsync}) and the dispatch's server Span is detached under that
     * key (it ends at the terminal event, {@link #serverAsyncEnd}). When {@code started} no longer holds afterwards
     * (the terminal event raced the registration), the request is ended here. A request registered under the key
     * already ({@link #serverAsyncStart}) is only detached: its terminal event is still to come, and its next dispatch
     * may already run on another thread.
     */
    public SpyProcessor serverReturn(final String keyField, final AsyncProbe started) {
        return serverReturn(keyField, started, false);
    }

    /**
     * As {@link #serverReturn(String, AsyncProbe)}; with {@code pendingOnError} a first dispatch that ends with an
     * exception ({@code EX}) also stays pending, for containers that answer it with an error dispatch of their own
     * and report its end at their terminal hook (Jetty 9 to 11): the error dispatch is then a redispatch without a
     * Span of its own, and the request ends at the terminal hook with the final status and no
     * {@value #ASYNC_OUTCOME}.
     */
    public SpyProcessor serverReturn(final String keyField, final AsyncProbe started, final boolean pendingOnError) {
        return serverReturn(keyField, started, pendingOnError ? rec -> rec.get(F_EX) != null : null);
    }

    /**
     * As {@link #serverReturn(String, AsyncProbe)}; a first dispatch that is not async also stays pending, as for
     * {@link #serverReturn(String, AsyncProbe, boolean)}, when {@code pendingOnError} holds (null: never). The probe
     * says that the container will run an error dispatch of its own afterwards: the dispatch ended with an exception,
     * or Jetty 9 to 11 has {@code sendError} flagged on the request's channel state.
     */
    public SpyProcessor serverReturn(final String keyField, final AsyncProbe started,
                                     final AsyncProbe pendingOnError) {
        final SpyProcessor detach = trace ? ctx.tracer().asyncDetach(keyField) : null;
        return rec -> {
            try {
                Object o = rec.get(F_SERVER_STATE);
                if (!(o instanceof ServerRequest)) {
                    return rec;
                }
                ServerRequest r = (ServerRequest) o;
                if (r.isClaimed()) {
                    return rec;
                }
                Object key = rec.get(keyField);
                if (r.pending) {
                    // registered when async started (serverAsyncStart): only the detach is left; the terminal
                    // event comes, since nothing could complete the request before the registration
                    if (key != null && key == r.asyncKey()) {
                        firstError(r, rec.get(F_EX));
                        detachServerSpan(detach, rec, r, key);
                    }
                    return rec;
                }
                boolean async = probe(started, rec);
                Object ex = rec.get(F_EX);
                if (!async && (pendingOnError == null || !probe(pendingOnError, rec))) {
                    return rec;
                }
                if (key == null || !freeLingering(key) || !registry.put(key, r)) {
                    return rec;
                }
                r.asyncKey(key);
                r.containerAsync = true;
                r.errorPending = !async;
                firstError(r, ex);
                r.pending = true;
                detachServerSpan(detach, rec, r, key);
                if (async && !probe(started, rec)) {
                    endServer(key, rec.get(F_STATUS), ex);
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /** Detaches the dispatch's server Span under {@code key}; a stream attached already keeps it for longer. */
    private void detachServerSpan(SpyProcessor detach, Map<String, Object> rec, ServerRequest r, Object key) {
        if (detach != null && r.traced) {
            detach.process(rec);
            if (r.stream != null) {
                extendStreamSpan(r, key);
            }
        }
    }

    /**
     * Processor of a container's "async started" hook, on the request thread (containers that can run the next
     * dispatch or the completion of a request on another thread before its first dispatch returns: Undertow,
     * Jetty 12): registers the thread's request under the key in {@code keyField}, so it is pending from now on;
     * the first dispatch's {@link #serverReturn} then only detaches its Span. Nothing without a bound request.
     */
    public SpyProcessor serverAsyncStart(final String keyField) {
        return rec -> {
            try {
                serverAsync(rec.get(keyField));
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * Terminal event of a servlet async request, from the container's terminal hook on any thread: sets
     * {@value #ASYNC_OUTCOME} ({@code timeout} when the timeout marker fired, {@code abort} for an
     * {@code IOException}, {@code error} for any other error, else {@code complete}) and ends the request under the
     * key in {@code keyField} ({@link #endServer}) with the status in {@code statusField} and the error in
     * {@code errorField} (each may be null). Nothing for a key without an open request (a sync request).
     */
    public SpyProcessor serverAsyncEnd(final String keyField, final String statusField, final String errorField) {
        return rec -> {
            try {
                Object key = rec.get(keyField);
                ServerRequest r = registry.get(key);
                if (r != null && r.lingering && r.isClaimed()) {
                    registry.remove(r);
                    return rec;
                }
                if (r == null || r.isClaimed()) {
                    return rec;
                }
                Object err = errorField != null ? rec.get(errorField) : null;
                if (err != null && r.error == null) {
                    r.error = err;
                }
                Object e = r.error;
                boolean abort = e instanceof java.io.IOException || r.aborted && e == null;
                String outcome = r.timedOut ? "timeout" : abort ? "abort" : e != null ? "error" : "complete";
                if (e == null && (r.timedOut || r.aborted)) {
                    r.error = r.timedOut ? "timeout" : "_OTHER";
                }
                if (!r.errorPending) {
                    r.attr(ASYNC_OUTCOME, outcome);
                }
                endServer(key, statusField != null ? rec.get(statusField) : null, null);
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /** Timeout marker of a servlet async request: the container's timeout fired for the key in {@code keyField}. */
    public SpyProcessor serverAsyncTimeout(final String keyField) {
        return rec -> {
            ServerRequest r = registry.get(rec.get(keyField));
            if (r != null && !r.isClaimed()) {
                r.timedOut = true;
            }
            return rec;
        };
    }

    /**
     * Abort marker of a servlet async request whose container reports a client that went away only as a closed
     * connection: when {@code closed} holds, the request under the key in {@code keyField} ends with outcome
     * {@code abort} (and {@code error.type} {@code _OTHER} unless it has an error). Runs before
     * {@link #serverAsyncEnd} in the same chain.
     */
    public SpyProcessor serverAsyncAbort(final String keyField, final AsyncProbe closed) {
        return rec -> {
            ServerRequest r = registry.get(rec.get(keyField));
            if (r != null && !r.isClaimed() && probe(closed, rec)) {
                r.aborted = true;
            }
            return rec;
        };
    }

    /**
     * Error marker of a servlet async request: the error in {@code errorField} becomes the error of the request under
     * the key in {@code keyField}, unless it has one already (the first error is kept).
     */
    public SpyProcessor serverAsyncError(final String keyField, final String errorField) {
        return rec -> {
            firstError(registry.get(rec.get(keyField)), rec.get(errorField));
            return rec;
        };
    }

    /** Sets the request's error unless it has one already or has ended. */
    private static void firstError(ServerRequest r, Object err) {
        if (r != null && err != null && r.error == null && !r.isClaimed()) {
            r.error = err;
        }
    }

    private static boolean probe(AsyncProbe p, Map<String, Object> rec) {
        try {
            return p.test(rec);
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Client requests

    /**
     * Last ENTER processor of an outer client begin point (definition with {@code .guard(CLIENT_GUARD)}): opens the
     * thread's client slot and, with {@code http.trace}, begins the {@code http} client Span ({@code METHOD},
     * {@code URL}) and injects the trace context into the carrier in {@code carrierField}. A {@code null}
     * {@code carrierField} (the method holds no request headers) makes every wire call of the request inject. Without
     * {@code URL} the request takes method and URL from its first wire call (or claimed key) that has one. Inside a
     * wire client's request the call is inner: no Span, header or metric.
     */
    public SpyProcessor clientBegin(final String carrierField, final CarrierAccess access) {
        final ClientOpen open = new ClientOpen(carrierField, access, false);
        return rec -> {
            ClientSlot s = clientSlot.get();
            if (s != null && (s.wire || s.covering)) {
                return rec;
            }
            open.open(rec);
            return rec;
        };
    }

    /**
     * First ON_SUBMIT processor of an outer client begin point: ends the request it opened. A record that opened none
     * only has its message hidden ({@link #F_HIDE_MESSAGE}).
     */
    public SpyProcessor clientEnd() {
        return rec -> {
            hideMessage(rec);
            Object o = rec.get(F_CLIENT_SLOT);
            if (o instanceof ClientSlot) {
                endClient((ClientSlot) o, rec);
            }
            return rec;
        };
    }

    /**
     * ENTER of a method running a client's interceptor chain inside an outer client request: what the interceptors
     * send themselves (a token request) goes to a detached slot, so it is no attempt of that request and reports no
     * status to it. Undone by {@link #slotRestore}.
     */
    SpyProcessor interceptorsBegin() {
        return rec -> {
            ClientSlot s = clientSlot.get();
            if (s != null && !s.wire) {
                switchSlot(rec, s, ClientSlot.detached(s));
            }
            return rec;
        };
    }

    /**
     * ENTER of the end of the chain, which sends the application's own request: the thread gets that request's slot
     * back. Nothing outside a chain. Undone by {@link #slotRestore}.
     */
    SpyProcessor chainEndBegin() {
        return rec -> {
            ClientSlot s = clientSlot.get();
            if (s != null && s.outer != null) {
                switchSlot(rec, s, s.outer);
            }
            return rec;
        };
    }

    /** ON_SUBMIT of both: the slot from before; a detached one that is left for good ends. */
    SpyProcessor slotRestore() {
        return rec -> {
            Object previous = rec.get(F_CLIENT_PREVIOUS);
            if (previous instanceof ClientSlot) {
                ClientSlot s = clientSlot.get();
                if (s != null && s.outer == previous) {
                    s.end();
                }
                clientSlot.set((ClientSlot) previous);
            }
            return rec;
        };
    }

    /**
     * Last ENTER processor of a method whose outgoing requests are part of a client Span that another Module makes
     * (a database client over HTTP): until {@link #uncoverClient}, client begin points on this thread open no Span,
     * write no header, record no metric and claim no key, whatever request the thread had open. Unlike
     * {@link #CLIENT_GUARD} it also holds for the keyed begin points, which carry no guard.
     */
    public SpyProcessor coverClient() {
        return rec -> {
            ClientSlot previous = clientSlot.get();
            if (previous != null) {
                rec.put(F_COVER_PREVIOUS, previous);
            }
            rec.put(F_COVERED, Boolean.TRUE);
            clientSlot.set(ClientSlot.covering());
            return rec;
        };
    }

    /** First ON_SUBMIT processor of a covering method: the thread's slot from before, also none. */
    public SpyProcessor uncoverClient() {
        return rec -> {
            if (rec.remove(F_COVERED) != null) {
                Object previous = rec.get(F_COVER_PREVIOUS);
                if (previous instanceof ClientSlot) {
                    clientSlot.set((ClientSlot) previous);
                } else {
                    clientSlot.remove();
                }
            }
            return rec;
        };
    }

    private void switchSlot(Map<String, Object> rec, ClientSlot from, ClientSlot to) {
        rec.put(F_CLIENT_PREVIOUS, from);
        clientSlot.set(to);
    }

    /**
     * Last ENTER processor of a wire client (definition with {@code .guard(WIRE_GUARD)}): inside an outer client
     * request it counts one attempt and is inner (no Span); it injects into its own carrier only when the outer begin
     * point holds no headers. Without an outer request it acts as {@link #clientBegin}, owning the request.
     */
    public SpyProcessor wireBegin(final String carrierField, final CarrierAccess access) {
        return wireBegin(carrierField, access, false);
    }

    /**
     * {@link #wireBegin(String, CarrierAccess)}; {@code deferred} is for a wire client whose request carrier cannot
     * be written (an immutable request): the headers are written later, per attempt and on any thread, into carriers
     * made from it, by {@link #injectClaimed} on a key claimed to this request. Owning the request, it only reads the
     * carrier: a trace context the application set becomes a link of the client Span and nothing is injected;
     * otherwise the client Span's context is made once and kept for {@code injectClaimed}. Inner, it writes nothing.
     */
    public SpyProcessor wireBegin(final String carrierField, final CarrierAccess access, final boolean deferred) {
        return wireBegin(carrierField, access, deferred, true);
    }

    /**
     * {@link #wireBegin(String, CarrierAccess, boolean)}; with {@code countAttempt} false the call itself is no
     * attempt: owning the request, it starts at none, and inner, it adds none. For a client whose attempts are counted
     * by {@link #clientAttempt} on a key claimed to the request (one call, many hops).
     */
    public SpyProcessor wireBegin(final String carrierField, final CarrierAccess access, final boolean deferred,
                                  final boolean countAttempt) {
        final ClientOpen open = new ClientOpen(carrierField, access, true, deferred, countAttempt);
        final SpyProcessor linkApp = !deferred && carrierField != null && access != null
            ? ctx.tracer().linkFrom(carrierField, access) : null;
        return rec -> {
            ClientSlot s = clientSlot.get();
            if (s != null && !s.wire) {
                if (countAttempt) {
                    s.addAttempt();
                }
                rec.put(F_WIRE_INNER, s);
                adoptUrl(s, rec);
                if (linkApp != null && s.ctxHeaders != null) {
                    injectAtWire(rec, carrierField, access, linkApp, s.ctxHeaders);
                }
                return rec;
            }
            open.open(rec);
            return rec;
        };
    }

    /**
     * First ON_SUBMIT processor of a wire client: an inner one reports {@code STATUS} to the outer request (and its
     * Span); the owner ends the request as {@link #clientEnd} does.
     */
    public SpyProcessor wireEnd() {
        return rec -> {
            hideMessage(rec);
            Object o = rec.get(F_CLIENT_SLOT);
            if (o instanceof ClientSlot) {
                endClient((ClientSlot) o, rec);
                return rec;
            }
            o = rec.get(F_WIRE_INNER);
            Object status = rec.get(F_STATUS);
            if (o instanceof ClientSlot && status != null) {
                ClientSlot s = (ClientSlot) o;
                s.wireStatus = status;
                if (s.traced) {
                    ctx.tracer().newAttr("http.response.status_code", status.toString());
                }
            }
            return rec;
        };
    }

    /**
     * Writes the client Span's context into a wire carrier, every attempt the same; a carrier holding a trace context
     * already is left as it is. Set by the application, its context becomes a link of the client Span
     * ({@code linkApp}, the tracer's {@code linkFrom}); this request's own (the copy a retry or a redirect sends) does
     * not.
     */
    private static void injectAtWire(Map<String, Object> rec, String carrierField, CarrierAccess access,
                                     SpyProcessor linkApp, Map<String, String> ctxHeaders) {
        Object carrier = rec.get(carrierField);
        if (carrier == null || ctxHeaders.isEmpty()) {
            return;
        }
        if (hasContext(access, carrier)) {
            if (!hasOwnContext(access, carrier, ctxHeaders)) {
                linkApp.process(rec);
            }
            return;
        }
        writeCtx(access, carrier, ctxHeaders);
    }

    /** @return true when the trace context headers of the carrier are the ones in {@code ctxHeaders} */
    private static boolean hasOwnContext(CarrierAccess access, Object carrier, Map<String, String> ctxHeaders) {
        for (String h : CTX_PRESENT) {
            String v = getHeader(access, carrier, h);
            if (v != null && !v.equals(captured(ctxHeaders, h))) {
                return false;
            }
        }
        return true;
    }

    private static String captured(Map<String, String> ctxHeaders, String name) {
        for (Map.Entry<String, String> e : ctxHeaders.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) {
                return e.getValue();
            }
        }
        return null;
    }

    /** Gives an outer request without a URL the {@code METHOD} and {@code URL} of a wire call's record, once. */
    private static void adoptUrl(ClientSlot s, Map<String, Object> rec) {
        Object url = rec.get(F_URL);
        if (url == null || !s.wantsUrl()) {
            return;
        }
        Object m = rec.get(F_METHOD);
        ClientUrl u = ClientUrl.of(url);
        if (s.adoptUrl(m != null ? m.toString() : null, u.host()) && s.traced) {
            if (s.method() != null) {
                s.setAttr("http.request.method", s.method());
            }
            u.attrs(s::setAttr);
        }
    }

    /**
     * @return {@code urlFields} (it puts {@code METHOD} and {@code URL}, for {@link #wireBegin}), run only when they are
     *         used: not for an attempt of an outer request that has its URL
     */
    public SpyProcessor whenUrlWanted(final SpyProcessor urlFields) {
        return rec -> {
            ClientSlot s = clientSlot.get();
            return s != null && !s.wire && !s.wantsUrl() ? rec : urlFields.process(rec);
        };
    }

    /** @return true when the carrier holds a trace context (one the application set) */
    private static boolean hasContext(CarrierAccess access, Object carrier) {
        for (String h : CTX_PRESENT) {
            if (getHeader(access, carrier, h) != null) {
                return true;
            }
        }
        return false;
    }

    /** Writes captured context headers into a carrier, never over a header the application set. */
    private static void writeCtx(CarrierAccess access, Object carrier, Map<String, String> ctxHeaders) {
        try {
            for (Map.Entry<String, String> e : ctxHeaders.entrySet()) {
                if (access.get(carrier, e.getKey()) == null) {
                    access.set(carrier, e.getKey(), e.getValue());
                }
            }
        } catch (RuntimeException e) {
            // read-only or sent carrier: skipped
        }
    }

    /** @return true while the calling thread has an open client request, or is covered ({@link #coverClient}) */
    public boolean clientActive() {
        return clientSlot.get() != null;
    }

    // Keyed client requests and claimed keys

    /**
     * Claims a wire client's per-request object (a connection, an exchange) for the calling thread's open client
     * request: a later begin on the key opens nothing, also on another thread or after that request ended, and the
     * key's status and resends go to that request while it is open. Claims are weak, bounded by
     * {@code tracer.async.max} and expire after {@code tracer.async.timeout}. Exception, under overload: a full registry
     * drops the keys of requests that ended more than 1 s ago, and a begin on such a key opens a new request.
     *
     * @return true when the key is now claimed for the thread's request; false without an open request, for a null
     * key, a key claimed or open already, or a full registry
     */
    public boolean claimClientRequest(Object key) {
        ClientSlot s = clientSlot.get();
        return s != null && key != null && !s.covering && !s.isEnded() && clients.put(key, s);
    }

    /** @return processor form of {@link #claimClientRequest} for the key in {@code keyField} */
    public SpyProcessor claimClient(final String keyField) {
        return rec -> {
            claimClientRequest(rec.get(keyField));
            return rec;
        };
    }

    /** @return true when the key is claimed for a client request (not a keyed request of its own) */
    public boolean clientClaimed(Object key) {
        ClientSlot s = key != null ? clients.get(key) : null;
        return s != null && !s.owns(key);
    }

    /**
     * Last ENTER processor of a keyed client begin point ({@code F_METHOD}, {@code F_URL} set before it), for a
     * client whose request ends on another thread or in a later call. A key claimed or open already gives nothing.
     * Inside an open client request it claims the key (see {@link #claimClientRequest}) and writes the headers that
     * request captured for its wire calls into the carrier, if any (never over a context the carrier holds); they do
     * not depend on the key, so they are written also when a full registry refuses the claim.
     * Otherwise it opens a keyed request: with {@code http.trace}, an {@code http} Async Span under the key with the
     * client attributes, and the trace context injected into the carrier in {@code carrierField} (null: none). It
     * ends at {@link #asyncClientEnd}, once. A keyed request begun in a registry full of open or just-ended (1 s)
     * requests is not recorded and counts in {@code AsyncOverflow}; a refused claim does not count (the open request
     * keeps its Span, and takes method and URL from this call if it has none).
     */
    public SpyProcessor asyncClientBegin(final String keyField, final String carrierField, final CarrierAccess access) {
        return rec -> {
            Object key = rec.get(keyField);
            if (key == null || clients.get(key) != null) {
                return rec;
            }
            Object carrier = carrierField != null ? rec.get(carrierField) : null;
            ClientSlot s = clientSlot.get();
            if (s != null && s.covering) {
                return rec;
            }
            if (s != null) {
                adoptUrl(s, rec); // needs no place in the registry, so before the claim: a full one refuses that
                if (claimClientRequest(key)) {
                    s.addClaim();
                } else if (s.isEnded() || clients.get(key) != null) {
                    return rec;
                }
                Map<String, String> captured = s.ctxHeaders;
                if (carrier != null && captured != null && !hasContext(access, carrier)) {
                    writeCtx(access, carrier, captured);
                }
                return rec;
            }
            Object m = rec.get(F_METHOD);
            String method = m != null ? m.toString() : null;
            ClientUrl url = ClientUrl.of(rec.get(F_URL));
            ClientSlot k = new ClientSlot(System.nanoTime(), method, url.host(), false, false, trace, key);
            if (!clients.put(key, k)) {
                countRefused(clients, key);
                return rec;
            }
            if (!trace) {
                return rec;
            }
            final Tracer tracer = ctx.tracer();
            tracer.asyncSpanBegin(TraceTypes.HTTP, key);
            for (Map.Entry<String, String> e : ctx.agentAttrs().entrySet()) {
                tracer.asyncSpanAttr(key, e.getKey(), e.getValue());
            }
            if (method != null) {
                tracer.asyncSpanAttr(key, "http.request.method", method);
            }
            url.attrs((n, v) -> tracer.asyncSpanAttr(key, n, v));
            if (dtrace && carrier != null) {
                tracer.asyncSpanInject(key, Tracer.DFK_CLIENT, carrier, access);
            } else {
                tracer.asyncSpanAttr(key, "span.kind", "CLIENT");
            }
            return rec;
        };
    }

    /**
     * Counts one {@code AsyncOverflow} for a request lost because {@code requests} refused its key; nothing when the
     * key is known (registered by another thread in between), as that loses no request.
     */
    private static void countRefused(RequestRegistry<?> requests, Object key) {
        if (requests.get(key) == null) {
            MetricsModule.countAsyncOverflow();
        }
    }

    /** @return the request of the key in {@code keyField} (keyed or claimed), or of the thread for a null field */
    private ClientSlot target(Map<String, Object> rec, String keyField) {
        if (keyField == null) {
            return clientSlot.get();
        }
        Object key = rec.get(keyField);
        return key != null ? clients.get(key) : null;
    }

    /**
     * @return reports the status in {@code statusField} to the request of the key in {@code keyField} (keyed or
     *         claimed; a null {@code keyField} means the thread's request); an ended request ignores it
     */
    public SpyProcessor clientStatus(final String keyField, final String statusField) {
        return rec -> {
            ClientSlot s = target(rec, keyField);
            Object st = rec.get(statusField);
            if (s != null && st != null && !s.isEnded()) {
                s.wireStatus = st;
            }
            return rec;
        };
    }

    /**
     * @return reports resends (a {@code Number} in {@code countField}) to the request of the key in {@code keyField}
     *         as {@link #clientStatus} does: added to the earlier ones, or replacing them when {@code replace}
     */
    public SpyProcessor clientResends(final String keyField, final String countField, final boolean replace) {
        return rec -> {
            ClientSlot s = target(rec, keyField);
            Object n = rec.get(countField);
            if (s != null && n instanceof Number && !s.isEnded()) {
                if (replace) {
                    s.setResends(((Number) n).intValue());
                } else {
                    s.addResends(((Number) n).intValue());
                }
            }
            return rec;
        };
    }

    /**
     * @return sets attribute {@code attrName} from {@code srcField} on the client Span of the key in
     *         {@code keyField} (a keyed request's Async Span; a null field: the thread's request, whose Span gets it
     *         at its end when a wire call under an outer begin point reports it), with {@code http.trace}; nothing
     *         for a key claimed to a request of another thread, or an ended request
     */
    public SpyProcessor clientAttr(final String keyField, final String attrName, final String srcField) {
        return rec -> {
            ClientSlot s = target(rec, keyField);
            Object v = rec.get(srcField);
            if (s == null || v == null || !s.traced || s.isEnded()) {
                return rec;
            }
            Object key = keyField != null ? rec.get(keyField) : null;
            if (s.owns(key)) {
                ctx.tracer().asyncSpanAttr(key, attrName, v);
            } else if (s == clientSlot.get()) {
                if (s.wire) {
                    ctx.tracer().newAttr(attrName, v);
                } else {
                    // a wire call under an outer begin point runs in a frame of its own: the Span gets it at its end
                    s.setAttr(attrName, v);
                }
            }
            return rec;
        };
    }

    /**
     * @return counts one attempt (one more hop on the wire) of the request of the key in {@code keyField} (keyed or
     *         claimed; a null {@code keyField} means the thread's request); {@code http.request.resend_count} is
     *         the attempts less one, plus the resends reported. An ended request ignores it.
     */
    public SpyProcessor clientAttempt(final String keyField) {
        return rec -> {
            ClientSlot s = target(rec, keyField);
            if (s != null && !s.isEnded()) {
                s.addAttempt();
            }
            return rec;
        };
    }

    /**
     * @return filter for the end points of a client whose futures are many (pool leases, the request's own): passes
     *         the record when the key in {@code keyField} belongs to a client request that has not ended (keyed
     *         or claimed), drops it otherwise, so the processors after it run for those futures only
     */
    public SpyProcessor clientKey(final String keyField) {
        return rec -> {
            Object key = rec.get(keyField);
            ClientSlot s = key != null ? clients.get(key) : null;
            return s != null && !s.isEnded() ? rec : null;
        };
    }

    /** @return marks the keyed request of the key in {@code keyField}: its next {@link #clientResponse} ends it */
    public SpyProcessor clientLastResponse(final String keyField) {
        return rec -> {
            Object key = rec.get(keyField);
            ClientSlot s = key != null ? clients.get(key) : null;
            if (s != null && s.owns(key)) {
                s.lastResponse = true;
            }
            return rec;
        };
    }

    /**
     * @return a response of the request of the key in {@code keyField}: {@link #clientStatus} with
     *         {@code statusField}, then, for a keyed request marked by {@link #clientLastResponse}, its end
     *         ({@link #asyncClientEnd})
     */
    public SpyProcessor clientResponse(final String keyField, final String statusField) {
        final SpyProcessor status = clientStatus(keyField, statusField);
        return rec -> {
            status.process(rec);
            Object key = rec.get(keyField);
            ClientSlot s = key != null ? clients.get(key) : null;
            if (s != null && s.owns(key) && s.lastResponse) {
                endKeyed(s, key, rec.get(statusField), null);
            }
            return rec;
        };
    }

    /**
     * The end of a keyed request, once (later ends change nothing; the key stays known, so a later begin on it opens
     * nothing, unless the registry was full more than 1 s after the end and dropped it): status ({@code statusField},
     * else the last one reported), {@code http.request.resend_count}, the error rule of the client begin points
     * ({@code errorField}: an exception; else a status of 400 or more is the {@code error.type}), the end of the Async
     * Span and one {@code http.client.request.duration} from its begin (also with {@code http.trace} off). On a claimed
     * key it only reports the status. Null fields are allowed.
     */
    public SpyProcessor asyncClientEnd(final String keyField, final String statusField, final String errorField) {
        return rec -> {
            Object key = rec.get(keyField);
            ClientSlot s = key != null ? clients.get(key) : null;
            if (s == null) {
                return rec;
            }
            Object st = statusField != null ? rec.get(statusField) : null;
            if (!s.owns(key)) {
                if (st != null && !s.isEnded()) {
                    s.wireStatus = st;
                }
                return rec;
            }
            endKeyed(s, key, st, errorField != null ? rec.get(errorField) : null);
            return rec;
        };
    }

    private void endKeyed(ClientSlot s, Object key, Object status, Object ex) {
        if (!s.end()) {
            return;
        }
        if (status == null) {
            status = s.wireStatus;
        }
        String st = status != null ? status.toString() : null;
        String errorType = ex instanceof Throwable ? ex.getClass().getName()
            : statusCode(st) >= 400 ? st : null;
        if (s.traced) {
            Tracer tracer = ctx.tracer();
            if (st != null) {
                tracer.asyncSpanAttr(key, "http.response.status_code", st);
            }
            int resends = s.resendCount();
            if (resends >= 1) {
                tracer.asyncSpanAttr(key, "http.request.resend_count", resends);
            }
            if (errorType != null) {
                tracer.asyncSpanAttr(key, "error.type", errorType);
                String msg = message(ex);
                if (msg != null) {
                    tracer.asyncSpanAttr(key, "exception.message", msg);
                }
            }
            tracer.asyncSpanEnd(key, ex instanceof Throwable ? ex : null);
        }
        if (clientDuration != null) {
            clientDuration.record(System.nanoTime() - s.start, errorType, normMethod(s.method()), s.address(), st);
        }
    }

    /**
     * Per attempt, on any thread: writes the trace context of the request of the key in {@code keyField} into the
     * carrier in {@code carrierField}. A keyed request injects its Async Span's context (never over a header the
     * application set; an application context becomes a link). A key claimed to a request that captured its
     * context ({@link #wireBegin(String, CarrierAccess, boolean)}, or an outer begin point without headers) gets
     * those headers unless the carrier holds a context. An unknown key stands for the calling thread's open request,
     * if any: a full registry may have refused the claim. That reaches only an attempt injected on the thread that
     * began the request, as the first one of the JDK client's {@code send()} is; its {@code sendAsync()} runs the
     * request filters on an executor thread, which finds no request there. Otherwise nothing.
     */
    public SpyProcessor injectClaimed(final String keyField, final String carrierField, final CarrierAccess access) {
        return rec -> {
            Object key = rec.get(keyField);
            Object carrier = rec.get(carrierField);
            if (key == null || carrier == null) {
                return rec;
            }
            ClientSlot s = clients.get(key);
            if (s == null) {
                s = clientSlot.get();
            }
            if (s == null || s.isEnded()) {
                return rec;
            }
            if (s.owns(key)) {
                if (trace && dtrace) {
                    ctx.tracer().asyncSpanInject(key, Tracer.DFK_CLIENT, carrier, access);
                }
            } else {
                Map<String, String> captured = s.ctxHeaders;
                if (captured != null && !hasContext(access, carrier)) {
                    writeCtx(access, carrier, captured);
                }
            }
            return rec;
        };
    }

    /**
     * @return {@link #injectClaimed}, except that a carrier holding a trace context already is left as it is: no
     *         write and no link (for a hop made from a request that was injected at the begin, whose context is the
     *         Span's own)
     */
    public SpyProcessor injectIfAbsent(final String keyField, final String carrierField, final CarrierAccess access) {
        final SpyProcessor inject = injectClaimed(keyField, carrierField, access);
        return rec -> {
            Object carrier = rec.get(carrierField);
            return carrier != null && hasContext(access, carrier) ? rec : inject.process(rec);
        };
    }

    /**
     * Registers {@code alias} (a library's per-attempt object, such as a connection's operations) under the request
     * of {@code key} (keyed or claimed) while it is open, so the keyed processors reach it through
     * {@link #clientOwner}. Weak and by identity like the keys, bounded by {@code tracer.async.max}, gone with the
     * request; a collected alias leaves the request open.
     *
     * @return true when the alias now names the request; false for a null, unknown or ended key, a null alias, an
     * alias held by another request, or a full registry
     */
    public boolean clientAlias(Object key, Object alias) {
        ClientSlot s = key != null && alias != null ? clients.get(key) : null;
        return s != null && !s.isEnded() && clients.put(alias, s);
    }

    /**
     * @return the key to give the keyed processors for {@code alias} (registered by {@link #clientAlias}, or a key
     *         itself): the key of an open keyed request, {@code alias} itself for an open claimed request (a claimed
     *         key); null for an ended or unknown one
     */
    public Object clientOwner(Object alias) {
        ClientSlot s = alias != null ? clients.get(alias) : null;
        if (s == null || s.isEnded()) {
            return null;
        }
        Object key = s.key();
        return key != null ? key : alias;
    }

    /**
     * Sets an attribute of the Async Span of the keyed client request that {@code alias} (registered by
     * {@link #clientAlias}, or the key itself) names, with {@code http.trace}; nothing for a null value.
     *
     * @return true while that keyed request is open (also untraced); false for an unknown, claimed or ended one
     */
    public boolean setClientAttr(Object alias, String attrName, Object value) {
        ClientSlot s = alias != null ? clients.get(alias) : null;
        Object key = s != null && !s.isEnded() ? s.key() : null;
        if (key == null) {
            return false;
        }
        if (s.traced && value != null) {
            ctx.tracer().asyncSpanAttr(key, attrName, value);
        }
        return true;
    }

    /** @return the client key registry (for tests) */
    RequestRegistry<ClientSlot> clients() {
        return clients;
    }

    /** Opens client slots for one begin point: the processors it needs, made once. */
    private final class ClientOpen {
        private final boolean wire;
        private final boolean injectAtWire;
        /** Deferred wire begin: the context is captured for {@link #injectClaimed}, the carrier only read. */
        private final boolean deferred;
        /** Attempts a slot this opens starts with: 1 for a wire call that is an attempt itself, else 0. */
        private final int attempts;
        private final String carrierField;
        private final CarrierAccess access;
        private final SpyProcessor begin;
        private final SpyProcessor agentAttrs;
        private final SpyProcessor inject;
        private final SpyProcessor linkApp;

        ClientOpen(String carrierField, CarrierAccess access, boolean wire) {
            this(carrierField, access, wire, false, true);
        }

        ClientOpen(String carrierField, CarrierAccess access, boolean wire, boolean deferred, boolean countAttempt) {
            Tracer tracer = ctx.tracer();
            this.wire = wire;
            this.deferred = deferred;
            this.attempts = wire && countAttempt ? 1 : 0;
            this.carrierField = carrierField;
            this.access = access;
            this.injectAtWire = !wire && carrierField == null;
            this.begin = trace ? tracer.begin(TraceTypes.HTTP, traceTime) : null;
            this.agentAttrs = trace ? tracer.formatAttrs(ctx.agentAttrs()) : null;
            // Inject at wire: the context is made once, captured, and written into each wire carrier.
            this.inject = !trace || !dtrace ? null
                : injectAtWire || deferred ? tracer.injectContext(Tracer.DFK_CLIENT, F_CTX_CAPTURE, CAPTURE)
                : tracer.injectContext(Tracer.DFK_CLIENT, carrierField, access);
            this.linkApp = trace && deferred && carrierField != null && access != null
                ? tracer.linkFrom(carrierField, access) : null;
        }

        void open(Map<String, Object> rec) {
            Object m = rec.get(F_METHOD);
            String method = m != null ? m.toString() : null;
            Object src = rec.get(F_URL);
            ClientUrl url = ClientUrl.of(src);
            ClientSlot s = new ClientSlot(System.nanoTime(), method, url.host(), wire, injectAtWire, trace, null,
                attempts);
            if (!wire && src == null) {
                s.wantUrl();
            }
            clientSlot.set(s);
            rec.put(F_CLIENT_SLOT, s);
            if (trace) {
                Tracer tracer = ctx.tracer();
                begin.process(rec);
                agentAttrs.process(rec);
                newAttr(tracer, "http.request.method", method);
                url.attrs(tracer::newAttr);
                Object carrier = deferred && carrierField != null ? rec.get(carrierField) : null;
                if (inject != null && carrier != null && hasContext(access, carrier)) {
                    // the application's context: kept and linked; the Span still gets its child context (the
                    // capturing inject, whose headers are dropped), so it stays in the caller's trace
                    rec.remove(F_CTX_CAPTURE);
                    inject.process(rec);
                    linkApp.process(rec);
                } else if (inject != null) {
                    if (injectAtWire || deferred) {
                        Map<String, String> captured = new LinkedHashMap<String, String>();
                        rec.put(F_CTX_CAPTURE, captured);
                        inject.process(rec);
                        rec.remove(F_CTX_CAPTURE);
                        s.ctxHeaders = captured;
                    } else {
                        inject.process(rec);
                    }
                } else {
                    tracer.newAttr("span.kind", "CLIENT");
                }
            }
        }
    }

    /**
     * Clears the thread's slot when it is {@code s}, or one detached from it whose {@link #slotRestore} did not run
     * (those end too).
     */
    private void leaveSlot(ClientSlot s) {
        ClientSlot current = clientSlot.get();
        for (ClientSlot c = current; c != null; c = c.outer) {
            if (c == s) {
                for (ClientSlot d = current; d != s; d = d.outer) {
                    d.end();
                }
                clientSlot.remove();
                return;
            }
        }
    }

    private void endClient(ClientSlot s, Map<String, Object> rec) {
        leaveSlot(s);
        s.end();
        Object status = rec.get(F_STATUS);
        if (status == null) {
            status = s.wireStatus;
        }
        String st = status != null ? status.toString() : null;
        Object ex = rec.get(F_EX);
        String errorType = ex instanceof Throwable ? ex.getClass().getName()
            : statusCode(st) >= 400 ? st : null;
        if (s.traced) {
            Tracer tracer = ctx.tracer();
            if (st != null) {
                tracer.newAttr("http.response.status_code", st);
            }
            for (Map.Entry<String, Object> e : s.attrs().entrySet()) {
                tracer.newAttr(e.getKey(), e.getValue());
            }
            int resends = s.resendCount();
            if (resends >= 1) {
                tracer.newAttr("http.request.resend_count", resends);
            }
            if (errorType != null) {
                tracer.newAttr("error.type", errorType);
                // the flag too: a full registry may have forgotten the mark again
                String msg = Boolean.TRUE.equals(rec.get(F_HIDE_MESSAGE)) ? null : message(ex);
                if (msg != null) {
                    tracer.newAttr("exception.message", msg);
                }
            }
            if (ex instanceof Throwable) {
                tracer.newFlags(Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK);
            }
        }
        // a call that may send no HTTP (F_HTTP_OPTIONAL: a model in the JVM, an answer from a cache) and saw no wire
        // call is no HTTP request; a failed one counts: HttpClient 5 connects before its attempt Probe, so a refused
        // connection shows no attempt. Any other request counts, also over an HTTP client the agent does not see.
        boolean noHttp = Boolean.TRUE.equals(rec.get(F_HTTP_OPTIONAL)) && s.withoutWire()
            && !(ex instanceof Throwable);
        if (clientDuration != null && !noHttp) {
            clientDuration.record(System.nanoTime() - s.start, errorType, normMethod(s.method()), s.address(), st);
        }
    }

    private static int statusCode(String status) {
        if (status == null) {
            return -1;
        }
        try {
            return Integer.parseInt(status.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // URLs

    /**
     * @return {@code url.full} of a client URL ({@code String}, {@code URI}, {@code URL}): without userinfo, query
     *         and fragment; null for null
     */
    public static String fullUrl(Object url) {
        if (url == null) {
            return null;
        }
        String s = url.toString();
        int q = s.indexOf('?');
        int f = s.indexOf('#');
        int cut = q < 0 ? f : f < 0 ? q : Math.min(q, f);
        if (cut >= 0) {
            s = s.substring(0, cut);
        }
        int sch = s.indexOf("://");
        if (sch >= 0) {
            int hostStart = sch + 3;
            int slash = s.indexOf('/', hostStart);
            int end = slash < 0 ? s.length() : slash;
            int at = s.lastIndexOf('@', end - 1);
            if (at >= hostStart) {
                s = s.substring(0, hostStart) + s.substring(at + 1);
            }
        }
        return s;
    }

    /** @return the host of a client URL, or null */
    static String host(Object url) {
        return ClientUrl.of(url).host();
    }

    /**
     * @return sets {@code url.full} ({@link #fullUrl}), {@code server.address} and {@code server.port} (the default
     *         of the scheme when the URL has none) from the URL in record field {@code srcField}
     */
    public SpyProcessor urlAttrs(final String srcField) {
        return rec -> {
            ClientUrl.of(rec.get(srcField)).attrs(ctx.tracer()::newAttr);
            return rec;
        };
    }

    // Labels

    /**
     * @return puts {@code dst} (even when the source is null, then as null: the label is absent): the method in
     *         {@code src} when it is one of GET, HEAD, POST, PUT, DELETE, CONNECT, OPTIONS, TRACE or PATCH
     *         (case-sensitive, as OpenTelemetry has it), else {@code _OTHER}, as a metric label
     */
    public static SpyProcessor methodLabel(final String src, final String dst) {
        return rec -> {
            Object m = rec.get(src);
            rec.put(dst, normMethod(m != null ? m.toString() : null));
            return rec;
        };
    }

    /** @return the method label of {@link #methodLabel} for a method; null for null */
    public static String normMethod(String method) {
        return method == null ? null : KNOWN_METHODS.contains(method) ? method : "_OTHER";
    }

    /** @return 443 for {@code https}, 80 for {@code http} (case-insensitive), else null: the {@code server.port} default */
    public static Integer defaultPort(String scheme) {
        return "https".equalsIgnoreCase(scheme) ? Integer.valueOf(443)
            : "http".equalsIgnoreCase(scheme) ? Integer.valueOf(80) : null;
    }

    // Copies

    /**
     * @param shape where a container keeps its request parameters
     * @return {@code shape} with the {@code http.params.*} prefix and filters, {@code http.param.maxlen}, and the
     *         query string in record field {@code PARAMS}
     */
    public AttrCopy paramCopy(AttrCopy shape) {
        return shape.prefix(paramPrefix).include(paramIncludes).exclude(paramExcludes).maxLen(paramMaxLen)
            .first().query("PARAMS");
    }

    /**
     * @param shape where a container keeps its cookies
     * @param in    true for request cookies, false for response cookies
     * @return {@code shape} with the {@code http.cookies.*} prefix and filters and {@code http.cookie.maxlen}
     */
    public AttrCopy cookieCopy(AttrCopy shape, boolean in) {
        return shape.prefix(in ? cookieInPrefix : cookieOutPrefix).include(cookieIncludes).exclude(cookieExcludes)
            .maxLen(cookieMaxLen).first();
    }

    /**
     * @param shape where a container keeps its headers
     * @param in    true for request headers (context headers also go into the record), false for response headers
     * @return {@code shape} with the {@code http.headers.*} prefix, the names of {@code http.headers.include}
     *         (case-insensitive) without the never-captured ones, and maxlen; the first value of each header under
     *         {@code <prefix><name>}, the name in lower case. Use it only when {@link #headers()} is on: an empty
     *         include list copies every header.
     */
    public AttrCopy headerCopy(AttrCopy shape, boolean in) {
        AttrCopy c = shape.prefix(in ? headerInPrefix : headerOutPrefix).include(headerIncludes)
            .exclude(NEVER_HEADERS).ignoreCase().lowerCase().maxLen(headerMaxLen).first();
        return in ? c.ctxHeaders() : c;
    }

    /**
     * Header capture by name: for each name of {@code http.headers.include} (without the never-captured ones and
     * regular expressions), {@code access.get} on the carrier in {@code carrierField} gives
     * {@code http.request.header.<name>} or {@code http.response.header.<name>}. Never iterates the carrier.
     *
     * @return the processor; null when header capture is off
     */
    public SpyProcessor headerAttrs(final String carrierField, final CarrierAccess access, boolean request) {
        if (!headers) {
            return null;
        }
        final String prefix = request ? headerInPrefix : headerOutPrefix;
        return rec -> {
            Object carrier = rec.get(carrierField);
            if (carrier != null) {
                Tracer tracer = ctx.tracer();
                for (String name : headerNames) {
                    String v = getHeader(access, carrier, name);
                    if (v != null) {
                        tracer.newAttr(prefix + name,
                            headerMaxLen > 0 && v.length() > headerMaxLen ? v.substring(0, headerMaxLen) : v);
                    }
                }
            }
            return rec;
        };
    }

    // Processors on servlet-style REQ / RESP

    /** @return copies the parameters of the servlet request {@code REQ} ({@code getParameterMap()}) */
    public SpyProcessor paramProcessor() {
        return ctx.tracer().copyAttrs(paramCopy(AttrCopy.map(F_REQ, "parameterMap")));
    }

    /** @return copies the cookies of the servlet request {@code REQ} and / or response {@code RESP} */
    public SpyProcessor cookiesProcessor(boolean in, boolean out) {
        Tracer tracer = ctx.tracer();
        return chain(
            in ? tracer.copyAttrs(cookieCopy(AttrCopy.pairs(F_REQ, "cookies"), true)) : null,
            out ? tracer.copyAttrs(cookieCopy(AttrCopy.pairs(F_RESP, "cookies"), false)) : null);
    }

    /**
     * @return copies the headers of the servlet request {@code REQ} and / or response {@code RESP}; for the response
     *         also sets record field {@code REDIRECT} from its {@code Location} header (see {@link #location}). Use
     *         it only when {@link #headers()} is on.
     */
    public SpyProcessor headersProcessor(boolean in, boolean out) {
        Tracer tracer = ctx.tracer();
        return chain(
            in ? tracer.copyAttrs(headerCopy(AttrCopy.named("headerNames", "getHeaders", F_REQ), true)) : null,
            out ? tracer.copyAttrs(headerCopy(AttrCopy.named("headerNames", "getHeaders", F_RESP), false)) : null,
            out ? redirect(ctx.dyn(), this) : null);
    }

    private static SpyProcessor redirect(final Dyn dyn, final HttpModule http) {
        return rec -> {
            Object resp = rec.get(F_RESP);
            http.location(rec, resp != null ? dyn.call(resp, "getHeader", "Location") : null);
            return rec;
        };
    }

    /**
     * Sets the record field {@code REDIRECT} that {@code http.redir.errors} matches, from the {@code Location} of
     * a response. Nothing for a null location. The Location attribute itself is written by {@link #headerCopy}
     * with the other response headers, only when listed in {@code http.headers.include}.
     */
    public void location(Map<String, Object> rec, Object location) {
        if (location != null) {
            rec.put("REDIRECT", location);
        }
    }

    private SpyProcessor chain(SpyProcessor... ps) {
        List<SpyProcessor> l = new ArrayList<SpyProcessor>();
        for (SpyProcessor p : ps) {
            if (p != null) {
                l.add(p);
            }
        }
        return l.size() == 1 ? l.get(0) : ctx.spy().subchain(l.toArray(new SpyProcessor[0]));
    }

    /** @return number of requests in progress (for tests and the gauge) */
    long activeRequests() {
        return activeRequests.sum();
    }

    /** @return the stream registry (for tests) */
    RequestRegistry<HttpStream> streams() {
        return streams;
    }

    /** @return the key registry (for tests) */
    RequestRegistry<ServerRequest> registry() {
        return registry;
    }
}
