package com.example.websocket;

import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.websocketx.BinaryWebSocketFrame;
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame;
import io.netty.handler.codec.http.websocketx.ContinuationWebSocketFrame;
import io.netty.handler.codec.http.websocketx.PingWebSocketFrame;
import io.netty.handler.codec.http.websocketx.PongWebSocketFrame;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketFrame;
import org.springframework.messaging.handler.HandlerMethod;
import org.springframework.messaging.simp.SimpMessageMappingInfo;
import org.springframework.messaging.simp.annotation.support.SimpAnnotationMethodMessageHandler;
import org.springframework.web.reactive.socket.HandshakeInfo;
import org.springframework.web.reactive.socket.adapter.ReactorNettyWebSocketSession;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ExceptionWebSocketHandlerDecorator;
import org.springframework.web.socket.handler.LoggingWebSocketHandlerDecorator;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.messaging.SubProtocolWebSocketHandler;
import org.springframework.web.socket.sockjs.transport.handler.SockJsWebSocketHandler;
import org.springframework.web.socket.sockjs.transport.session.WebSocketServerSockJsSession;
import reactor.netty.http.server.HttpServerOperations;
import reactor.netty.http.server.WebsocketServerOperations;

import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Entry points of the WebSocket tests (public static, reached through {@code TransformingLoader.call}); arguments and
 * results are JDK types only.
 *
 * <p>Chains of a servlet endpoint, by name: {@code plain} (the echo handler alone), {@code decorated} (two plain
 * decorators around the echo handler), {@code throwing} (two plain decorators around a handler that throws: the
 * exception leaves the chain), {@code spring} / {@code springFailing} (Spring's default chain,
 * {@code Exception…Decorator(Logging…Decorator(app))}, around the echo or the throwing handler), {@code stomp}
 * (Spring's default chain around {@code SubProtocolWebSocketHandler}), {@code stompFailing} (the same, throwing). A {@code sockjs:} prefix serves the chain
 * through the SockJS WebSocket transport ({@code SockJsWebSocketHandler} on the native session), an {@code xhr:}
 * prefix through a SockJS HTTP transport session; a {@code client:} prefix calls it with a session of Spring's
 * {@code WebSocketClient}, a {@code jettyClient:} prefix with a session of Spring 6.0's {@code JettyWebSocketClient}
 * ({@link JettyClientSession}: no handshake headers).</p>
 */
public final class WebSocketScenarios {

    private WebSocketScenarios() {
    }

    private static WebSocketHandler app(String chain, List<Object> seen, List<String> frames) {
        switch (chain) {
            case "plain":
                return new EchoHandler(seen);
            case "decorated":
                return new WebSocketHandlerDecorator(new LoggingWebSocketHandlerDecorator(new EchoHandler(seen)));
            case "throwing":
                return new WebSocketHandlerDecorator(new LoggingWebSocketHandlerDecorator(new FailingHandler()));
            case "spring":
                return spring(new EchoHandler(seen));
            case "springFailing":
                return spring(new FailingHandler());
            case "stomp":
                return spring(SubProtocolWebSocketHandler.into(frames));
            case "stompFailing":
                return spring(new SubProtocolWebSocketHandler(f -> {
                    throw new IllegalArgumentException("boom");
                }));
            case "hostileDecorator":
                return new Hostile.Decorator(new EchoHandler(seen));
            case "hostileFailing":
                return new Hostile.Decorator(new FailingHandler());
            default:
                throw new IllegalArgumentException(chain);
        }
    }

    private static WebSocketHandler spring(WebSocketHandler app) {
        return new ExceptionWebSocketHandlerDecorator(new LoggingWebSocketHandlerDecorator(app));
    }

    /** An endpoint: the outermost handler the container calls, and the session it calls it with. */
    private static final class Endpoint {
        final WebSocketHandler handler;
        final WebSocketSession session;
        final XhrSockJsSession xhr;

        Endpoint(WebSocketHandler handler, WebSocketSession session, XhrSockJsSession xhr) {
            this.handler = handler;
            this.session = session;
            this.xhr = xhr;
        }

        void connect() throws Exception {
            if (xhr != null) {
                xhr.delegateConnectionEstablished();
            } else {
                handler.afterConnectionEstablished(session);
            }
        }

        void message(String payload) throws Exception {
            if (xhr != null) {
                xhr.delegateMessages(payload);
            } else {
                handler.handleMessage(session, new TextMessage(payload));
            }
        }
    }

    private static Endpoint endpoint(String chain, String uri, List<Object> seen, List<String> frames) {
        if (chain.startsWith("sockjs:")) {
            WebSocketServerSockJsSession sockJs = new WebSocketServerSockJsSession("abc",
                app(chain.substring(7), seen, frames));
            return new Endpoint(new SockJsWebSocketHandler(sockJs), new FakeSession(uri), null);
        }
        if (chain.startsWith("xhr:")) {
            XhrSockJsSession xhr = new XhrSockJsSession(uri, app(chain.substring(4), seen, frames));
            return new Endpoint(null, xhr, xhr);
        }
        if (chain.startsWith("client:")) {
            return new Endpoint(app(chain.substring(7), seen, frames), new FakeSession(uri, true), null);
        }
        if (chain.startsWith("jettyClient:")) {
            return new Endpoint(app(chain.substring(12), seen, frames), new JettyClientSession(uri), null);
        }
        if (chain.startsWith("hostileSession:")) {
            return new Endpoint(app(chain.substring(15), seen, frames), new Hostile.Session(uri), null);
        }
        return new Endpoint(app(chain, seen, frames), new FakeSession(uri), null);
    }

    /**
     * Opens a session on the chain, sends each payload as one message ({@code sockjs:}: one SockJS frame each) and
     * closes the session.
     *
     * @return {@code seen} (payloads the echo handler got), {@code frames} (STOMP frames handed on), {@code thrown}
     *         (class name of the exception that left the container's call, or none), {@code open} (the session
     *         before the close)
     */
    public static Map<String, Object> messages(String chain, String uri, List<String> payloads)
        throws Exception {
        List<Object> seen = new ArrayList<Object>();
        List<String> frames = new ArrayList<String>();
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        Endpoint e = endpoint(chain, uri, seen, frames);
        try {
            e.connect();
            for (String p : payloads) {
                e.message(p);
            }
        } catch (Exception ex) {
            result.put("thrown", ex.getClass().getName());
        }
        result.put("seen", seen);
        result.put("frames", frames);
        result.put("open", e.session.isOpen());
        e.session.close();
        return result;
    }

    /** Opens a session on the chain; @return the native session (the handle for {@link #close}) */
    public static Object connect(String chain, String uri) throws Exception {
        Endpoint e = endpoint(chain, uri, new ArrayList<Object>(), new ArrayList<String>());
        e.connect();
        return e.session;
    }

    /** A Reactor Netty reactive session on the URI (its adapter constructor runs once). */
    public static Object reactiveSession(String uri) {
        return new ReactorNettyWebSocketSession(null, null,
            new HandshakeInfo(URI.create(uri), new InetSocketAddress("127.0.0.1", 50000)), null);
    }

    /** The session {@code ReactorNettyWebSocketClient} opens to the URI. */
    public static Object reactiveClientSession(String uri) {
        return new ReactorNettyWebSocketSession(null, null, new HandshakeInfo(URI.create(uri)), null);
    }

    /** A reactive session whose open state cannot be read. */
    public static Object hostileReactiveSession(String uri) {
        return new Hostile.ReactiveSession(uri);
    }

    /** Closes a session returned by {@link #connect} or {@link #reactiveSession}. */
    public static void close(Object session) throws Exception {
        if (session instanceof ReactorNettyWebSocketSession) {
            ((ReactorNettyWebSocketSession) session).close();
        } else {
            ((WebSocketSession) session).close();
        }
    }

    /**
     * Frames ({@code text}, {@code binary}, {@code continuation}, {@code close}, {@code ping}, {@code pong}) arrive on
     * an upgraded Reactor Netty WebSocket of the URI.
     *
     * @return {@code delivered} (texts of the frames the session's receiver got), {@code closed}
     */
    public static Map<String, Object> frames(String uri, List<String> kinds) {
        return frames(uri, kinds, false);
    }

    /** {@link #frames(String, List)}, with operations whose URI cannot be read when {@code hostile}. */
    public static Map<String, Object> frames(String uri, List<String> kinds, boolean hostile) {
        WsChannel ch = new WsChannel();
        HttpServerOperations http = HttpServerOperations.create(ch, null,
            new HttpRequest("GET", uri, new HttpHeaders(Collections.<String, String>emptyMap())),
            new InetSocketAddress("127.0.0.1", 50000));
        final List<Object> delivered = new ArrayList<Object>();
        java.util.function.Consumer<Object> receiver = f -> delivered.add(((WebSocketFrame) f).text());
        WebsocketServerOperations ws = hostile ? new Hostile.Operations(http, receiver)
            : new WebsocketServerOperations(http, receiver);
        for (String k : kinds) {
            ws.onInboundNext(ch, frame(k));
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("delivered", delivered);
        result.put("closed", ws.isClosed());
        return result;
    }

    private static WebSocketFrame frame(String kind) {
        switch (kind) {
            case "text":
                return new TextWebSocketFrame(kind);
            case "binary":
                return new BinaryWebSocketFrame(kind);
            case "continuation":
                return new ContinuationWebSocketFrame(kind);
            case "close":
                return new CloseWebSocketFrame(kind);
            case "ping":
                return new PingWebSocketFrame(kind);
            case "pong":
                return new PongWebSocketFrame(kind);
            default:
                throw new IllegalArgumentException(kind);
        }
    }

    /** {@code processHandlerMethodException} called outside any dispatch (a plain method of the handler). */
    public static Map<String, Object> processException() throws Exception {
        new SimpAnnotationMethodMessageHandler() {
            void run() throws Exception {
                processHandlerMethodException(new HandlerMethod(new GreetingController(),
                    GreetingController.class.getMethod("boom", Object.class)), new IllegalStateException("x"),
                    new StompMessage("x", new HashMap<String, Object>()));
            }
        }.run();
        return new LinkedHashMap<String, Object>();
    }

    /**
     * Dispatches one STOMP SEND to {@code destination} to the {@code GreetingController} method {@code method}
     * ({@code greet} or {@code boom}) through Spring's {@code handleMatch}.
     *
     * @return {@code handled}: class names of the exceptions handed to {@code processHandlerMethodException}
     */
    public static Map<String, Object> stomp(String destination, String method, Object payload) throws Exception {
        return stomp(destination, method, payload, false);
    }

    /** {@link #stomp(String, String, Object)}, with a handler method whose bean type cannot be read when hostile. */
    public static Map<String, Object> stomp(String destination, String method, Object payload, boolean hostile)
        throws Exception {
        SimpAnnotationMethodMessageHandler handler = new SimpAnnotationMethodMessageHandler();
        Method m = GreetingController.class.getMethod(method, Object.class);
        HandlerMethod hm = hostile ? new Hostile.Method1(new GreetingController(), m)
            : new HandlerMethod(new GreetingController(), m);
        Map<String, Object> headers = new HashMap<String, Object>();
        headers.put("simpDestination", destination);
        headers.put("simpSessionId", "session-1");
        handler.handleMessage(new SimpMessageMappingInfo(destination), hm, new StompMessage(payload, headers));
        List<String> handled = new ArrayList<String>();
        for (Exception e : handler.handled) {
            handled.add(e.getClass().getName());
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("handled", handled);
        return result;
    }
}
