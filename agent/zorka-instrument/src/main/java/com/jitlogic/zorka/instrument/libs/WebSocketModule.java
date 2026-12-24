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
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

/**
 * Spring WebSocket, STOMP and Reactor Netty WebSocket servers (Module {@code libs/websocket}, Probe Group
 * {@code websocket}): every inbound message is a {@code websocket} trace on the thread that handles it.
 *
 * <ul>
 *   <li>{@code WEBSOCKET_MESSAGE} (W1): the outermost servlet-stack {@code WebSocketHandler.handleMessage} (guard
 *       {@code websocket.message}); a chain ending in {@code SubProtocolWebSocketHandler} (STOMP) is skipped,
 *       {@code SockJsWebSocketHandler} is resolved through its SockJS session to the app chain. {@code url.path}
 *       (SockJS: without {@code /<server>/<session>/<transport>}), {@code code.function.name} of the innermost
 *       handler; an exception thrown out of it is the error.</li>
 *   <li>{@code WEBSOCKET_MESSAGE_CAUGHT} (W1e): {@code ExceptionWebSocketHandlerDecorator.tryCloseWithError}: the
 *       exception Spring's default decorator caught is the error of the open message trace.</li>
 *   <li>{@code WEBSOCKET_FRAME} (W2): Reactor Netty's {@code WebsocketServerOperations.onInboundNext}: a text,
 *       binary or continuation frame begins a trace with {@code url.path}; it covers the synchronous processing of
 *       that frame only.</li>
 *   <li>{@code WEBSOCKET_STOMP} (W3): {@code SimpAnnotationMethodMessageHandler.handleMatch} (typed and bridge,
 *       guard {@code websocket.stomp}): a {@code @MessageMapping} or {@code @SubscribeMapping} dispatch begins a trace
 *       with {@code messaging.destination.name} and {@code code.function.name} of the handler method.</li>
 *   <li>{@code WEBSOCKET_STOMP_ERROR} (W4): {@code AbstractMethodMessageHandler.processHandlerMethodException}: the
 *       handler method's exception is the error of the open STOMP trace.</li>
 *   <li>{@code WEBSOCKET_UPGRADE} (W5): {@code RequestUpgradeStrategy.upgrade} ends the exchange's WebFlux server
 *       request with status 101: the publisher of the upgrade lasts as long as the session.</li>
 *   <li>{@code WEBSOCKET_SESSION}, {@code WEBSOCKET_REACTIVE_SESSION} (G1): the outermost servlet
 *       {@code afterConnectionEstablished} (guard {@code websocket.session}) and the constructor of Spring's reactive
 *       {@code AbstractWebSocketSession} track the session, weakly, for the gauge
 *       {@code websocket.server.active_sessions} (Zabbix {@code websocket.sessions.value}), which counts the tracked
 *       sessions still open at each collection.</li>
 * </ul>
 *
 * <p>Spring's WebSocket clients call the same handler and session types on the application's side; their sessions are
 * neither traced nor counted ({@link WebSocketSessions}).</p>
 *
 * <p>With {@code tracer = no} only {@code WEBSOCKET_UPGRADE} and the session gauge are registered.</p>
 *
 * <p>Message payloads, headers other than the STOMP destination, close reasons and session ids are never read into
 * a trace; no handler, session or channel is wrapped.</p>
 */
public class WebSocketModule extends AgentModule {

    /** Probe Group of the WebSocket Probes. */
    public static final String GROUP = "websocket";

    /** Re-entry guard: the outermost message callback of a thread (W1, W2). */
    public static final String GUARD_MESSAGE = "websocket.message";

    /** Re-entry guard: the outermost STOMP {@code handleMatch} of a thread (W3: bridge and typed method). */
    public static final String GUARD_STOMP = "websocket.stomp";

    /** Re-entry guard: the outermost {@code afterConnectionEstablished} of a thread (G1). */
    public static final String GUARD_SESSION = "websocket.session";

    private static final String HANDLER = "org.springframework.web.socket.WebSocketHandler";
    private static final String SESSION = "org.springframework.web.socket.WebSocketSession";

    public WebSocketModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group(GROUP);
        Spy spy = ctx.spy();
        Dyn dyn = ctx.dyn();
        HttpModule http = ctx.require(HttpModule.class);

