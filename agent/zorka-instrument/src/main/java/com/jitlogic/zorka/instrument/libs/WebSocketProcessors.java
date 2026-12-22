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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.http.HttpModule;

import java.net.URI;
import java.util.Map;

/**
 * The processors of {@link WebSocketModule} that are not tracer or Spy processors. None of them throws. The entry
 * processors that decide themselves whether to trace get the tracer's own begin processors as {@code begin}.
 */
final class WebSocketProcessors {

    static final String URL_PATH = "url.path";
    static final String FUNCTION = "code.function.name";
    static final String DESTINATION = "messaging.destination.name";
    static final String ERROR_TYPE = "error.type";

    /** Record field: the {@link WebSocketStash.Open} of a trace the entry processor began. */
    static final String OPEN = "WS_OPEN";

    static final String DECORATOR = "org.springframework.web.socket.handler.WebSocketHandlerDecorator";
    static final String SUB_PROTOCOL = "org.springframework.web.socket.messaging.SubProtocolWebSocketHandler";
    static final String SOCKJS_HANDLER =
        "org.springframework.web.socket.sockjs.transport.handler.SockJsWebSocketHandler";
    static final String SOCKJS_SESSION = "org.springframework.web.socket.sockjs.transport.session.AbstractSockJsSession";

    private static final String[] DATA_FRAMES = {
        "io.netty.handler.codec.http.websocketx.TextWebSocketFrame",
        "io.netty.handler.codec.http.websocketx.BinaryWebSocketFrame",
        "io.netty.handler.codec.http.websocketx.ContinuationWebSocketFrame"};

    private WebSocketProcessors() {
    }

    /**
     * W1 entry, outermost {@code WebSocketHandler.handleMessage} ({@code THIS}, {@code SESSION}): resolves the
     * innermost handler (through {@code SockJsWebSocketHandler}'s SockJS session, then {@code getLastHandler()}),
     * skips a STOMP chain and a session of Spring's WebSocket clients, else begins the {@code websocket} trace with
     * {@code url.path} and {@code code.function.name}.
     */
    static final class Message implements SpyProcessor {
        private final Dyn dyn;
        private final Tracer tracer;
        private final WebSocketStash stash;
        private final SpyProcessor begin;

        Message(Dyn dyn, Tracer tracer, WebSocketStash stash, SpyProcessor begin) {
            this.dyn = dyn;
            this.tracer = tracer;
            this.stash = stash;
            this.begin = begin;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object handler = r.get("THIS");
            Object session = r.get("SESSION");
            if (handler == null) {
                return r;
            }
            boolean sockJs = false;
            if (SOCKJS_HANDLER.equals(handler.getClass().getName())) {
                Object sockJsSession = dyn.field(handler, "sockJsSession");
                handler = sockJsSession != null ? dyn.field(sockJsSession, "handler") : null;
                if (handler == null) {
                    return r;
                }
                sockJs = true;
            } else if (session != null && extendsClass(session.getClass(), SOCKJS_SESSION)) {
                sockJs = true;
            }
            Object last = handler;
            if (extendsClass(handler.getClass(), DECORATOR)) {
                Object h = dyn.call(handler, "getLastHandler");
                if (h != null) {
                    last = h;
                }
            }
            String cls = last.getClass().getName();
            if (SUB_PROTOCOL.equals(cls) || !sockJs && WebSocketSessions.isServletClient(dyn, session)) {
                return r;
            }
            begin.process(r);
            r.put(OPEN, stash.push(WebSocketStash.MESSAGE));
            String path = path(dyn.call(session, "getUri"), sockJs);
            if (path != null) {
                tracer.newAttr(URL_PATH, path);
            }
            tracer.newAttr(FUNCTION, cls + ".handleMessage");
            return r;
        }
    }

    /**
     * W2 entry, {@code WebsocketServerOperations.onInboundNext} ({@code THIS}, {@code MSG}): a data frame begins the
     * {@code websocket} trace with {@code url.path} (the operations' {@code uri()} up to {@code ?}).
     */
    static final class Frame implements SpyProcessor {
        private final Dyn dyn;
        private final Tracer tracer;
        private final SpyProcessor begin;

        Frame(Dyn dyn, Tracer tracer, SpyProcessor begin) {
            this.dyn = dyn;
            this.tracer = tracer;
            this.begin = begin;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object msg = r.get("MSG");
            if (msg == null || !isDataFrame(msg.getClass())) {
                return r;
            }
            begin.process(r);
            Object uri = dyn.call(r.get("THIS"), "uri");
            if (uri instanceof String) {
                String s = (String) uri;
                int q = s.indexOf('?');
                tracer.newAttr(URL_PATH, q >= 0 ? s.substring(0, q) : s);
            }
            return r;
        }
    }

