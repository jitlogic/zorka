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

package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.http.HttpMessageView;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.http.HttpPoolGauges;
import com.jitlogic.zorka.instrument.http.NativeRequestView;
import com.jitlogic.zorka.instrument.http.SpringClientModule;

import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.CancellationException;

/**
 * Spring WebFlux's {@code WebClient} and Reactor Netty's {@code HttpClient} (Module {@code libs/webclient}, Probe
 * Group {@code http.client}): one {@code http} client Async Span per logical request, through {@link HttpModule}'s
 * keyed client requests, and the Reactor Netty pool gauges.
 *
 * <ul>
 *   <li>{@code WEBCLIENT_BEGIN}: entry of {@code ExchangeFunctions$DefaultExchangeFunction.exchange(ClientRequest)}
 *       (on the subscribing thread, once per subscription): an Async Span keyed by the {@code ClientRequest}; nothing
 *       inside an outer client request ({@link HttpModule#clientActive()}) or when the exchange function's connector is
 *       neither {@code ReactorClientHttpConnector} nor a subclass of it (by class names).</li>
 *   <li>{@code WEBCLIENT_WRITE}: exit of {@code BodyInserterRequest.writeTo} (once per attempt, before the commit):
 *       one attempt, the trace context into Spring's request headers, and the Reactor Netty operations
 *       ({@code getNativeRequest()}) an alias of the {@code ClientRequest}.</li>
 *   <li>{@code RN_BEGIN}: exit of the {@code HttpClientConnect$HttpClientHandler} constructor (Reactor Netty used
 *       directly; on the subscribing thread, once per subscription): an Async Span keyed by the handler, claimed by an
 *       outer client request when there is one; nothing when its {@code send} function is Spring's
 *       ({@code org.springframework.http.client.reactive.*}: WebClient), told by its class name.</li>
 *   <li>{@code RN_ATTEMPT}: exit of {@code HttpClientHandler.requestWithBody} (once per attempt, after the
 *       {@code send} function, before the headers go out): the operations an alias of the handler, one attempt, the
 *       trace context into {@code requestHeaders()}.</li>
 *   <li>{@code RN_RESPONSE}: exit of {@code HttpClientOperations.onInboundNext} with the final response head (not
 *       {@code 100 Continue}, a followed redirect or an authentication retry): status and protocol version, the
 *       end.</li>
 *   <li>{@code WEBCLIENT_ERROR}: entry of {@code DefaultExchangeFunction.wrapException} (the WebClient's final
 *       error); {@code RN_ERROR}: {@code HttpClientHandler.test} returning {@code false} (the direct client's final
 *       error; redirects and retried resets return {@code true}).</li>
 *   <li>{@code RN_CANCEL}: {@code HttpClientOperations.onInboundCancel} and {@code ChannelOperations.dispose} of the
 *       operations of an open request, not redirecting or retrying: the end with {@code error.type}
 *       {@code java.util.concurrent.CancellationException}.</li>
 *   <li>{@code RN_POOL}, {@code RN_POOL_ID}: return of {@code createPool} of {@code DefaultPooledConnectionProvider}
 *       and {@code Http2ConnectionProvider} (first argument {@code TransportConfig}, or the pool id): the pool's
 *       gauges, named {@code <provider name>:<host>:<port>}.</li>
 * </ul>
 *
 * <p>No {@code ExchangeFilterFunction}, customizer, Reactor operator or observation is added; application objects are
 * never wrapped or replaced. Every processor catches {@code RuntimeException}.</p>
 */
public class WebClientModule extends AgentModule {

