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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.spy.ltracer;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * The table of open Async Spans (and of context hand-offs): entries keyed by an application object, compared by
 * identity and held weakly, bounded in number and in age.
 * <p/>
 * No operation waits, sleeps or evicts a live entry. Entries must not refer to their key, or the key could never be
 * collected. Time comes from the clock given to the constructor ({@code System::nanoTime} in production).
 */
public class AsyncTable {

    /** Result of {@link #putIfAbsent}. */
    public enum Put { ADDED, EXISTS, OVERFLOW }

    /** Base of the table's entries; remembers when the table accepted it. */
    public static abstract class Entry {
        volatile long created;
        /** Age limit of this entry in ns, set by {@link AsyncTable#extend}; 0: the table's. */
        volatile long timeoutNanos;

        /** @return table clock reading at which the table accepted this entry */
        public long getCreated() {
            return created;
        }
    }

    /** Weak key equal to another key of the same referent (by {@code ==}); a cleared key equals only itself. */
    static final class WeakIdentityKey extends WeakReference<Object> {

        private final int hash;

        WeakIdentityKey(Object referent, ReferenceQueue<Object> queue) {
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
            if (!(o instanceof WeakIdentityKey)) {
                return false;
            }
            Object referent = get();
            return referent != null && referent == ((WeakIdentityKey) o).get();
        }
    }

    private final ConcurrentHashMap<WeakIdentityKey, Entry> map = new ConcurrentHashMap<WeakIdentityKey, Entry>();
    private final ReferenceQueue<Object> queue = new ReferenceQueue<Object>();
    private final AtomicInteger size = new AtomicInteger();
    private final AtomicLong lastSweep;

    private final int max;
    private final long timeoutNanos;
    private final LongSupplier clock;

    /**
     * @param max          maximum number of entries
     * @param timeoutNanos entries older than this (or than their own longer limit, see {@link #extend}) are removed,
     *                     never emitted
     * @param clock        nanosecond time source
     */
    public AsyncTable(int max, long timeoutNanos, LongSupplier clock) {
        this.max = max;
        this.timeoutNanos = timeoutNanos;
        this.clock = clock;
        this.lastSweep = new AtomicLong(clock.getAsLong());
    }

    public long now() {
        return clock.getAsLong();
    }

    public int size() {
        return size.get();
    }

    public int getMax() {
        return max;
    }

    public long getTimeoutNanos() {
        return timeoutNanos;
    }

    /**
     * Adds an entry unless the key has an open one.
     *
     * @return ADDED; EXISTS when the key has a live entry (it stays); OVERFLOW when the table is full (counted)
     */
    public Put putIfAbsent(Object key, Entry entry) {
        drain();
        long now = now();
        sweepIfDue(now);

        if (get(key) != null) {
            return Put.EXISTS;
        }

        if (size.incrementAndGet() > max) {
            size.decrementAndGet();
            AgentDiagnostics.inc(AgentDiagnostics.ASYNC_OVERFLOW);
            return Put.OVERFLOW;
        }

        entry.created = now;
        if (map.putIfAbsent(new WeakIdentityKey(key, queue), entry) != null) {
            size.decrementAndGet();
            return Put.EXISTS;
        }
        return Put.ADDED;
    }

    /** @return the key's live entry, or null (an expired entry is removed and counted) */
    public Entry get(Object key) {
        drain();
        WeakIdentityKey k = new WeakIdentityKey(key, null);
        Entry e = map.get(k);
        if (e != null && expired(e, now())) {
            removeExpired(k, e);
            return null;
        }
        return e;
    }

    /**
     * Swaps the key's entry for a newer one of the same kind, restamping its creation time (so it expires from now).
     * The table size does not change.
     *
     * @param old the entry the caller saw; nothing is replaced when the key holds another one (or none)
     * @return true when the entry was replaced
     */
    public boolean replace(Object key, Entry old, Entry entry) {
        drain();
        entry.created = now();
        return map.replace(new WeakIdentityKey(key, null), old, entry);
    }

    /**
     * Moves the old key's live entry to the new key, with its creation time (so it expires as before). While it
     * moves, the entry is briefly reachable under both keys: the size counts mappings, and the caller of
     * {@link #remove} must make sure an entry is finished only once.
     *
     * @return true when moved; false when the old key has no live entry or the new key has one
     */
    public boolean rekey(Object oldKey, Object newKey) {
        Entry e = get(oldKey);
        if (e == null || get(newKey) != null) {
            return false;
        }
        size.incrementAndGet();
        if (map.putIfAbsent(new WeakIdentityKey(newKey, queue), e) != null) {
            size.decrementAndGet();
            return false;
        }
        if (map.remove(new WeakIdentityKey(oldKey, null), e)) {
            size.decrementAndGet();
            return true;
        }
        // the entry left the old key meanwhile (ended or expired): take it back from the new key
        if (map.remove(new WeakIdentityKey(newKey, null), e)) {
            size.decrementAndGet();
        }
        return false;
    }

    /**
     * Gives the key's live entry an age limit of its own, counted from its creation, in place of the table's timeout.
     * It only lengthens: a value not above the limit the entry has changes nothing, as does a key without a live
     * entry. The limit stays with the entry over {@link #rekey}.
     */
    public void extend(Object key, long nanos) {
        Entry e = get(key);
        if (e != null && nanos > limit(e)) {
            e.timeoutNanos = nanos;
        }
    }

    /** @return the key's live entry, now removed (only one caller gets it), or null */
    public Entry remove(Object key) {
        drain();
        WeakIdentityKey k = new WeakIdentityKey(key, null);
        Entry e = map.remove(k);
        if (e == null) {
            return null;
        }
        size.decrementAndGet();
        if (expired(e, now())) {
            AgentDiagnostics.inc(AgentDiagnostics.ASYNC_EXPIRED);
            return null;
        }
        return e;
    }

    /**
     * Removes the key's entry only when it is still {@code expected}, so that an entry put there meanwhile stays.
     *
     * @return true when this call removed it (only one caller gets true)
     */
    public boolean remove(Object key, Entry expected) {
        drain();
        if (map.remove(new WeakIdentityKey(key, null), expected)) {
            size.decrementAndGet();
            return true;
        }
        return false;
    }

    private boolean expired(Entry e, long now) {
        return now - e.created > limit(e);
    }

    private long limit(Entry e) {
        long own = e.timeoutNanos;
        return own != 0 ? own : timeoutNanos;
    }

    private void removeExpired(WeakIdentityKey k, Entry e) {
        if (map.remove(k, e)) {
            size.decrementAndGet();
            AgentDiagnostics.inc(AgentDiagnostics.ASYNC_EXPIRED);
        }
    }

    /** Removes the entries whose keys were collected. */
    private void drain() {
        Reference<?> r;
        while ((r = queue.poll()) != null) {
            if (map.remove(r) != null) {
                size.decrementAndGet();
                AgentDiagnostics.inc(AgentDiagnostics.ASYNC_COLLECTED);
            }
        }
    }

    /** Removes expired entries when the last sweep is older than timeout/4; one thread wins, the others go on. */
    private void sweepIfDue(long now) {
        long last = lastSweep.get();
        if (now - last <= timeoutNanos / 4 || !lastSweep.compareAndSet(last, now)) {
            return;
        }
        for (Map.Entry<WeakIdentityKey, Entry> me : map.entrySet()) {
            if (expired(me.getValue(), now)) {
                removeExpired(me.getKey(), me.getValue());
            }
        }
    }
}
