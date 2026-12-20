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
 * Requests by key (an application object: an async context, an exchange, a client connection), compared by
 * identity and held weakly, bounded in number ({@code tracer.async.max}) and in age ({@code tracer.async.timeout});
 * the pattern of zorka-core's {@code AsyncTable}, which instrumentation code cannot import.
 * <p>
 * A lookup in an empty registry allocates nothing, so sync requests never pay for it. Only an
 * {@linkplain RegistryEntry#expirable() expirable} request can expire: one registered longer than the timeout, or
 * one {@linkplain RegistryEntry#lostWithKey() lost} with a collected key (it can no longer be ended). An expired
 * request is removed under all its keys and handed to the expiry callback, at lookup or at {@link #sweep()}; the
 * callback may see a request twice. Any other collected key only loses its own entry. A full registry first drops
 * its {@linkplain RegistryEntry#evictable() evictable} requests (done ones) before it refuses a new key.
 */
final class RequestRegistry<R extends RegistryEntry> {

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

    private final ConcurrentHashMap<Key, R> map = new ConcurrentHashMap<Key, R>();
    private final ReferenceQueue<Object> queue = new ReferenceQueue<Object>();
    private final AtomicInteger size = new AtomicInteger();
    private final int max;
    private final long timeoutNanos;
    private final LongSupplier clock;
    private final Consumer<R> onExpiry;

    /**
     * @param max          most keys held
     * @param timeoutNanos a request registered longer than this expires (once its dispatch has ended)
     * @param clock        nanosecond time source
     * @param onExpiry     called once per expired request, after its keys are removed
     */
    RequestRegistry(int max, long timeoutNanos, LongSupplier clock, Consumer<R> onExpiry) {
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
    boolean put(Object key, R req) {
        if (key == null || req == null) {
            return false;
        }
        drain();
        R cur = get(key);
        if (cur != null) {
            return cur == req;
        }
        if (!reserve()) {
            return false;
        }
        if (req.registered == 0) {
            long now = clock.getAsLong();
            req.registered = now != 0 ? now : 1;
        }
        Key k = new Key(key, queue);
        R prev = map.putIfAbsent(k, req);
        if (prev != null) {
            size.decrementAndGet();
            return prev == req;
        }
        req.addKey(k);
        return true;
    }

    /** @return the live request of the key, or null; an expired one is removed and reported */
    R get(Object key) {
        if (key == null || map.isEmpty()) {
            return null;
        }
        R r = map.get(new Key(key, null));
        if (r != null && expired(r, clock.getAsLong())) {
            expire(r);
            return null;
        }
        return r;
    }

    /** Removes every key of the request. */
    void remove(R req) {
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
        for (Iterator<Map.Entry<Key, R>> it = map.entrySet().iterator(); it.hasNext(); ) {
            R r = it.next().getValue();
            if (expired(r, now)) {
                expire(r);
            }
        }
    }

    /** @return true when one more key fits (made room by {@link #evict()} if needed); the key is counted */
    private boolean reserve() {
        if (size.incrementAndGet() <= max) {
            return true;
        }
        size.decrementAndGet();
        if (!evict()) {
            return false;
        }
        if (size.incrementAndGet() <= max) {
            return true;
        }
        size.decrementAndGet();
        return false;
    }

    /**
     * Removes every {@linkplain RegistryEntry#evictable() evictable} request (one that is done), without calling the
     * expiry callback.
     *
     * @return true when any key was removed
     */
    private boolean evict() {
        boolean any = false;
        for (R r : map.values()) {
            if (r.evictable() && !r.keyHandles().isEmpty()) {
                remove(r);
                any = true;
            }
        }
        return any;
    }

    private boolean expired(R r, long now) {
        return r.registered != 0 && r.expirable() && now - r.registered > timeoutNanos;
    }

    private void expire(R r) {
        remove(r);
        onExpiry.accept(r);
    }

    private void drain() {
        Reference<?> ref;
        while ((ref = queue.poll()) != null) {
            R r = map.remove(ref);
            if (r != null) {
                size.decrementAndGet();
                r.removeKey(ref);
                if (r.lostWithKey()) {
                    expire(r);
                }
            }
        }
    }
}