    static final String CLIENT_PKG = "org.springframework.web.reactive.function.client.";
    static final String EXCHANGE_FN = CLIENT_PKG + "ExchangeFunctions$DefaultExchangeFunction";
    static final String CLIENT_REQUEST = CLIENT_PKG + "ClientRequest";
    static final String BODY_REQUEST = CLIENT_PKG + "DefaultClientRequestBuilder$BodyInserterRequest";
    static final String STRATEGIES = CLIENT_PKG + "ExchangeStrategies";
    static final String HTTP_REQUEST = "org.springframework.http.client.reactive.ClientHttpRequest";
    /**
     * Spring's Reactor Netty connector: the connectors whose exchanges get a WebClient Span are this class and its
     * subclasses (told by class names, see {@link #isReactorConnector}).
     */
    static final TypeCheck REACTOR_CONNECTOR =
        TypeCheck.of("org.springframework.http.client.reactive.ReactorClientHttpConnector");
    /** The only message with a status: a body chunk is none. */
    static final TypeCheck RESPONSE = TypeCheck.of("io.netty.handler.codec.http.HttpResponse");
    /** Package of Spring's reactive connectors: a {@code send} function of a class in it is WebClient's. */
    static final String SPRING_REACTIVE = "org.springframework.http.client.reactive.";
    static final String HANDLER = "reactor.netty.http.client.HttpClientConnect$HttpClientHandler";
    static final String OPS = "reactor.netty.http.client.HttpClientOperations";
    static final String CHANNEL_OPS = "reactor.netty.channel.ChannelOperations";
    static final String DEFAULT_PROVIDER = "reactor.netty.resources.DefaultPooledConnectionProvider";
    static final String H2_PROVIDER = "reactor.netty.http.client.Http2ConnectionProvider";
    static final String TRANSPORT_CONFIG = "reactor.netty.transport.TransportConfig";
    static final String THROWABLE = "java.lang.Throwable";

    /** The error of a cancelled request ({@code error.type}), as the Apache async clients report it. */
    private static final CancellationException CANCELLED = new CancellationException("cancelled");

    private static final String THIS = "THIS";
    private static final String KEY = "KEY";
    private static final String ARG = "ARG";
    private static final String MSG = "MSG";
    private static final String HDRS = "HDRS";
    private static final String NAT = "NAT";
    private static final String RET = "RET";
    private static final String VER = "VER";
    private static final String ADDR = "ADDR";
    private static final String NAME = "NAME";

    private final HttpModule http;
    private final Dyn dyn;

