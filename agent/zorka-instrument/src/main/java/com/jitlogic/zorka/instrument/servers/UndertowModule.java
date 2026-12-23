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

package com.jitlogic.zorka.instrument.servers;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.http.AsyncProbe;
import com.jitlogic.zorka.instrument.http.HttpModule;

import java.util.Map;

import static com.jitlogic.zorka.instrument.http.HttpModule.F_EX;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_STATUS;

/**
 * Undertow request tracing and metrics (Module {@code servers/undertow}): {@code UNDERTOW_HTTP_2} on
 * {@code Connectors.executeRootHandler}, a server begin point of the HTTP span model with the request fields of the
 * {@code HttpServerExchange}, registered through the Probe Group {@code http.server} ({@code http.server.instrument};
 * the former switch {@code http.instrument.undertow} is obsolete). Parameters, cookies and headers of the exchange
 * are copied declaratively ({@code AttrCopy}). The pass on the XNIO I/O thread (which dispatches a servlet request
 * to a worker) begins nothing. Servlet async: {@code HttpServletRequestImpl.startAsync} registers the request under
 * its exchange, the first dispatch leaves its Span detached under the exchange, a redispatch makes an {@code async}
 * child Span, and {@code HttpServerExchange.invokeExchangeCompleteListeners} (once per exchange, on every end) ends
 * the request ({@code io.undertow.servlet.spec.AsyncContextImpl.handleError}, {@code onAsyncTimeout}, a failed write
 * or flush of {@code ServletOutputStreamImpl} and a closed connection at the terminal event are its markers).
 * Gauges ({@link #gauges}): the threads of the XNIO worker and the connections of each listener, read from the live
 * objects (no MBean registry, no Undertow statistics needed).
 */
public class UndertowModule extends AgentModule {

    private static final String EXCH = "EXCH";
    private static final String KEY = "KEY";
    private static final String OUTPUT = "io.undertow.servlet.spec.ServletOutputStreamImpl";