        final GaugeMetric gauge = group.metrics().gauge("websocket.server.active_sessions", "{session}",
            "websocket.sessions");
        final WebSocketSessions sessions = new WebSocketSessions(dyn, ctx.log());
        group.metrics().onCollect(() -> gauge.set(sessions.count()));
        SpyProcessor track = r -> {
            sessions.track(r.get("SESSION"));
            return r;
        };

        group.add(
            spy.instrument("WEBSOCKET_SESSION")
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, HANDLER, "afterConnectionEstablished", "void",
                    SESSION))
                .guard(GUARD_SESSION)
                .onEnter(spy.fetchArg("SESSION", 1), track),

            spy.instrument("WEBSOCKET_REACTIVE_SESSION")
                .include(spy.byMethod(Spy.AC_PROTECTED,
                    "org.springframework.web.reactive.socket.adapter.AbstractWebSocketSession", "<init>", "void"))
                .onReturn(spy.fetchArg("SESSION", 0), track),

            spy.instrument("WEBSOCKET_UPGRADE")
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC,
                    "org.springframework.web.reactive.socket.server.RequestUpgradeStrategy", "upgrade", null,
                    "org.springframework.web.server.ServerWebExchange"))
                .onEnter(spy.fetchArg("EXCHANGE", 1), new WebSocketProcessors.Upgrade(http)));

        if (!tm.traceEnabled()) {
            ctx.log().info("WebSocket message Probes need the tracer (tracer = yes): none registered.");
            return;
        }
        Tracer tracer = ctx.tracer();
        SpyProcessor traceBegin = tracer.begin(TraceTypes.WEBSOCKET, tm.minTraceTime());
        SpyProcessor agentAttrs = tracer.formatAttrs(ctx.agentAttrs());
        // a context of its own, or the message Span leaves the Trace of the Span around it
        SpyProcessor context = tm.dtraceEnabled() ? tracer.injectContext(Tracer.DFK_COMPONENT, null, null) : r -> r;
        SpyProcessor begin = r -> context.process(agentAttrs.process(traceBegin.process(r)));
        WebSocketStash stash = new WebSocketStash();
        WebSocketProcessors.End end = new WebSocketProcessors.End(tracer, stash);

        group.add(
            spy.instrument("WEBSOCKET_MESSAGE")
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, HANDLER, "handleMessage", "void", SESSION,
                    "org.springframework.web.socket.WebSocketMessage"))
                .guard(GUARD_MESSAGE)
                .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg("SESSION", 1),
                    new WebSocketProcessors.Message(dyn, tracer, stash, begin))
                .onReturn(end)
                .onError(spy.fetchError("EX"), end),

            spy.instrument("WEBSOCKET_MESSAGE_CAUGHT")
                .include(spy.byMethod(0, "org.springframework.web.socket.handler.ExceptionWebSocketHandlerDecorator",
                    "tryCloseWithError", "void", SESSION, "java.lang.Throwable"))
                .onEnter(spy.fetchArg("EX", 1), new WebSocketProcessors.Caught(stash, WebSocketStash.MESSAGE)),

            spy.instrument("WEBSOCKET_FRAME")
                .include(spy.byMethod(0, "reactor.netty.http.server.WebsocketServerOperations", "onInboundNext",
                    "void", "io.netty.channel.ChannelHandlerContext", "java.lang.Object"))
                .guard(GUARD_MESSAGE)
                .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg("MSG", 2),
                    new WebSocketProcessors.Frame(dyn, tracer, begin)),

            spy.instrument("WEBSOCKET_STOMP")
                .include(spy.byMethod(Spy.AC_PROTECTED,
                    "org.springframework.messaging.simp.annotation.support.SimpAnnotationMethodMessageHandler",
                    "handleMatch", null))
                .guard(GUARD_STOMP)
                .onEnter(spy.fetchArg("HM", 2), spy.fetchArg("MSG", 4),
                    new WebSocketProcessors.Stomp(dyn, tracer, stash, begin))
                .onReturn(end)
                .onError(spy.fetchError("EX"), end),

            spy.instrument("WEBSOCKET_STOMP_ERROR")
                .include(spy.byMethod(Spy.AC_PROTECTED,
                    "org.springframework.messaging.handler.invocation.AbstractMethodMessageHandler",
                    "processHandlerMethodException", "void", "org.springframework.messaging.handler.HandlerMethod",
                    "java.lang.Exception", "org.springframework.messaging.Message"))
                .onEnter(spy.fetchArg("EX", 2), new WebSocketProcessors.Caught(stash, WebSocketStash.STOMP)));
    }
}
