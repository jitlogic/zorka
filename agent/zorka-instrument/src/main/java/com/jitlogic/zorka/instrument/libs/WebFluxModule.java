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
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.http.HttpModule;

import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * Spring WebFlux on Reactor Netty (Module {@code libs/webflux}, Probe Group {@code http.server}): one {@code http}
 * server Async Span per request with route and handler, ended by exactly one terminal event; the request's work on
 * the event loop and on Reactor scheduler threads in handed-off child Spans; the Reactor Netty server gauges.
 *
 * <ul>
 *   <li>{@code WEBFLUX_BEGIN}: exit of the main {@code HttpServerOperations} constructors (first argument
 *       {@code reactor.netty.Connection}; not the WebSocket copy constructor): {@link HttpModule#serverBeginAsync}
 *       keyed by the operations object, which Spring's {@code getNativeRequest()}/{@code getNativeResponse()}
 *       return.</li>
 *   <li>{@code WEBFLUX_RESUME}: {@code HttpServerOperations.onInboundNext}: the request's inbound work on the event
 *       loop (mapping, argument resolution, controller) in a child Span of the server Span.</li>
 *   <li>{@code WEBFLUX_EXCHANGE}: {@code HttpWebHandlerAdapter.createExchange}: the exchange becomes a second key.</li>
 *   <li>{@code WEBFLUX_HANDLER}: {@code HandlerAdapter.handle}: {@code http.route} from the best matching pattern,
 *       {@code code.function.name} of a {@code HandlerMethod}.</li>
 *   <li>{@code WEBFLUX_EXCEPTION}, {@code WEBFLUX_UNRESOLVED}, {@code WEBFLUX_UNRESOLVED_OBS}:
 *       {@code WebExceptionHandler.handle} and {@code HttpWebHandlerAdapter.handleUnresolvedError} (Framework 6.0 and
 *       6.1+ forms): the error of a request answered with a status of 500 or more (or none).</li>
 *   <li>{@code WEBFLUX_END}, {@code WEBFLUX_ERROR}, {@code WEBFLUX_ABORT}, {@code WEBFLUX_ABORT_INTERNAL}: the
 *       terminal callbacks of the operations object, the first one wins, with {@value HttpModule#ASYNC_OUTCOME}
 *       {@code complete}, {@code error} or {@code abort}.</li>
 *   <li>{@code REACTOR_HANDOFF}, {@code REACTOR_RESUME} (and {@code _VT} for the virtual-thread bounded elastic
 *       scheduler): each task object reactor-core's schedulers make is handed off at its constructor's exit and
 *       resumed in its {@code run()}/{@code call()}; tasks are never wrapped.</li>
 *   <li>{@code NETTY_LOOPS}, {@code NETTY_ACCEPT}, {@code NETTY_INACTIVE}: the loop groups of {@code LoopResources}
 *       and the accepted server channels of the gauges.</li>
 * </ul>
 *
 * <p>No Reactor operator, publisher, subscriber or {@code WebFilter} is added or replaced; nothing is registered on
 * channels or on the {@code ObservationRegistry}. Every processor catches {@code RuntimeException}.</p>
 */
public class WebFluxModule extends AgentModule {

    static final String OPS = "reactor.netty.http.server.HttpServerOperations";
    static final String CHANNEL_OPS = "reactor.netty.channel.ChannelOperations";
    static final String ADAPTER = "org.springframework.web.server.adapter.HttpWebHandlerAdapter";
    static final String EXCHANGE = "org.springframework.web.server.ServerWebExchange";
    static final String THROWABLE = "java.lang.Throwable";
    static final String OBSERVATION_CONTEXT =
        "org.springframework.http.server.reactive.observation.ServerRequestObservationContext";
    static final String BEST_MATCHING_PATTERN = "org.springframework.web.reactive.HandlerMapping.bestMatchingPattern";
    static final String SCHEDULER = "reactor.core.scheduler.";

    /** reactor-core's task classes (3.5–3.9), handed off at construction and resumed when run. */
    static final String[] TASKS = {"SchedulerTask", "WorkerTask", "PeriodicSchedulerTask", "PeriodicWorkerTask",
        "InstantPeriodicWorkerTask", "ExecutorScheduler$ExecutorPlainRunnable",
        "ExecutorScheduler$ExecutorTrackedRunnable"};
    /** Whether each of {@link #TASKS} has {@code run()} and {@code call()} (reactor-core 3.5–3.9). */
    private static final boolean[][] RUN_CALL = {{true, true}, {true, true}, {true, true}, {true, true},
        {false, true}, {true, false}, {true, false}};
    /** The virtual-thread bounded elastic task (reactor-core 3.6+, Java 21 entries of the multi-release jar). */
    static final String VT_TASK = "BoundedElasticThreadPerTaskScheduler$SchedulerTask";

    private static final String THIS = "THIS";
    private static final String HEADERS = "HEADERS";
    private static final String EX = "EXCHANGE";
    private static final String ERR = "ERR";

    private final HttpModule http;
    private final Dyn dyn;

    public WebFluxModule(ModuleContext ctx) {
        super(ctx);
        http = ctx.require(HttpModule.class);
        dyn = ctx.dyn();
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        ProbeGroup group = http.serverGroup();

        group.add(
            spy.instrument("WEBFLUX_BEGIN")
                .onReturn(spy.fetchArg(THIS, 0), opsFields(),
                    http.serverBeginAsync(THIS, HEADERS, new NettyHeaders(dyn)))
                .include(spy.byMethod(0, OPS, "<init>", null, "reactor.netty.Connection")),
            spy.instrument("WEBFLUX_RESUME")
                .onEnter(spy.fetchArg(THIS, 0), tracer.resume(THIS, TraceTypes.ASYNC))
                .include(spy.byMethod(Spy.AC_PROTECTED, OPS, "onInboundNext", null)),
            spy.instrument("WEBFLUX_EXCHANGE")
                .onEnter(spy.fetchArg("REQ", 1))
                .onReturn(spy.fetchRetVal(EX), exchangeKey())
                .include(spy.byMethod(Spy.AC_PROTECTED, ADAPTER, "createExchange", null)),
            spy.instrument("WEBFLUX_HANDLER")
                .onEnter(spy.fetchArg(EX, 1), spy.fetchArg("HANDLER", 2), handlerAttrs())
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, "org.springframework.web.reactive.HandlerAdapter",
                    "handle", null, EXCHANGE, "java.lang.Object")),
            spy.instrument("WEBFLUX_EXCEPTION")
                .onEnter(spy.fetchArg(EX, 1), spy.fetchArg(ERR, 2), serverError())
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, "org.springframework.web.server.WebExceptionHandler",
                    "handle", null, EXCHANGE, THROWABLE)),
            spy.instrument("WEBFLUX_UNRESOLVED")
                .onEnter(spy.fetchArg(EX, 1), spy.fetchArg(ERR, 2), serverError())
                .include(spy.byMethod(0, ADAPTER, "handleUnresolvedError", null, EXCHANGE, THROWABLE)),
            spy.instrument("WEBFLUX_UNRESOLVED_OBS")
                .onEnter(spy.fetchArg(EX, 1), spy.fetchArg(ERR, 3), serverError())
                .include(spy.byMethod(0, ADAPTER, "handleUnresolvedError", null, EXCHANGE, OBSERVATION_CONTEXT,
                    THROWABLE)),
            spy.instrument("WEBFLUX_END")
                .onEnter(spy.fetchArg(THIS, 0), terminal("complete"))
                .include(spy.byMethod(Spy.AC_PROTECTED, OPS, "onOutboundComplete", null)),
            spy.instrument("WEBFLUX_ERROR")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(ERR, 1), terminal("error"))
                .include(spy.byMethod(Spy.AC_PUBLIC, CHANNEL_OPS, "onError", null, THROWABLE),
                    spy.byMethod(Spy.AC_PROTECTED, OPS, "onOutboundError", null, THROWABLE)),
            spy.instrument("WEBFLUX_ABORT")
                .onEnter(spy.fetchArg(THIS, 0), terminal("abort"))
                .include(spy.byMethod(Spy.AC_PROTECTED, OPS, "onInboundClose", null),
                    spy.byMethod(Spy.AC_PUBLIC, CHANNEL_OPS, "dispose", null),
                    spy.byMethod(Spy.AC_PROTECTED, CHANNEL_OPS, "terminate", null)),
            // package-private, Reactor Netty 1.1.24 and later: a Probe of its own, so its coverage exception stays narrow
            spy.instrument("WEBFLUX_ABORT_INTERNAL")
                .onEnter(spy.fetchArg(THIS, 0), terminal("abort"))
                .include(spy.byMethod(0, OPS, "terminateInternal", null)),
            spy.instrument("REACTOR_HANDOFF")
                .onReturn(spy.fetchArg(THIS, 0), tracer.handOff(THIS))
                .include(tasks(spy, TASKS, "<init>", 0)),
            spy.instrument("REACTOR_RESUME")
                .onEnter(spy.fetchArg(THIS, 0), tracer.resume(THIS, TraceTypes.ASYNC))
                .include(runs(spy, TASKS, RUN_CALL)),
            spy.instrument("REACTOR_HANDOFF_VT")
                .onReturn(spy.fetchArg(THIS, 0), tracer.handOff(THIS))
                .include(tasks(spy, new String[]{VT_TASK}, "<init>", 0)),
            spy.instrument("REACTOR_RESUME_VT")
                .onEnter(spy.fetchArg(THIS, 0), tracer.resume(THIS, TraceTypes.ASYNC))
                .include(runs(spy, new String[]{VT_TASK}, new boolean[][]{{true, true}})));

        final NettyGauges gauges = new NettyGauges(group, dyn);
        group.add(
            spy.instrument("NETTY_LOOPS")
                .onReturn(spy.fetchRetVal("GROUP"), (SpyProcessor) rec -> {
                    try {
                        gauges.group(rec.get("GROUP"));
                    } catch (RuntimeException e) {
                        // never into the application
                    }
                    return rec;
                })
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, "reactor.netty.resources.LoopResources",
                    "~^on(Server|Client|ServerSelect)$", null, "boolean")),
            spy.instrument("NETTY_ACCEPT")
                .onEnter(spy.fetchArg("CHANNEL", 2), (SpyProcessor) rec -> {
                    try {
                        gauges.accepted(rec.get("CHANNEL"));
                    } catch (RuntimeException e) {
                        // never into the application
                    }
                    return rec;
                })
                .include(spy.byMethod(Spy.AC_PUBLIC, "reactor.netty.transport.ServerTransport$Acceptor", "channelRead",
                    null)),
            spy.instrument("NETTY_INACTIVE")
                .onEnter(spy.fetchArg("CTX", 1), (SpyProcessor) rec -> {
                    try {
                        Object c = rec.get("CTX");
                        gauges.inactive(c != null ? dyn.call(c, "channel") : null);
                    } catch (RuntimeException e) {
                        // never into the application
                    }
                    return rec;
                })
                .include(spy.byMethod(Spy.AC_PUBLIC, "reactor.netty.channel.ChannelOperationsHandler",
                    "channelInactive", null)));
    }

    private static SpyMatcher[] tasks(Spy spy, String[] names, String method, int access) {
        SpyMatcher[] ret = new SpyMatcher[names.length];
        for (int i = 0; i < names.length; i++) {
            ret[i] = spy.byMethod(access, SCHEDULER + names[i], method, null);
        }
        return ret;
    }

    private static SpyMatcher[] runs(Spy spy, String[] names, boolean[][] runCall) {
        List<SpyMatcher> ret = new ArrayList<SpyMatcher>();
        for (int i = 0; i < names.length; i++) {
            if (runCall[i][0]) {
                ret.add(spy.byMethod(Spy.AC_PUBLIC, SCHEDULER + names[i], "run", "void", Spy.SM_NOARGS));
            }
            if (runCall[i][1]) {
                ret.add(spy.byMethod(Spy.AC_PUBLIC, SCHEDULER + names[i], "call", null, Spy.SM_NOARGS));
            }
        }
        return ret.toArray(new SpyMatcher[0]);
    }

    /** The server fields of the operations object in {@code THIS}, and its request headers in {@code HEADERS}. */
    private SpyProcessor opsFields() {
        return rec -> {
            try {
                Object ops = rec.get(THIS);
                if (ops == null) {
                    return rec;
                }
                Object m = dyn.call(ops, "method");
                put(rec, HttpModule.F_METHOD, m != null ? dyn.call(m, "name") : null);
                put(rec, HttpModule.F_URI, path(dyn.call(ops, "uri")));
                put(rec, HttpModule.F_SCHEME, dyn.call(ops, "scheme"));
                put(rec, HttpModule.F_HOST, dyn.call(ops, "hostName"));
                put(rec, HttpModule.F_PORT, dyn.call(ops, "hostPort"));
                Object peer = dyn.call(ops, "remoteAddress");
                if (peer instanceof InetSocketAddress) {
                    InetSocketAddress a = (InetSocketAddress) peer;
                    put(rec, HttpModule.F_PEER, a.getAddress() != null ? a.getAddress().getHostAddress()
                        : a.getHostString());
                }
                put(rec, HttpModule.F_PROTO, dyn.call(ops, "protocol"));
                Object headers = dyn.call(ops, "requestHeaders");
                if (headers != null) {
                    rec.put(HEADERS, headers);
                    Object ua = dyn.call(headers, "get", "user-agent");
                    put(rec, HttpModule.F_UA, ua);
                }
            } catch (RuntimeException e) {
                // a value that cannot be read is missing
            }
            return rec;
        };
    }

    private static void put(java.util.Map<String, Object> rec, String field, Object value) {
        if (value != null) {
            rec.put(field, value);
        }
    }

    /** @return the path of a request target: without query and fragment, the path of an absolute-form URI */
    static String path(Object uri) {
        if (uri == null) {
            return null;
        }
        String s = uri.toString();
        int cut = s.length();
        int q = s.indexOf('?');
        int h = s.indexOf('#');
        if (q >= 0) {
            cut = q;
        }
        if (h >= 0 && h < cut) {
            cut = h;
        }
        s = s.substring(0, cut);
        int sch = s.indexOf("://");
        if (sch > 0 && s.indexOf('/') > sch) {
            int slash = s.indexOf('/', sch + 3);
            s = slash >= 0 ? s.substring(slash) : "/";
        }
        return s;
    }

    /** {@code createExchange} returned: the exchange is a key of the request of its native request. */
    private SpyProcessor exchangeKey() {
        return rec -> {
            try {
                Object req = rec.get("REQ");
                Object nat = req != null ? dyn.get(req, "nativeRequest") : null;
                if (nat != null) {
                    http.serverKey(nat, rec.get(EX));
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /** {@code HandlerAdapter.handle}: route and handler method of the request of the exchange. */
    private SpyProcessor handlerAttrs() {
        return rec -> {
            try {
                Object exchange = rec.get(EX);
                if (exchange == null) {
                    return rec;
                }
                Object key = http.webExchange(exchange);
                Object pattern = dyn.call(exchange, "getAttribute", BEST_MATCHING_PATTERN);
                Object route = pattern instanceof String ? pattern
                    : pattern != null ? dyn.call(pattern, "getPatternString") : null;
                if (route != null) {
                    http.setServerRoute(key, route.toString());
                }
                Object handler = rec.get("HANDLER");
                Object type = handler != null ? dyn.get(handler, "beanType") : null;
                Object method = type instanceof Class ? dyn.get(handler, "method") : null;
                if (method instanceof Method) {
                    http.setServerAttr(key, "code.function.name",
                        ((Class<?>) type).getName() + "." + ((Method) method).getName());
                }
            } catch (RuntimeException e) {
                // a value that cannot be read is missing
            }
            return rec;
        };
    }

    /**
     * An exception handler or the unresolved-error path: the exception is the request's error candidate, which the
     * terminal event keeps only when the response status is 500 or more, or there is none.
     */
    private SpyProcessor serverError() {
        return rec -> {
            try {
                Object err = rec.get(ERR);
                if (err instanceof Throwable) {
                    http.setServerErrorCandidate(http.webExchange(rec.get(EX)), err);
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * A terminal callback of the operations object in {@code THIS}: the first one ends the request. The status is the
     * response's when it is complete or its headers went out; an error before the headers on an active channel is
     * 500 (Reactor Netty writes a 500 response then); otherwise there is none.
     */
    private SpyProcessor terminal(final String outcome) {
        final boolean complete = "complete".equals(outcome);
        final boolean error = "error".equals(outcome);
        return rec -> {
            try {
                Object ops = rec.get(THIS);
                if (ops != null && http.serverOpen(ops)) {
                    Object status = complete || Boolean.TRUE.equals(dyn.call(ops, "hasSentHeaders"))
                        ? code(dyn.call(ops, "status"))
                        : error && Boolean.TRUE.equals(dyn.call(dyn.call(ops, "channel"), "isActive")) ? 500 : null;
                    http.endServer(ops, status, rec.get(ERR), outcome);
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    private Object code(Object status) {
        return status != null ? dyn.call(status, "code") : null;
    }
}