    public WebClientModule(ModuleContext ctx) {
        super(ctx);
        http = ctx.require(HttpModule.class);
        dyn = ctx.dyn();
        Spy spy = ctx.spy();
        ProbeGroup group = http.clientGroup();
        CarrierAccess springHeaders = new SpringClientModule.HttpHeadersCarrier(dyn);
        CarrierAccess nettyHeaders = new NettyHeaders(dyn, true);

        group.add(
            spy.instrument("WEBCLIENT_BEGIN")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(KEY, 1), webClientRequest(), http.asyncClientBegin(KEY, null, null))
                .include(spy.byMethod(Spy.AC_PUBLIC, EXCHANGE_FN, "exchange", null, CLIENT_REQUEST)),
            spy.instrument("WEBCLIENT_WRITE")
                .onReturn(spy.fetchArg(KEY, 0), http.clientKey(KEY), spy.fetchArg(ARG, 1), writeFields(),
                    http.clientAttempt(KEY), http.injectClaimed(KEY, HDRS, springHeaders), alias(KEY, NAT))
                .include(spy.byMethod(Spy.AC_PUBLIC, BODY_REQUEST, "writeTo", null, HTTP_REQUEST, STRATEGIES)),
            spy.instrument("RN_BEGIN")
                .onReturn(spy.fetchArg(KEY, 0), directRequest(), http.asyncClientBegin(KEY, null, null))
                .include(spy.byMethod(0, HANDLER, "<init>", null)),
            spy.instrument("RN_ATTEMPT")
                .onReturn(spy.fetchArg(KEY, 0), http.clientKey(KEY), spy.fetchArg(NAT, 1), alias(KEY, NAT),
                    http.clientAttempt(KEY), opsHeaders(), http.injectClaimed(KEY, HDRS, nettyHeaders))
                .include(spy.byMethod(0, HANDLER, "requestWithBody", null, OPS)),
            spy.instrument("RN_RESPONSE")
                .onReturn(spy.fetchArg(NAT, 0), spy.fetchArg(MSG, 2), responseHead(),
                    http.clientAttr(KEY, "network.protocol.version", VER),
                    http.asyncClientEnd(KEY, HttpModule.F_STATUS, null))
                .include(spy.byMethod(Spy.AC_PROTECTED, OPS, "onInboundNext", null)),
            spy.instrument("WEBCLIENT_ERROR")
                .onEnter(spy.fetchArg(HttpModule.F_EX, 1), spy.fetchArg(KEY, 2), http.clientKey(KEY),
                    http.asyncClientEnd(KEY, null, HttpModule.F_EX))
                .include(spy.byMethod(0, EXCHANGE_FN, "wrapException", null, THROWABLE, CLIENT_REQUEST)),
            spy.instrument("RN_ERROR")
                .onReturn(spy.fetchArg(KEY, 0), spy.fetchArg(HttpModule.F_EX, 1), spy.fetchRetVal(RET),
                    finalError(), http.asyncClientEnd(KEY, null, HttpModule.F_EX))
                .include(spy.byMethod(Spy.AC_PUBLIC, HANDLER, "test", "boolean", THROWABLE)),
            spy.instrument("RN_CANCEL")
                .onEnter(spy.fetchArg(NAT, 0), cancelled(), http.asyncClientEnd(KEY, null, HttpModule.F_EX))
                .include(spy.byMethod(Spy.AC_PROTECTED, OPS, "onInboundCancel", null),
                    spy.byMethod(Spy.AC_PUBLIC, CHANNEL_OPS, "dispose", null)));

