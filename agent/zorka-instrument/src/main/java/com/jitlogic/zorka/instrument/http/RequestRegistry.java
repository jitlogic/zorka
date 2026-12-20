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

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Server requests by key (an application object: an async context, an exchange), compared by identity and held
 * weakly, bounded in number ({@code tracer.async.max}) and in age ({@code tracer.async.timeout}); the pattern of
 * zorka-core's {@code AsyncTable}, which instrumentation code cannot import.
 * <p>
 * A lookup in an empty registry allocates nothing, so sync requests never pay for it. Only a request whose dispatch
 * has ended (an async request waiting for its terminal event) can expire: one registered longer than the timeout, or
 * one whose async key was collected (it can no longer be ended). An expired request is removed under all its keys
 * and handed to the expiry callback, at lookup or at {@link #sweep()}; the callback may see a request twice. Any
 * other collected key only loses its own entry.
 */
final class RequestRegistry {

    /** Weak key equal to another key of the same referent (by {@code ==}); a cleared key equals only itself. */
    static final class Key extends WeakReference<Object> {

        private final int hash;

        Key(Object referent, ReferenceQueue<Object> queue) {
            super(referent, queue);
            this.hash = System.identityHashCode(referent);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            if (o == this) {
                return true;
            }
            if (!(o instanceof Key)) {
                return false;
            }
            Object referent = get();
            return referent != null && referent == ((Key) o).get();
        }
    }

    private final ConcurrentHashMap<Key, ServerRequest> map = new ConcurrentHashMap<Key, ServerRequest>();
    private final ReferenceQueue<Object> queue = new ReferenceQueue<Object>();
    private final AtomicInteger size = new AtomicInteger();
    private final int max;
    private final long timeoutNanos;
    private final LongSupplier clock;
    private final Consumer<ServerRequest> onExpiry;

    /**
     * @param max          most keys held
     * @param timeoutNanos a request registered longer than this expires (once its dispatch has ended)
     * @param clock        nanosecond time source
     * @param onExpiry     called once per expired request, after its keys are removed
     */
    RequestRegistry(int max, long timeoutNanos, LongSupplier clock, Consumer<ServerRequest> onExpiry) {
        this.max = max;
        this.timeoutNanos = timeoutNanos;
        this.clock = clock;
        this.onExpiry = onExpiry;
    }

    /** @return number of keys held */
    int size() {
        return size.get();
    }

    /**
     * Registers the request under one more key; a key already held (by this or another request) stays as it is.
     *
     * @return true when the key now maps to the request; false for a null key, a key held by another request, or
     * a full registry
     */
    boolean put(Object key, ServerRequest req) {
        if (key == null || req == null) {
            return false;
        }
        drain();
        ServerRequest cur = get(key);
        if (cur != null) {
            return cur == req;
        }
        if (size.incrementAndGet() > max) {
            size.decrementAndGet();
            return false;
        }
        if (req.registered == 0) {
            long now = clock.getAsLong();
            req.registered = now != 0 ? now : 1;
        }
        Key k = new Key(key, queue);
        ServerRequest prev = map.putIfAbsent(k, req);
        if (prev != null) {
            size.decrementAndGet();
            return prev == req;
        }
        req.addKey(k);
        return true;
    }

    /** @return the live request of the key, or null; an expired one is removed and reported */
    ServerRequest get(Object key) {
        if (key == null || map.isEmpty()) {
            return null;
        }
        ServerRequest r = map.get(new Key(key, null));
        if (r != null && expired(r, clock.getAsLong())) {
            expire(r);
            return null;
        }
        return r;
    }

    /** Removes every key of the request. */
    void remove(ServerRequest req) {
        for (Object h : req.takeKeys()) {
            if (map.remove(h, req)) {
                size.decrementAndGet();
            }
        }
    }

    /** Removes collected keys and expired requests. */
    void sweep() {
        drain();
        if (map.isEmpty()) {
            return;
        }
        long now = clock.getAsLong();
        for (Iterator<Map.Entry<Key, ServerRequest>> it = map.entrySet().iterator(); it.hasNext(); ) {
            ServerRequest r = it.next().getValue();
            if (expired(r, now)) {
                expire(r);
            }
        }
    }

    private boolean expired(ServerRequest r, long now) {
        return r.registered != 0 && r.isDispatched() && now - r.registered > timeoutNanos;
    }

    private void expire(ServerRequest r) {
        remove(r);
        onExpiry.accept(r);
    }

    private void drain() {
        Reference<?> ref;
        while ((ref = queue.poll()) != null) {
            ServerRequest r = map.remove(ref);
            if (r != null) {
                size.decrementAndGet();
                r.removeKey(ref);
                // weak references to one referent are cleared together: a null async key means it was collected
                if (r.isDispatched() && r.asyncKey() == null) {
                    expire(r);
                }
            }
        }
    }
}
