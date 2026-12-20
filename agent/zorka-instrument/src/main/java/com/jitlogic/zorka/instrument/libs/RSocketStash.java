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

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Hand-overs between the {@code rsocket} Probes of one dispatch, owned by one Module instance. The thread stashes are
 * set and taken on one thread: the encoder of a request between its metadata encoding and the subscription of its
 * requester publisher; the responder subscriber between its construction and the dispatch of its payload; the
 * fire-and-forget dispatch of the thread; the first frame of a request while it is being sent. They are cleared
 * where they are taken, at the end of each responder dispatch and when the sending method exits. The encoder stash
 * is set only for an encoder that got no tracing entry of the Module (the others are found by their span id), and
 * stays until the next requester subscribes on the thread when no requester takes it (a metadata push, a setup
 * payload, a request never subscribed): it holds no Span that a later request could take over, as the Span must be
 * open and of the same route. The encoders by injected span id cover a requester that subscribes on another thread (the first requests
 * on a connection that is still being made): there the payload's tracing entry names the encoder.
 */
final class RSocketStash {

    /** At most this many encoders wait for their requester; more clears the map (expired Spans are counted). */
    private static final int MAX_PENDING = 256;

    /** A fire-and-forget dispatch: the key of its Span, and an error its subscriber saw during the dispatch. */
    static final class FireAndForget {
        boolean begun;
        Object error;
    }

    /**
     * The first frame of a request being sent on this thread: its payload, and whether {@code SendUtils} sent it or
     * the error it threw.
     */
    static final class Sending {
        final Object payload;
        boolean sent;
        Object error;

        Sending(Object payload) {
            this.payload = payload;
        }
    }

    final ThreadLocal<Object> encoder = new ThreadLocal<Object>();
    final ThreadLocal<Sending> sending = new ThreadLocal<Sending>();
    final ThreadLocal<Object> subscriber = new ThreadLocal<Object>();
    final ThreadLocal<FireAndForget> fireAndForget = new ThreadLocal<FireAndForget>();

    private final ConcurrentMap<String, Object> injected = new ConcurrentHashMap<String, Object>();

    static <T> T take(ThreadLocal<T> tl) {
        T v = tl.get();
        if (v != null) {
            tl.remove();
        }
        return v;
    }

    void injected(String spanId, Object encoder) {
        if (spanId != null && encoder != null) {
            if (injected.size() >= MAX_PENDING) {
                injected.clear();
            }
            injected.put(spanId, encoder);
        }
    }

    Object takeInjected(String spanId) {
        return spanId != null ? injected.remove(spanId) : null;
    }
}
