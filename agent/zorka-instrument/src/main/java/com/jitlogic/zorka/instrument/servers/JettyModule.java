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
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.JvmModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.http.AsyncProbe;
import com.jitlogic.zorka.instrument.http.HttpModule;

import static com.jitlogic.zorka.instrument.http.HttpModule.F_EX;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_REQ;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_RESP;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_STATUS;

/**
 * Jetty request tracing and metrics (Module {@code servers/jetty}): server begin points of the HTTP span model,
 * registered through the Probe Group {@code http.server} ({@code http.server.instrument}; the former switch
 * {@code http.instrument.jetty} is obsolete): {@code JETTY_HTTP} on {@code ServletHandler.doHandle} (Jetty 9 to 11,
 * key: the base Request; a dispatch that throws or calls {@code sendError} stays open for Jetty's ERROR dispatch and
 * ends at {@code HttpChannelState.completed} with the final status) and {@code JETTY12_HTTP} on
 * {@code ServletChannel.handle} (Jetty 12 ee10 and ee11, key: the per-request servlet API request). Servlet async: the first dispatch of an async
 * request leaves its Span detached under the key (on Jetty 12 registered there at
 * {@code ServletChannelState.startAsync}), an ASYNC redispatch makes an {@code async} child Span
 * ({@code ServletChannel.dispatchAsync} on Jetty 12; an ERROR dispatch to the error page makes none),
 * and {@code HttpChannelState.completed} / {@code ServletChannelState.completed} end the request ({@code onTimeout},
 * {@code onError}, {@code asyncError} and the abort after a failed write, {@code HttpChannel.abort} or on Jetty 12 a
 * failed {@code HttpOutput} write, are its markers).
 * Gauges ({@link #gauges}): thread pool of each server and connections of each connector, read from the live
 * objects (no MBean registry needed). Required by {@code apache/activemq}.
 */
public class JettyModule extends AgentModule {

    private static final String KEY = "KEY";
    private static final String[] EE = {"ee10", "ee11"};

    public JettyModule(ModuleContext ctx) {
        super(ctx);
        JvmModule jvm = ctx.require(JvmModule.class);
        HttpModule http = ctx.require(HttpModule.class);

        ctx.config().obsolete("http.instrument.jetty", "use http.server.instrument");
        instrument(http);
        gauges(http);

        ZabbixModule.tagMetadata(ctx, "JETTY");

        jvm.autoregister();
    }

