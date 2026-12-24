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
package com.jitlogic.zorka.instrument.db;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Data of application objects, by identity and held weakly: an entry goes away with its key, at the next
 * {@link #put}. A value must not refer to its key. A full map skips new keys. Lookups allocate no reference.
 */
public final class WeakIdentityMap<V> {

    private static final class Key extends WeakReference<Object> {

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
            Object referent = get();
            return referent != null && o instanceof Key && ((Key) o).get() == referent;
        }
    }

    /** A key to look up by, never stored: the map calls {@code equals} of the object it is asked for. */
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

    /** By {@link Key}; {@code Object}, so that it can be asked by a {@link Lookup}. */
    private final ConcurrentHashMap<Object, V> map = new ConcurrentHashMap<Object, V>();
    private final ReferenceQueue<Object> queue = new ReferenceQueue<Object>();
    private final AtomicInteger size = new AtomicInteger();
    private final int max;

    /** @param max most entries held */
    public WeakIdentityMap(int max) {
        this.max = max;
    }

    /** @return number of entries, those of collected keys included until the next {@link #put} */
    public int size() {
        return size.get();
    }

    public V get(Object key) {
        return key != null ? map.get(new Lookup(key)) : null;
    }

    /**
     * Sets the value of a key; does nothing for a null key or value, and for a new key when the map is full.
     *
     * @return false when the map was full
     */
    public boolean put(Object key, V value) {
        expunge();
        if (key == null || value == null || map.replace(new Lookup(key), value) != null) {
            return true;
        }
        if (size.incrementAndGet() > max) {
            size.decrementAndGet();
            return false;
        }
        if (map.put(new Key(key, queue), value) != null) {
            size.decrementAndGet();
        }
        return true;
    }

    /** Takes a key out. @return its value, or null when it had none: of callers that race, one gets it */
    public V remove(Object key) {
        V ret = key != null ? map.remove(new Lookup(key)) : null;
        if (ret != null) {
            size.decrementAndGet();
        }
        return ret;
    }

    /** Removes the entry of a key. @return its value, or null when there was none */
    public V take(Object key) {
        V value = key != null ? map.remove(new Lookup(key)) : null;
        if (value != null) {
            size.decrementAndGet();
        }
        return value;
    }

    private void expunge() {
        Reference<?> ref;
        while ((ref = queue.poll()) != null) {
            if (map.remove(ref) != null) {
                size.decrementAndGet();
            }
        }
    }
}
