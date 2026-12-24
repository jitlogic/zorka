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
import com.jitlogic.zorka.api.ModuleLog;

import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The open WebSocket sessions of {@code websocket.server.active_sessions}: a session is tracked weakly when it opens
 * (nothing is read on the application thread); each collection drops collected sessions and those whose
 * {@code isOpen()} is not true, and counts the rest. Spring's WebSocket clients use the same session and handler types:
 * their sessions are recognised at the first collection after they opened, and dropped. At most {@link #MAX} sessions are tracked at once; further ones
 * are not counted (one warning).
 */
final class WebSocketSessions {

    /** Spring's base class of every reactive session, server or client. */
    static final String REACTIVE_SESSION =
        "org.springframework.web.reactive.socket.adapter.AbstractWebSocketSession";

    /** Most sessions tracked at once. */
    static final int MAX = 100000;

    private final Dyn dyn;
    private final ModuleLog log;
    private final ConcurrentLinkedQueue<Ref> sessions = new ConcurrentLinkedQueue<Ref>();
    private final AtomicInteger size = new AtomicInteger();
    private final AtomicBoolean warned = new AtomicBoolean();

    /** A tracked session. */
    private static final class Ref extends WeakReference<Object> {
        /** Known to be a server's session (collector thread only). */
        boolean server;

        Ref(Object session) {
            super(session);
        }
    }

    WebSocketSessions(Dyn dyn, ModuleLog log) {
        this.dyn = dyn;
        this.log = log;
    }

    /** A session opened (application thread): tracked unless the cap is reached. */
    void track(Object session) {
        if (session == null) {
            return;
        }
        if (size.incrementAndGet() > MAX) {
            size.decrementAndGet();
            if (warned.compareAndSet(false, true)) {
                log.warn("More than " + MAX + " open WebSocket sessions: further ones are not counted in "
                    + "websocket.server.active_sessions.");
            }
            return;
        }
        sessions.add(new Ref(session));
    }

    /** Collector thread: drops closed, collected and client sessions; @return the number of open ones */
    int count() {
        int n = 0;
        for (Iterator<Ref> it = sessions.iterator(); it.hasNext(); ) {
            Ref ref = it.next();
            Object s = ref.get();
            if (s != null && Boolean.TRUE.equals(dyn.call(s, "isOpen")) && (ref.server || !isClient(s))) {
                ref.server = true;
                n++;
            } else {
                it.remove();
                size.decrementAndGet();
            }
        }
        return n;
    }

    private boolean isClient(Object session) {
        if (WebSocketProcessors.extendsClass(session.getClass(), REACTIVE_SESSION)) {
            return isReactiveClient(session);
        }
        return isServletClient(dyn, session);
    }

    /** The server's {@code HandshakeInfo} has the request's remote address, a client's has none. */
    private boolean isReactiveClient(Object session) {
        Object info = dyn.call(session, "getHandshakeInfo");
        return info != null && dyn.call(info, "getRemoteAddress") == null;
    }

    /**
     * The client test of any servlet-stack session, server's or client's. The handshake headers of a server's session
     * are those of the upgrade request, where {@code Sec-WebSocket-Version} is mandatory; a client's are those the
     * application gave, from which Spring removes that header (Jetty's client sessions too: Jetty 11 gives them no
     * header map, and the headers are then empty). A server's SockJS session is never a client's: an HTTP transport's
     * headers are those of a plain request.
     *
     * @param session a servlet-stack {@code WebSocketSession}, or null (false)
     * @return true for a session of a client, false for a server's session, a SockJS session or null
     */
    static boolean isServletClient(Dyn dyn, Object session) {
        if (session == null
            || WebSocketProcessors.extendsClass(session.getClass(), WebSocketProcessors.SOCKJS_SESSION)) {
            return false;
        }
        Object headers = dyn.call(session, "getHandshakeHeaders");
        return headers != null && dyn.call(headers, "getFirst", "Sec-WebSocket-Version") == null;
    }
}