    /**
     * Gauge sets {@code jetty.threads} (per server: its thread pool, label {@code jetty.server.name}) and
     * {@code jetty.connections} (per connector, label {@code jetty.connector.name}), in the Probe Group
     * {@code http.server}. Probe {@code JETTY_CONNECTOR} tracks each connector at the return of
     * {@code AbstractConnector.doStart()}, with its server. The server is tracked only when its pool tells its busy
     * threads, as a {@code QueuedThreadPool} does: any other pool has no thread series ({@code VirtualThreadPool}, with
     * virtual threads, would answer -1 threads and 0 idle). The connector, not {@code Server.doStart()}, is the capture point: Boot starts the server with
     * no connectors and starts them later, so the port that names the server (stable across restarts) is only known
     * here. A server of several connectors is named by the first that starts. A connector is named by its name, or
     * {@code jetty-<local port>}.
     */
    private void gauges(HttpModule http) {
        Spy spy = ctx.spy();
        final Dyn dyn = ctx.dyn();
        GaugeSet threads = http.serverGroup().metrics().gaugeSet("jetty.threads", "jetty.server.name")
            .gauge("jetty.thread.count", "{thread}", null, "threadPool", "threads")
            .gauge("jetty.thread.busy", "{thread}", null, "threadPool", "busyThreads")
            .gauge("jetty.thread.idle", "{thread}", null, "threadPool", "idleThreads")
            .gauge("jetty.thread.limit", "{thread}", null, "threadPool", "maxThreads")
            .gauge("jetty.thread.queued", "{task}", null, "threadPool", "queueSize");
        GaugeSet connections = http.serverGroup().metrics().gaugeSet("jetty.connections", "jetty.connector.name")
            .gauge("jetty.connection.count", "{connection}", null, "connectedEndPoints", "size");
        SpyProcessor names = rec -> {
            try {
                Object port = dyn.get(rec.get("THIS"), "localPort");
                String generated = port instanceof Number ? "jetty-" + ((Number) port).intValue() : null;
                Object name = dyn.get(rec.get("THIS"), "name");
                String given = name != null ? name.toString() : "";
                if (generated != null) {
                    rec.put("SERVER_NAME", generated);
                }
                if (!given.isEmpty() || generated != null) {
                    rec.put("CONNECTOR_NAME", !given.isEmpty() ? given : generated);
                }
            } catch (Throwable e) {
                // the generated names
            }
            return rec;
        };
        // no busy threads (VirtualThreadPool): the server is not tracked, so none of its thread gauges is exported
        SpyProcessor threadPoolsOnly = rec -> {
            if (!(dyn.get(rec.get("SERVER"), "threadPool", "busyThreads") instanceof Number)) {
                rec.remove("SERVER");
            }
            return rec;
        };
        http.serverGroup().add(spy.instrument("JETTY_CONNECTOR")
            .onReturn(spy.fetchArg("THIS", 0), spy.get("SERVER", "THIS", "server"), names, threadPoolsOnly,
                spy.trackState(connections, "THIS", "CONNECTOR_NAME"),
                spy.trackState(threads, "SERVER", "SERVER_NAME"))
            .include(spy.byMethod(0, "org.eclipse.jetty.server.AbstractConnector", "doStart", "void")));
    }

    private void instrument(HttpModule http) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        final Dyn dyn = ctx.dyn();
        // the base Request is recycled: an open key is a redispatch only for an ASYNC or ERROR dispatch
        AsyncProbe redispatch = rec -> {
            Object t = dyn.call(rec.get(F_REQ), "getDispatcherType");
            return t != null && !"REQUEST".equals(t.toString());
        };
        // only an ASYNC dispatch makes an async child Span; an ERROR dispatch (the error page) runs without one
        AsyncProbe asyncDispatch = rec -> {
            Object t = dyn.call(rec.get(F_REQ), "getDispatcherType");
            return t != null && "ASYNC".equals(t.toString());
        };
        AsyncProbe started = rec -> Boolean.TRUE.equals(dyn.call(rec.get(F_REQ), "isAsyncStarted"));
        // sendError was called: Jetty runs an ERROR dispatch after this dispatch returns (the flag is cleared when the
        // channel takes that action); no state or method on Jetty 9.4 builds without it: false
        AsyncProbe sendError = rec -> Boolean.TRUE.equals(
            dyn.call(dyn.call(rec.get(F_REQ), "getHttpChannelState"), "isSendError"));
        // Null slots are skipped by the agent.
        http.serverGroup().add(spy.instrument("JETTY_HTTP")
            .onEnter(spy.fetchArg(F_REQ, 2), spy.fetchArg(F_RESP, 4),
                http.serverDispatch(F_REQ, redispatch, asyncDispatch),
                http.servletRequest(),
                http.serverBegin(F_REQ, http.servletHeaders()))
            // a dispatch that called sendError is answered by an ERROR dispatch of its own, as one that threw
            .onReturn(spy.format(F_STATUS, "${RESP.status}"), http.serverReturn(F_REQ, started, sendError))
            // a dispatch that threw is answered by an ERROR dispatch of its own: the request ends at completed()
            .onError(spy.fetchError(F_EX), spy.format(F_STATUS, "${RESP.status}"),
                http.serverReturn(F_REQ, started, true))
            .onSubmit(onSubmit(http, spy, tracer, true))
            .include(spy.byMethod("org.eclipse.jetty.servlet.ServletHandler", "doHandle"))
            .guard(HttpModule.SERVER_GUARD));

