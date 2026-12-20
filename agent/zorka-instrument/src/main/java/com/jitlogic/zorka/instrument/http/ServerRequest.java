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

package com.jitlogic.zorka.instrument.http;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * State of one server request, from its begin point to its terminal event and the flush of its Span attributes.
 * <p>
 * Two events finish a request: the terminal event (the sync dispatch's end, or {@code endServer} from any thread),
 * and the end of the dispatch that began it. Each sets its bit under CAS; whichever comes second flushes the
 * buffered attributes, so the flush happens exactly once. The terminal event first claims the request
 * ({@link #CLAIMED}), writes its outcome, then publishes it ({@link #ENDED}): a dispatch end that sees only the
 * claim leaves the flush to the terminal event.
 * <p>
 * Holds its keys only weakly (the registry's key handles, the async key), so that a key held in the registry can
 * still be collected.
 */
final class ServerRequest {

    /** The terminal event's winner is set. */
    static final int CLAIMED = 1;
    /** The terminal event has written status, error and metric. */
    static final int ENDED = 2;
    /** The dispatch that began the request has ended. */
    static final int DISPATCHED = 4;
    /** Attributes were flushed; later ones are dropped. */
    static final int FLUSHED = 8;

    final long start;
    final String method;
    final boolean traced;

    private final AtomicInteger state = new AtomicInteger();
    private volatile Map<String, Object> attrs;

    volatile Object status;
    volatile Object error;
    /** {@code error.type} decided by the terminal event; null for a success. */
    volatile String errorType;
    volatile String route;
    volatile boolean pending;
    private volatile WeakReference<Object> asyncKey;
    /** Clock reading of the registry when the request was first registered under a key; 0 when never. */
    volatile long registered;

    private final List<Object> keys = new ArrayList<Object>(2);

    ServerRequest(long start, String method, boolean traced) {
        this.start = start;
        this.method = method;
        this.traced = traced;
    }

    /** @return true for the one call that claims the terminal event */
    boolean claim() {
        for (;;) {
            int s = state.get();
            if ((s & CLAIMED) != 0) {
                return false;
            }
            if (state.compareAndSet(s, s | CLAIMED)) {
                return true;
            }
        }
    }

    /** Publishes the claimed terminal event; @return true when the dispatch has ended already (flush now) */
    boolean ended() {
        return (setBit(ENDED) & DISPATCHED) != 0;
    }

    /** Marks the end of the dispatch; @return true when the terminal event is published already (flush now) */
    boolean dispatched() {
        return (setBit(DISPATCHED) & ENDED) != 0;
    }

    /** @return true for the one call that may flush */
    boolean startFlush() {
        return (setBit(FLUSHED) & FLUSHED) == 0;
    }

    boolean isClaimed() {
        return (state.get() & CLAIMED) != 0;
    }

    boolean isDispatched() {
        return (state.get() & DISPATCHED) != 0;
    }

    boolean isFlushed() {
        return (state.get() & FLUSHED) != 0;
    }

    private int setBit(int bit) {
        for (;;) {
            int s = state.get();
            if (state.compareAndSet(s, s | bit)) {
                return s;
            }
        }
    }

    /** Buffers an attribute until the flush; dropped after it, or for a null name or value. */
    void attr(String name, Object value) {
        if (name == null || value == null || isFlushed()) {
            return;
        }
        Map<String, Object> m = attrs;
        if (m == null) {
            synchronized (this) {
                m = attrs;
                if (m == null) {
                    m = new ConcurrentHashMap<String, Object>();
                    attrs = m;
                }
            }
        }
        m.put(name, value);
    }

    /** @return buffered attributes (empty when none) */
    Map<String, Object> attrs() {
        Map<String, Object> m = attrs;
        return m != null ? m : Collections.<String, Object>emptyMap();
    }

    void asyncKey(Object key) {
        asyncKey = key != null ? new WeakReference<Object>(key) : null;
    }

    /** @return the key given to {@code serverAsync}, or null (none, or collected) */
    Object asyncKey() {
        WeakReference<Object> r = asyncKey;
        return r != null ? r.get() : null;
    }

    /** Remembers a registry key handle (a weak reference), to remove it at the terminal event. */
    synchronized void addKey(Object handle) {
        keys.add(handle);
    }

    /** Forgets one registry key handle (its referent was collected). */
    synchronized void removeKey(Object handle) {
        keys.remove(handle);
    }

    /** @return the registry key handles held now (a copy) */
    synchronized List<Object> keyHandles() {
        return new ArrayList<Object>(keys);
    }

    /** @return the registry key handles, removed from the request */
    synchronized List<Object> takeKeys() {
        List<Object> ret = new ArrayList<Object>(keys);
        keys.clear();
        return ret;
    }
}