        HttpPoolGauges pools = new HttpPoolGauges(group.metrics())
            .active("metrics", "acquiredSize").idle("metrics", "idleSize").pending("metrics", "pendingAcquireSize");
        group.add(
            spy.instrument("RN_POOL")
                .onReturn(spy.fetchArg(KEY, 0), spy.fetchArg(ADDR, 3), spy.fetchRetVal(RET), poolName(),
                    pools.trackState(spy, RET, NAME))
                .include(spy.byMethod(0, DEFAULT_PROVIDER, "createPool", null, TRANSPORT_CONFIG),
                    spy.byMethod(0, H2_PROVIDER, "createPool", null, TRANSPORT_CONFIG)),
            // the overloads with the pool id first (Reactor Netty 1.1.19 and later): a Probe of their own, so the
            // coverage exception of 1.1.13 stays narrow
            spy.instrument("RN_POOL_ID")
                .onReturn(spy.fetchArg(KEY, 0), spy.fetchArg(ADDR, 4), spy.fetchRetVal(RET), poolName(),
                    pools.trackState(spy, RET, NAME))
                .include(spy.byMethod(0, DEFAULT_PROVIDER, "createPool", null, "java.lang.String", TRANSPORT_CONFIG),
                    spy.byMethod(0, H2_PROVIDER, "createPool", null, "java.lang.String", TRANSPORT_CONFIG)));
    }

    /**
     * @return the {@code ClientRequest} of a WebClient exchange that a Reactor Netty request ({@code HttpClientOperations},
     *         {@code getNativeRequest()} of Spring's request) is linked to while the exchange's Span is open; null
     *         after its end, for a request of no WebClient exchange, or for null
     */
    public Object clientRequestOf(Object nativeRequest) {
        try {
            Object owner = http.clientOwner(nativeRequest);
            return owner != null && owner != nativeRequest && !owner.getClass().getName().startsWith("reactor.netty.")
                ? owner : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * {@code METHOD} and {@code URL} of the {@code ClientRequest} in {@code KEY}; drops the record in a client request
     * and for an exchange function in {@code THIS} whose connector is neither Spring's Reactor connector nor a subclass
     * of it (only Reactor Netty's Probes end the Span; another connector is traced by its own client Module).
     */
    private SpyProcessor webClientRequest() {
        return rec -> {
            try {
                if (http.clientActive()) {
                    return null;
                }
                if (!REACTOR_CONNECTOR.is(dyn.field(rec.get(THIS), "connector"))) {
                    return null;
                }
                ClientRequestView req = dyn.as(ClientRequestView.class, rec.get(KEY));
                if (req != null) {
                    put(rec, HttpModule.F_METHOD, name(req.method()));
                    put(rec, HttpModule.F_URL, req.url());
                }
            } catch (RuntimeException e) {
                // a value that cannot be read is missing
            }
            return rec;
        };
    }

    /** {@code HDRS} ({@code getHeaders()}) and {@code NAT} ({@code getNativeRequest()}) of Spring's request in {@code ARG}. */
    private SpyProcessor writeFields() {
        return rec -> {
            try {
                Object req = rec.get(ARG);
                if (req != null) {
                    put(rec, HDRS, dyn.as(HttpMessageView.class, req).getHeaders());
                    put(rec, NAT, dyn.as(NativeRequestView.class, req).getNativeRequest());
                }
            } catch (RuntimeException e) {
                // a value that cannot be read is missing
            }
            return rec;
        };
    }

    /** Registers the object in {@code aliasField} as an alias of the request of the key in {@code keyField}. */
    private SpyProcessor alias(final String keyField, final String aliasField) {
        return rec -> {
            try {
                http.clientAlias(rec.get(keyField), rec.get(aliasField));
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * {@code METHOD} and {@code URL} of the handler in {@code KEY}; drops the record for a handler whose {@code send}
     * function is Spring's (a WebClient request, which has its own Span).
     */
    private SpyProcessor directRequest() {
        return rec -> {
            try {
                Object h = rec.get(KEY);
                Object fn = dyn.field(h, "handler");
                if (fn != null && fn.getClass().getName().startsWith(SPRING_REACTIVE)) {
                    return null;
                }
                put(rec, HttpModule.F_METHOD, name(dyn.field(h, "method")));
                put(rec, HttpModule.F_URL, url(dyn.field(h, "toURI")));
            } catch (RuntimeException e) {
                // a value that cannot be read is missing
            }
            return rec;
        };
    }

    /** @return the URL of a Reactor Netty {@code UriEndpoint} (its fields), or null */
    private String url(Object endpoint) {
        Object scheme = dyn.field(endpoint, "scheme");
        Object host = dyn.field(endpoint, "host");
        if (scheme == null || host == null) {
            return null;
        }
        String h = host.toString();
        StringBuilder sb = new StringBuilder(scheme.toString()).append("://")
            .append(h.indexOf(':') >= 0 && !h.startsWith("[") ? "[" + h + "]" : h);
        Object port = dyn.field(endpoint, "port");
        if (port instanceof Integer && (Integer) port > 0) {
            sb.append(':').append(port);
        }
        Object path = dyn.field(endpoint, "pathAndQuery");
        if (path != null) {
            String p = path.toString();
            sb.append(p.startsWith("/") ? "" : "/").append(p);
        }
        return sb.toString();
    }

    /** {@code HDRS}: {@code requestHeaders()} of the operations in {@code NAT}. */
    private SpyProcessor opsHeaders() {
        return rec -> {
            try {
                NettyClientView ops = dyn.as(NettyClientView.class, rec.get(NAT));
                put(rec, HDRS, ops != null ? ops.requestHeaders() : null);
            } catch (RuntimeException e) {
                // a value that cannot be read is missing
            }
            return rec;
        };
    }

    /**
     * Passes the final response head ({@code MSG} with a status) of the operations in {@code NAT} of an open request,
     * with {@code KEY}, {@code STATUS} and {@code VER}; drops anything else.
     */
    private SpyProcessor responseHead() {
        return rec -> {
            try {
                Object msg = rec.get(MSG);
                if (!RESPONSE.is(msg)) {
                    return null;
                }
                Object ops = rec.get(NAT);
                Object key = http.clientOwner(ops);
                if (key == null || retried(ops) || Boolean.TRUE.equals(dyn.field(ops, "is100Continue"))) {
                    return null;
                }
                Object status = dyn.as(NettyResponseView.class, msg).status();
                Object code = status != null ? dyn.as(StatusCodeView.class, status).code() : null;
                if (!(code instanceof Integer) || (Integer) code == 100) {
                    return null;
                }
                rec.put(KEY, key);
                rec.put(HttpModule.F_STATUS, code);
                put(rec, VER, protocolVersion(dyn.as(NettyClientView.class, ops).version()));
                return rec;
            } catch (RuntimeException e) {
                return null;
            }
        };
    }

    /**
     * @return true when the operations are being redirected, retried or re-authenticated (not the request's end);
     *         {@code authenticating} (Reactor Netty 1.4+) is read silently, so it is unset where it does not exist
     */
    private boolean retried(Object ops) {
        return dyn.field(ops, "redirecting") != null || Boolean.TRUE.equals(dyn.field(ops, "retrying"))
            || dyn.get(ops, "authenticating") != null;
    }

    /** Passes the handler's retry filter only when it returned {@code false}: the request's final error. */
    private SpyProcessor finalError() {
        return rec -> Boolean.FALSE.equals(rec.get(RET)) ? rec : null;
    }

    /**
     * Passes the cancel of the operations in {@code NAT} of an open request that is not redirecting or retrying, with
     * {@code KEY} and the cancel as {@code EX}.
     */
    private SpyProcessor cancelled() {
        return rec -> {
            try {
                Object ops = rec.get(NAT);
                Object key = http.clientOwner(ops);
                if (key == null || retried(ops)) {
                    return null;
                }
                rec.put(KEY, key);
                rec.put(HttpModule.F_EX, CANCELLED);
                return rec;
            } catch (RuntimeException e) {
                return null;
            }
        };
    }

    /** {@code NAME}: {@code <provider name>:<host>:<port>} of the provider in {@code KEY} and the address in {@code ADDR}. */
    private SpyProcessor poolName() {
        return rec -> {
            try {
                Object addr = rec.get(ADDR);
                String a = addr instanceof InetSocketAddress
                    ? ((InetSocketAddress) addr).getHostString() + ":" + ((InetSocketAddress) addr).getPort()
                    : addr != null ? addr.toString() : null;
                Object name = dyn.call(rec.get(KEY), "name");
                if (a == null || rec.get(RET) == null) {
                    return null;
                }
                rec.put(NAME, (name != null ? name : "") + ":" + a);
                return rec;
            } catch (RuntimeException e) {
                return null;
            }
        };
    }

    /**
     * @return {@code network.protocol.version} of a Netty {@code HttpVersion} ({@code text()}): {@code 1.0},
     *         {@code 1.1}, {@code 2} for {@code HTTP/2.0}; null for any other
     */
    String protocolVersion(Object version) {
        Object t = version != null ? dyn.as(NettyVersionView.class, version).text() : null;
        String s = t != null ? t.toString() : null;
        if ("HTTP/1.1".equals(s)) {
            return "1.1";
        }
        if ("HTTP/1.0".equals(s)) {
            return "1.0";
        }
        return "HTTP/2.0".equals(s) ? "2" : null;
    }

    private Object name(Object method) {
        return method != null ? dyn.as(NamedView.class, method).name() : null;
    }

    private static void put(Map<String, Object> rec, String field, Object value) {
        if (value != null) {
            rec.put(field, value);
        }
    }
}
