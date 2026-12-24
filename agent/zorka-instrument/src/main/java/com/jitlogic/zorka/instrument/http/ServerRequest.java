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

import com.jitlogic.zorka.api.CallMetric;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicIntegerFieldUpdater;
import java.util.function.BiConsumer;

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
final class ServerRequest extends RegistryEntry {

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

    private static final AtomicIntegerFieldUpdater<ServerRequest> STATE =
        AtomicIntegerFieldUpdater.newUpdater(ServerRequest.class, "state");

    private volatile int state;
    /** Buffered attributes, name and value alternating; null when none. Replaced under the lock, never changed. */
    private volatile Object[] attrs;

    volatile Object status;
    volatile Object error;
    /** An exception a framework's error handler saw; the error only when the response status is 500+ or none. */
    volatile Object errorCandidate;
    /** {@code error.type} decided by the terminal event; null for a success. */
    volatile String errorType;
    volatile String route;
    volatile boolean pending;
    /** The container's timeout marker fired for the request (servlet async). */
    volatile boolean timedOut;
    /** The connection closed before the request ended (the abort marker without an error). */
    volatile boolean aborted;
    /** Kept open past a first dispatch that threw, for the container's error dispatch (no async request). */
    volatile boolean errorPending;
    /** Extra call metric the terminal event records ({@code HttpModule.serverMetric}); null when none. */
    volatile Metric metric;
    private volatile WeakReference<Object> asyncKey;
    /** Stream state of a streaming response (STREAMING); null for an ordinary response. */
    volatile HttpStream stream;
    /**
     * An ended stream request that was pending servlet async: the claimed request stays under its async key, so the
     * container's redispatch of it begins nothing (STREAMING, Decisions 13 and 14). Released by the container's
     * terminal hook after an earlier end, a dispatch that is no redispatch (a recycled key), the key-reuse guard,
     * eviction, a collected key or {@code tracer.async.timeout} counted from the stream's end.
     */
    volatile boolean lingering;
    /**
     * Pending servlet async (a container hook registered the async key): the container may redispatch the request,
     * so an ended stream request lingers. Not set for a request begun async ({@code serverBeginAsync}: WebFlux),
     * which no container redispatches (Decision 14).
     */
    volatile boolean containerAsync;

    /** A call metric with its label values: one object, so a replacement is seen whole. */
    static final class Metric {
        final CallMetric metric;
        final String[] labelValues;

        Metric(CallMetric metric, String[] labelValues) {
            this.metric = metric;
            this.labelValues = labelValues;
        }
    }

    ServerRequest(long start, String method, boolean traced) {
        this.start = start;
        this.method = method;
        this.traced = traced;
    }

    /** @return true for the one call that claims the terminal event */
    boolean claim() {
        for (;;) {
            int s = state;
            if ((s & CLAIMED) != 0) {
                return false;
            }
            if (STATE.compareAndSet(this, s, s | CLAIMED)) {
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
        return (state & CLAIMED) != 0;
    }

    boolean isDispatched() {
        return (state & DISPATCHED) != 0;
    }

    boolean isFlushed() {
        return (state & FLUSHED) != 0;
    }

    private int setBit(int bit) {
        for (;;) {
            int s = state;
            if (STATE.compareAndSet(this, s, s | bit)) {
                return s;
            }
        }
    }

    /** Buffers an attribute until the flush; dropped after it, or for a null name or value. */
    void attr(String name, Object value) {
        if (name == null || value == null || isFlushed()) {
            return;
        }
        synchronized (this) {
            Object[] old = attrs;
            int len = old != null ? old.length : 0;
            int i = 0;
            while (i < len && !name.equals(old[i])) {
                i += 2;
            }
            Object[] a = old == null ? new Object[2] : Arrays.copyOf(old, Math.max(len, i + 2));
            a[i] = name;
            a[i + 1] = value;
            attrs = a;
        }
    }

    /** @return the value buffered now for an attribute, or null */
    Object attr(String name) {
        Object[] a = attrs;
        for (int i = 0; a != null && i < a.length; i += 2) {
            if (name.equals(a[i])) {
                return a[i + 1];
            }
        }
        return null;
    }

    /** Passes on the attributes buffered now, in the order they were first set. */
    void forEachAttr(BiConsumer<String, Object> action) {
        Object[] a = attrs;
        for (int i = 0; a != null && i < a.length; i += 2) {
            action.accept((String) a[i], a[i + 1]);
        }
    }

    void asyncKey(Object key) {
        asyncKey = key != null ? new WeakReference<Object>(key) : null;
    }

    /** @return the key given to {@code serverAsync}, or null (none, or collected) */
    Object asyncKey() {
        WeakReference<Object> r = asyncKey;
        return r != null ? r.get() : null;
    }

    /** A lingering request has ended: a full registry drops it first. */
    @Override
    boolean evictable() {
        return lingering && isClaimed();
    }

    @Override
    boolean expirable() {
        return isDispatched();
    }

    @Override
    boolean lostWithKey() {
        // weak references to one referent are cleared together: a null async key means it was collected
        return isDispatched() && asyncKey() == null;
    }
}