        // Jetty 9 to 11: terminal event and markers on HttpChannelState (key: its base Request)
        String state = "org.eclipse.jetty.server.HttpChannelState";
        SpyProcessor key = spy.get(KEY, "THIS", "baseRequest");
        http.serverGroup().add(
            spy.instrument("JETTY_ASYNC_END")
                .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg(F_EX, 1), key,
                    spy.get(F_STATUS, KEY, "response", "status"),
                    http.serverAsyncEnd(KEY, F_STATUS, F_EX))
                .include(spy.byMethod(0, state, "completed", null, "java.lang.Throwable")),
            spy.instrument("JETTY_ASYNC_TIMEOUT")
                .onEnter(spy.fetchArg("THIS", 0), key, http.serverAsyncTimeout(KEY))
                .include(spy.byMethod(0, state, "onTimeout", null, Spy.SM_NOARGS)),
            spy.instrument("JETTY_ASYNC_ERROR")
                .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg(F_EX, 1), key, http.serverAsyncError(KEY, F_EX))
                .include(spy.byMethod(0, state, "onError", null, "java.lang.Throwable"),
                    spy.byMethod(0, state, "asyncError", null, "java.lang.Throwable")),
            // a response write that fails aborts the channel before the request completes: the abort marker
            spy.instrument("JETTY_ASYNC_ABORT")
                .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg(F_EX, 1), spy.get(KEY, "THIS", "request"),
                    http.serverAsyncError(KEY, F_EX))
                .include(spy.byMethod(0, "org.eclipse.jetty.server.HttpChannel", "abort", null,
                    "java.lang.Throwable")));

        jetty12(http, spy, tracer, dyn);
    }

    /**
     * The ON_SUBMIT chain of a begin point: the request's end, {@code enduser.id}, parameters, cookies and headers
     * ({@code respHeaders}: the response headers too), tags.
     */
    private static SpyProcessor[] onSubmit(HttpModule http, Spy spy, Tracer tracer, boolean respHeaders) {
        return new SpyProcessor[]{
            http.serverEnd(),
            spy.get("USER", F_REQ, "remoteUser"),
            http.trace() ? spy.subchain(
                tracer.attr("enduser.id", "USER"),
                http.params() ? http.paramProcessor() : null,
                http.cookies() ? http.cookiesProcessor(true, false) : null,
                http.headers() ? http.headersProcessor(true, respHeaders) : null
            ) : null,
            http.tagsChain()};
    }

    /** Jetty 12 ee10 and ee11 (one definition per hook, both packages side by side). */
    private void jetty12(HttpModule http, Spy spy, Tracer tracer, final Dyn dyn) {
        AsyncProbe started = rec -> Boolean.TRUE.equals(
            dyn.call(dyn.call(rec.get("THIS"), "getServletRequestState"), "isAsyncStarted"));
        final DynView<Object> request = dyn.pathView("servletContextRequest", "servletApiRequest");
        final DynView<Object> response = dyn.pathView("servletContextResponse");
        SpyProcessor channelKey = rec -> {
            Object ch = rec.get("THIS");
            Object req = request.of(ch);
            if (req != null) {
                rec.put(F_REQ, req);
                rec.put(KEY, req);
            }
            Object resp = response.of(ch);
            if (resp != null) {
                rec.put(F_RESP, resp);
            }
            return rec;
        };
        // a completion-only handle() on an open key binds and unbinds only; the async child Span begins at
        // dispatchAsync(), so only a dispatch to the servlet chain makes one
        http.serverGroup().add(spy.instrument("JETTY12_HTTP")
            .onEnter(spy.fetchArg("THIS", 0), channelKey,
                http.serverDispatch(KEY, null, false),
                http.servletRequest(),
                http.serverBegin(F_REQ, http.servletHeaders()))
            .onReturn(spy.format(F_STATUS, "${RESP.status}"), http.serverReturn(KEY, started))
            .onError(spy.fetchError(F_EX), spy.format(F_STATUS, "${RESP.status}"), http.serverReturn(KEY, started))
            .onSubmit(onSubmit(http, spy, tracer, false))
            .include(ee(spy, "ServletChannel", "handle", Spy.SM_NOARGS))
            .guard(HttpModule.SERVER_GUARD));

        if (http.trace()) {
            http.serverGroup().add(spy.instrument("JETTY12_ASYNC_RESUME")
                .onEnter(spy.fetchArg("THIS", 0), channelKey, tracer.resume(KEY, TraceTypes.ASYNC))
                .include(ee(spy, "ServletChannel", "dispatchAsync", Spy.SM_NOARGS)));
        }

        SpyProcessor key = spy.get(KEY, "THIS", "servletChannel", "servletContextRequest", "servletApiRequest");
        http.serverGroup().add(
            // async started, on the request thread: the request is registered under its key before Jetty can run
            // its next dispatch or completion on another thread (still inside the first handle())
            spy.instrument("JETTY12_ASYNC_START")
                .onReturn(spy.fetchArg("THIS", 0), key, http.serverAsyncStart(KEY))
                .include(ee(spy, "ServletChannelState", "startAsync")),
            spy.instrument("JETTY12_ASYNC_END")
                .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg(F_EX, 1), key,
                    spy.get(F_STATUS, "THIS", "servletChannel", "servletContextResponse", "status"),
                    http.serverAsyncEnd(KEY, F_STATUS, F_EX))
                .include(ee(spy, "ServletChannelState", "completed", "java.lang.Throwable")),
            spy.instrument("JETTY12_ASYNC_TIMEOUT")
                .onEnter(spy.fetchArg("THIS", 0), key, http.serverAsyncTimeout(KEY))
                .include(ee(spy, "ServletChannelState", "onTimeout", Spy.SM_NOARGS)),
            spy.instrument("JETTY12_ASYNC_ERROR")
                .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg(F_EX, 1), key, http.serverAsyncError(KEY, F_EX))
                .include(concat(ee(spy, "ServletChannelState", "onError", "java.lang.Throwable"),
                    ee(spy, "ServletChannelState", "asyncError", "java.lang.Throwable"))),
            // a response write that fails (a client that went away): the abort marker, on the error path only
            spy.instrument("JETTY12_ASYNC_ABORT")
                .onError(spy.fetchArg("THIS", 0), spy.fetchError(F_EX),
                    spy.get(KEY, "THIS", "_servletChannel", "servletContextRequest", "servletApiRequest"),
                    http.serverAsyncError(KEY, F_EX))
                .include(concat(ee(spy, "HttpOutput", "write", "byte[]", "int", "int"),
                    ee(spy, "HttpOutput", "flush", Spy.SM_NOARGS))));
    }

    /** The method in {@code org.eclipse.jetty.ee10.servlet} and {@code org.eclipse.jetty.ee11.servlet}. */
    private static SpyMatcher[] ee(Spy spy, String cls, String method, String... args) {
        SpyMatcher[] ret = new SpyMatcher[EE.length];
        for (int i = 0; i < EE.length; i++) {
            ret[i] = spy.byMethod(0, "org.eclipse.jetty." + EE[i] + ".servlet." + cls, method, null, args);
        }
        return ret;
    }

    private static SpyMatcher[] concat(SpyMatcher[] a, SpyMatcher[] b) {
        SpyMatcher[] ret = new SpyMatcher[a.length + b.length];
        System.arraycopy(a, 0, ret, 0, a.length);
        System.arraycopy(b, 0, ret, a.length, b.length);
        return ret;
    }
}