    /**
     * W3 entry, outermost {@code SimpAnnotationMethodMessageHandler.handleMatch} ({@code HM}, {@code MSG}): begins the
     * {@code websocket} trace with {@code messaging.destination.name} (header {@code simpDestination}) and
     * {@code code.function.name} (bean type and method of the handler method).
     */
    static final class Stomp implements SpyProcessor {
        private final Dyn dyn;
        private final Tracer tracer;
        private final WebSocketStash stash;
        private final SpyProcessor begin;

        Stomp(Dyn dyn, Tracer tracer, WebSocketStash stash, SpyProcessor begin) {
            this.dyn = dyn;
            this.tracer = tracer;
            this.stash = stash;
            this.begin = begin;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            begin.process(r);
            r.put(OPEN, stash.push(WebSocketStash.STOMP));
            Object headers = dyn.call(r.get("MSG"), "getHeaders");
            Object dest = null;
            if (headers instanceof Map) {
                try {
                    dest = ((Map<?, ?>) headers).get("simpDestination");
                } catch (RuntimeException e) {
                    dest = null;
                }
            }
            if (dest instanceof String) {
                tracer.newAttr(DESTINATION, dest);
            }
            Object hm = r.get("HM");
            Object type = dyn.call(hm, "getBeanType");
            Object method = dyn.call(hm, "getMethod");
            if (type instanceof Class && method instanceof java.lang.reflect.Method) {
                tracer.newAttr(FUNCTION, ((Class<?>) type).getName() + "." + ((java.lang.reflect.Method) method).getName());
            }
            return r;
        }
    }

    /**
     * W5 entry, {@code RequestUpgradeStrategy.upgrade} ({@code EXCHANGE}): the handshake is over, so the exchange's
     * server request ends with status 101 (HTTP-CORE's terminal-event guard: at most once).
     */
    static final class Upgrade implements SpyProcessor {
        private final HttpModule http;

        Upgrade(HttpModule http) {
            this.http = http;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object exchange = r.get("EXCHANGE");
            if (exchange != null) {
                Object key = http.webExchange(exchange);
                if (key != null) {
                    http.endServer(key, 101, null);
                }
            }
            return r;
        }
    }

    /**
     * W1e, {@code ExceptionWebSocketHandlerDecorator.tryCloseWithError} entry, and W4,
     * {@code processHandlerMethodException} entry ({@code EX}): the exception Spring caught is the error of the
     * thread's open trace of the given kind (message or STOMP dispatch), if it has none yet.
     */
    static final class Caught implements SpyProcessor {
        private final WebSocketStash stash;
        private final int kind;

        Caught(WebSocketStash stash, int kind) {
            this.stash = stash;
            this.kind = kind;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object ex = r.get("EX");
            if (ex instanceof Throwable) {
                stash.error(kind, ex.getClass().getName());
            }
            return r;
        }
    }

    /**
     * Exit (return or error, {@code EX}) of a Probe whose entry began a trace ({@link #OPEN}): an exception thrown
     * out of it is the error unless a nested Probe recorded one; the error goes to the trace's root.
     */
    static final class End implements SpyProcessor {
        private final Tracer tracer;
        private final WebSocketStash stash;

        End(Tracer tracer, WebSocketStash stash) {
            this.tracer = tracer;
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object o = r.get(OPEN);
            if (!(o instanceof WebSocketStash.Open)) {
                return r;
            }
            WebSocketStash.Open open = (WebSocketStash.Open) o;
            stash.pop(open);
            Object ex = r.get("EX");
            String error = open.error != null ? open.error : ex instanceof Throwable ? ex.getClass().getName() : null;
            if (error != null) {
                tracer.newAttr(ERROR_TYPE, error);
                tracer.newFlags(Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK);
            }
            return r;
        }
    }

    /**
     * @return the path of a {@link URI}; with {@code sockJs}, without its last three segments
     *         ({@code /<server>/<session>/<transport>}); null for anything else
     */
    static String path(Object uri, boolean sockJs) {
        if (!(uri instanceof URI)) {
            return null;
        }
        String p = ((URI) uri).getRawPath();
        if (p == null || !sockJs) {
            return p;
        }
        int end = p.length();
        for (int i = 0; i < 3; i++) {
            end = p.lastIndexOf('/', end - 1);
            if (end < 0) {
                return null;
            }
        }
        return end == 0 ? "/" : p.substring(0, end);
    }

    static boolean isDataFrame(Class<?> c) {
        for (String d : DATA_FRAMES) {
            if (extendsClass(c, d)) {
                return true;
            }
        }
        return false;
    }

    static boolean extendsClass(Class<?> c, String name) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            if (name.equals(k.getName())) {
                return true;
            }
        }
        return false;
    }
}