    public UndertowModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);

        ctx.config().obsolete("http.instrument.undertow", "use http.server.instrument");
        instrument(http);
        gauges(http);
    }

    /**
     * Gauge sets {@code undertow.threads} (per worker, label {@code undertow.worker.name}: the worker's MXBean) and
     * {@code undertow.connections} (per listener, label {@code undertow.listener.name}), in the Probe Group
     * {@code http.server}. Probe {@code UNDERTOW_SERVER} tracks the server at the return of {@code Undertow.start()},
     * where its worker exists (named by the worker). Probe {@code XNIO_SERVER} tracks the
     * {@code XnioServerMXBean} that each accepting channel registers with its worker, at the entry of
     * {@code registerServerMXBean} (the channel is bound; the worker keeps the MXBean until the listener closes), named
     * {@code undertow-<port>} from its bind address; other XNIO users have no server MXBean and are never reached.
     *
     * <p>The busy gauge is optional: the worker's jboss-threads pool counts its active threads only when the
     * application sets {@code jboss.threads.eqe.statistics.active-count}, and answers −1 otherwise (the default).</p>
     */
    private void gauges(HttpModule http) {
        Spy spy = ctx.spy();
        GaugeSet threads = http.serverGroup().metrics().gaugeSet("undertow.threads", "undertow.worker.name")
            .gauge("undertow.thread.count", "{thread}", null, "worker", "MXBean", "workerPoolSize")
            .optionalGauge("undertow.thread.busy", "{thread}", null, "worker", "MXBean", "busyWorkerThreadCount")
            .gauge("undertow.thread.limit", "{thread}", null, "worker", "MXBean", "maxWorkerPoolSize")
            .gauge("undertow.thread.queued", "{task}", null, "worker", "MXBean", "workerQueueSize");
        GaugeSet connections = http.serverGroup().metrics().gaugeSet("undertow.connections", "undertow.listener.name")
            .gauge("undertow.connection.count", "{connection}", null, "connectionCount")
            .gauge("undertow.connection.limit", "{connection}", null, "connectionLimitHighWater");
        final Dyn dyn = ctx.dyn();
        http.serverGroup().add(
            spy.instrument("UNDERTOW_SERVER")
                .onReturn(spy.fetchArg("THIS", 0), spy.get("NAME", "THIS", "worker", "name"),
                    spy.trackState(threads, "THIS", "NAME"))
                .include(spy.byMethod(0, "io.undertow.Undertow", "start", "void")),
            spy.instrument("XNIO_SERVER")
                .onEnter(spy.fetchArg("MXBEAN", 1), listenerName(dyn),
                    spy.trackState(connections, "MXBEAN", "NAME"))
                .include(spy.bySuperclassAndMethod(0, "org.xnio.XnioWorker", "registerServerMXBean", null,
                    "org.xnio.management.XnioServerMXBean")));
    }

    /** {@code NAME} = {@code undertow-<port>}: the digits after the last colon of the bind address; unset on a miss. */
    private static SpyProcessor listenerName(final Dyn dyn) {
        return rec -> {
            try {
                Object bind = dyn.get(rec.get("MXBEAN"), "bindAddress");
                String s = bind != null ? bind.toString() : "";
                String port = s.substring(s.lastIndexOf(':') + 1);
                if (!port.isEmpty() && port.length() <= 5 && port.chars().allMatch(Character::isDigit)) {
                    rec.put("NAME", "undertow-" + port);
                }
            } catch (Throwable e) {
                // the generated name
            }
            return rec;
        };
    }

    private void instrument(HttpModule http) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        final Dyn dyn = ctx.dyn();
        AsyncProbe started = rec -> {
            UndertowExchangeView x = dyn.as(UndertowExchangeView.class, rec.get(EXCH));
            return x != null && Boolean.FALSE.equals(x.isComplete());
        };
        // Null slots are skipped by the agent.
        http.serverGroup().add(spy.instrument("UNDERTOW_HTTP_2")
            .onEnter(spy.fetchArg(EXCH, 1),
                (SpyProcessor) rec -> {
                    UndertowExchangeView x = dyn.as(UndertowExchangeView.class, rec.get(EXCH));
                    return x != null && Boolean.TRUE.equals(x.isInIoThread()) ? null : rec;
                },
                http.serverDispatch(EXCH, null, true),
                exchangeRequest(dyn),
                http.serverBegin(EXCH, new ExchangeHeaders(dyn)))
            .onReturn(spy.format(F_STATUS, "${EXCH.responseCode}"), http.serverReturn(EXCH, started))
            .onError(spy.fetchError(F_EX), spy.format(F_STATUS, "${EXCH.responseCode}"),
                http.serverReturn(EXCH, started))
            .onSubmit(
                http.serverEnd(),
                spy.get("USER", EXCH, "securityContext", "authenticatedAccount", "principal", "name"),
                http.trace() ? spy.subchain(
                    tracer.attr("enduser.id", "USER"),
                    http.cookies() ? cookies(http, spy, tracer) : null,
                    http.headers() ? tracer.copyAttrs(http.headerCopy(headers("requestHeaders"), true)) : null,
                    http.headers() ? tracer.copyAttrs(http.headerCopy(headers("responseHeaders"), false)) : null,
                    http.params() ? tracer.copyAttrs(http.paramCopy(AttrCopy.map(EXCH, "queryParameters"))) : null
                ) : null,
                http.redirQualifier() != null ? redirect(ctx.dyn(), http) : null,
                http.redirQualifier(),
                http.tagsChain())
            .include(spy.byMethod(0, "io.undertow.server.Connectors", "executeRootHandler", (String) null))
            .guard(HttpModule.SERVER_GUARD));

        // terminal event: the exchange's completion listeners run once per exchange, on every end (key: the exchange)
        String asyncContext = "io.undertow.servlet.spec.AsyncContextImpl";
        SpyProcessor contextKey = spy.get(KEY, "THIS", ".exchange");
        http.serverGroup().add(
            // async started, on the request thread: the request is registered under its exchange before Undertow
            // can run its next dispatch or completion on a worker (still inside the first executeRootHandler)
            spy.instrument("UNDERTOW_ASYNC_START")
                .onReturn(spy.fetchArg("THIS", 0), contextKey, http.serverAsyncStart(KEY))
                .include(spy.byMethod(0, "io.undertow.servlet.spec.HttpServletRequestImpl", "startAsync",
                    (String) null)),
            spy.instrument("UNDERTOW_ASYNC_END")
                .onEnter(spy.fetchArg(KEY, 0), spy.get(F_STATUS, KEY, "responseCode"),
                    // a write that fails closes the connection, which ends the exchange before the write throws
                    http.serverAsyncAbort(KEY, rec -> Boolean.FALSE.equals(
                        dyn.call(dyn.call(rec.get(KEY), "getConnection"), "isOpen"))),
                    http.serverAsyncEnd(KEY, F_STATUS, null))
                .include(spy.byMethod(0, "io.undertow.server.HttpServerExchange", "invokeExchangeCompleteListeners",
                    null, Spy.SM_NOARGS)),
            spy.instrument("UNDERTOW_ASYNC_TIMEOUT")
                .onEnter(spy.fetchArg("THIS", 0), contextKey, http.serverAsyncTimeout(KEY))
                .include(spy.byMethod(0, asyncContext, "onAsyncTimeout", null, Spy.SM_NOARGS)),
            spy.instrument("UNDERTOW_ASYNC_ERROR")
                .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg(F_EX, 1), contextKey, http.serverAsyncError(KEY, F_EX))
                .include(spy.byMethod(0, asyncContext, "handleError", null, "java.lang.Throwable")),
            // a response write that fails (a client that went away): the abort marker, on the error path only
            spy.instrument("UNDERTOW_ASYNC_ABORT")
                .onError(spy.fetchArg("THIS", 0), spy.fetchError(F_EX),
                    spy.get(KEY, "THIS", ".servletRequestContext", "exchange"),
                    http.serverAsyncError(KEY, F_EX))
                .include(spy.byMethod(0, OUTPUT, "write", null, "byte[]", "int", "int"),
                    spy.byMethod(0, OUTPUT, "flush", null, Spy.SM_NOARGS)));
    }

    /** The server fields of {@link HttpModule} from the exchange in {@code EXCH}. */
    private static SpyProcessor exchangeRequest(final Dyn dyn) {
        return rec -> {
            UndertowExchangeView x = dyn.as(UndertowExchangeView.class, rec.get(EXCH));
            if (x != null) {
                put(rec, HttpModule.F_METHOD, x.getRequestMethod());
                put(rec, HttpModule.F_URI, x.getRequestURI());
                put(rec, HttpModule.F_SCHEME, x.getRequestScheme());
                put(rec, HttpModule.F_HOST, x.getHostName());
                Object port = x.getHostPort();
                if (port instanceof Number) {
                    rec.put(HttpModule.F_PORT, port);
                }
                put(rec, HttpModule.F_PROTO, x.getProtocol());
                UndertowHeaderMap hm = dyn.as(UndertowHeaderMap.class, x.getRequestHeaders());
                put(rec, HttpModule.F_UA, hm != null ? hm.getFirst("User-Agent") : null);
                Object size = x.getRequestContentLength();
                if (size instanceof Number) {
                    rec.put(HttpModule.F_REQ_SIZE, size);
                }
            }
            return rec;
        };
    }

    private static void put(Map<String, Object> rec, String field, Object value) {
        if (value != null) {
            rec.put(field, value.toString());
        }
    }

    /** Read-only carrier over the request headers of an exchange ({@code UndertowHeaderMap} view). */
    private static final class ExchangeHeaders implements CarrierAccess {
        private final Dyn dyn;

        ExchangeHeaders(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public String get(Object carrier, String name) {
            UndertowExchangeView x = dyn.as(UndertowExchangeView.class, carrier);
            UndertowHeaderMap hm = x != null ? dyn.as(UndertowHeaderMap.class, x.getRequestHeaders()) : null;
            return hm != null ? hm.getFirst(name) : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            // read-only
        }
    }

    /** Header names are {@code HttpString}s; they go to {@code get} as they are. */
    private static AttrCopy headers(String map) {
        return AttrCopy.named("headerNames", "get", EXCH, map);
    }

    /** Request and response cookies of the exchange. */
    private SpyProcessor cookies(HttpModule http, Spy spy, Tracer tracer) {
        return spy.subchain(
            tracer.copyAttrs(http.cookieCopy(AttrCopy.pairs(EXCH, "requestCookies"), true)),
            tracer.copyAttrs(http.cookieCopy(AttrCopy.pairs(EXCH, "responseCookies"), false)));
    }

    /** {@code REDIRECT} from the first {@code Location} value. */
    private static SpyProcessor redirect(final Dyn dyn, final HttpModule http) {
        return rec -> {
            UndertowHeaderMap hm = dyn.as(UndertowHeaderMap.class, dyn.get(rec.get(EXCH), "responseHeaders"));
            http.location(rec, hm != null ? hm.getFirst("Location") : null);
            return rec;
        };
    }
}
