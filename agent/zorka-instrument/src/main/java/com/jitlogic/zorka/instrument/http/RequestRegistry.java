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
 * identity and held weakly, bounded in number ({@code tracer.async.max}) and in age ({@code tracer.async.timeout},
 * or the entry's own longer limit, {@link RegistryEntry#maxAge}); the pattern of zorka-core's {@code AsyncTable},
 * which instrumentation code cannot import.
 * <p>
 * A lookup in an empty registry allocates nothing, so sync requests never pay for it. Only an
 * {@linkplain RegistryEntry#expirable() expirable} request can expire: one registered longer than its limit, or
 * one {@linkplain RegistryEntry#lostWithKey() lost} with a collected key (it can no longer be ended). An expired
 * request is removed under all its keys and handed to the expiry callback, at lookup or at {@link #sweep()}; the
 * callback may see a request twice. Any other collected key only loses its own entry. A full registry first drops
 * its {@linkplain RegistryEntry#evictable() evictable} requests (done ones) before it refuses a new key; when that made
 * little room, it refuses new keys that do not fit without another scan for {@link #SCAN_PAUSE_NANOS}.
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

    /**
     * A key to look up by, never stored: equal to the stored {@link Key} of its referent. The map calls {@code equals}
     * of the object it is asked for, so {@link Key} need not know this class. Strong, as it lives for one lookup only:
     * a {@code WeakReference} per lookup is work for the garbage collector.
     */
    private static final class Lookup {

        private final Object referent;

        Lookup(Object referent) {
            this.referent = referent;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(referent);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key && ((Key) o).get() == referent;
        }
    }

    /** How long a full registry refuses new keys without a scan, after a scan that made little room (50 ms). */
    static final long SCAN_PAUSE_NANOS = 50000000L;

    /** By {@link Key}; {@code Object}, so that it can be asked by a {@link Lookup}. */
    private final ConcurrentHashMap<Object, R> map = new ConcurrentHashMap<Object, R>();
    private final ReferenceQueue<Object> queue = new ReferenceQueue<Object>();
    private final AtomicInteger size = new AtomicInteger();
    private final int max;
    private final long timeoutNanos;
    private final LongSupplier clock;
    private final Consumer<R> onExpiry;
    /** Run when a key does not fit (the registry is full); may be null. */
    private final Runnable onOverflow;
    /** Clock reading before which a full registry is not scanned again. */
    private volatile long nextScan;

    /**
     * @param max          most keys held
     * @param timeoutNanos a request registered longer than this expires (once its dispatch has ended), unless it has a
     *                     limit of its own
     * @param clock        nanosecond time source
     * @param onExpiry     called once per expired request, after its keys are removed
     */
    RequestRegistry(int max, long timeoutNanos, LongSupplier clock, Consumer<R> onExpiry) {
        this(max, timeoutNanos, clock, onExpiry, null);
    }

    /**
     * @param onOverflow run once per key that did not fit in a full registry (null: none)
     */
    RequestRegistry(int max, long timeoutNanos, LongSupplier clock, Consumer<R> onExpiry, Runnable onOverflow) {
        this.max = max;
        this.timeoutNanos = timeoutNanos;
        this.clock = clock;
        this.onExpiry = onExpiry;
        this.onOverflow = onOverflow;
        this.nextScan = clock.getAsLong();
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
            if (onOverflow != null) {
                onOverflow.run();
            }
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
        // size, not map.isEmpty(): it counts a key before the key is in the map, while the map's own count lags behind,
        // so the loser of a racing put would miss the winner
        if (key == null || size.get() == 0) {
            return null;
        }
        R r = map.get(new Lookup(key));
        if (r != null && expired(r, clock.getAsLong())) {
            expire(r);
            return null;
        }
        return r;
    }

    /**
     * Moves a key from one request to another, atomically for lookups.
     *
     * @return true when the key was held by {@code from} and now maps to {@code to}
     */
    boolean replace(Object key, R from, R to) {
        if (to.registered == 0) {
            to.registered = from.registered;
        }
        for (Object h : from.keyHandles()) {
            if (key != null && ((Key) h).get() == key && map.replace(h, from, to)) {
                from.removeKey(h);
                to.addKey(h);
                return true;
            }
        }
        return false;
    }

    /** Counts the request's age from now, by the registry's timeout: drops a limit of its own. */
    void restamp(R r) {
        long now = clock.getAsLong();
        // in this order, and expired() reads them the other way round: a concurrent sweep never sees the default
        // limit together with the old registration time
        r.registered = now != 0 ? now : 1;
        r.maxAge = 0;
    }

    /** Removes every key of the request. */
    void remove(R req) {
        for (Object h : req.takeKeys()) {
            if (map.remove(h, req)) {
                size.decrementAndGet();
            }
        }
    }

    /** Removes every key of the request but {@code keep} (compared by identity). */
    void removeExcept(R req, Object keep) {
        for (Object h : req.keyHandles()) {
            if (keep != null && ((Key) h).get() == keep) {
                continue;
            }
            if (map.remove(h, req)) {
                size.decrementAndGet();
            }
            req.removeKey(h);
        }
    }

    /** Removes collected keys and expired requests. */
    void sweep() {
        drain();
        if (map.isEmpty()) {
            return;
        }
        long now = clock.getAsLong();
        for (Iterator<Map.Entry<Object, R>> it = map.entrySet().iterator(); it.hasNext(); ) {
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
     * expiry callback. A scan that leaves at most 1/16 of the registry free is not repeated for
     * {@link #SCAN_PAUSE_NANOS}: a table full of open requests must not cost every new key a scan.
     *
     * @return true when any key was removed
     */
    private boolean evict() {
        if (clock.getAsLong() - nextScan < 0) {
            return false;
        }
        boolean any = false;
        for (R r : map.values()) {
            if (r.evictable() && r.hasKeys()) {
                remove(r);
                any = true;
            }
        }
        if (max - size.get() <= max / 16) {
            nextScan = clock.getAsLong() + SCAN_PAUSE_NANOS;
        }
        return any;
    }

    private boolean expired(R r, long now) {
        long own = r.maxAge; // read before registered: see restamp
        return r.registered != 0 && r.expirable() && now - r.registered > (own != 0 ? own : timeoutNanos);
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
