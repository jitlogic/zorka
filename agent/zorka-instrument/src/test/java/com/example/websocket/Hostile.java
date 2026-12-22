package com.example.websocket;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.springframework.messaging.handler.HandlerMethod;
import org.springframework.web.reactive.socket.HandshakeInfo;
import org.springframework.web.reactive.socket.adapter.ReactorNettyWebSocketSession;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import reactor.netty.http.server.HttpServerOperations;
import reactor.netty.http.server.WebsocketServerOperations;

import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.function.Consumer;

/** Application objects that fail every access only the Probes make. */
public final class Hostile {

    private Hostile() {
    }

    /** A session whose URI cannot be read. */
    public static final class Session extends FakeSession {
        public Session(String uri) {
            super(uri);
        }

        @Override
        public URI getUri() {
            throw new InjectedFault("Session.getUri");
        }
    }

    /** A decorator whose innermost handler cannot be read. */
    public static final class Decorator extends WebSocketHandlerDecorator {
        public Decorator(WebSocketHandler delegate) {
            super(delegate);
        }

        @Override
        public WebSocketHandler getLastHandler() {
            throw new InjectedFault("Decorator.getLastHandler");
        }
    }

    /** A handler method whose bean type cannot be read. */
    public static final class Method1 extends HandlerMethod {
        public Method1(Object bean, Method method) {
            super(bean, method);
        }

        @Override
        public Class<?> getBeanType() {
            throw new InjectedFault("HandlerMethod.getBeanType");
        }
    }

    /** WebSocket operations whose URI cannot be read. */
    public static final class Operations extends WebsocketServerOperations {
        public Operations(HttpServerOperations replaced, Consumer<Object> receiver) {
            super(replaced, receiver);
        }

        @Override
        public String uri() {
            throw new InjectedFault("Operations.uri");
        }
    }

    /** A reactive session whose open state cannot be read. */
    public static final class ReactiveSession extends ReactorNettyWebSocketSession {
        public ReactiveSession(String uri) {
            super(null, null, new HandshakeInfo(URI.create(uri), new InetSocketAddress("127.0.0.1", 50000)), null);
        }

        @Override
        public boolean isOpen() {
            throw new InjectedFault("ReactiveSession.isOpen");
        }
    }
}
