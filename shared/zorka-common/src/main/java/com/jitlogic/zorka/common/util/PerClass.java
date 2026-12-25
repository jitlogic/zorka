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


package com.jitlogic.zorka.common.util;

import java.lang.ref.WeakReference;
import java.util.concurrent.ThreadLocalRandom;

/**
 * What was found out about one receiver class, for one purpose. Kept alive by the {@link ClassValue} entry of that
 * class only, so it goes away with the class; everything else refers to it through {@link #ref}.
 */
public final class PerClass<V> {

    public final Class<?> receiver;

    public final V value;

    final WeakReference<PerClass<V>> ref;

    PerClass(Class<?> receiver, V value) {
        this.receiver = receiver;
        this.value = value;
        this.ref = new WeakReference<PerClass<V>>(this);
    }

    /** The {@link PerClass} of every receiver class, each made once. */
    public abstract static class Table<V> extends ClassValue<PerClass<V>> {

        protected abstract V find(Class<?> receiver);

        @Override
        protected final PerClass<V> computeValue(Class<?> receiver) {
            return new PerClass<V>(receiver, find(receiver));
        }
    }

    /**
     * A {@link Table} with the last receiver class at hand: base of the handles, which live as long as the agent.
     *
     * <p>The cache is a weak reference: a strong one would keep the class loader of an undeployed application.
     * It is a plain field, and the race on it is benign: every value ever stored is right for the class it names, the
     * fields of {@link PerClass} are final, and a thread that sees the reference before its referent reads null, which
     * is a miss.</p>
     */
    public abstract static class Cached<V> {

        /**
         * After so many changes only one miss in {@link #MISSES_PER_CHANGE} changes the cached class while it is
         * alive. Otherwise threads that see two classes in turn would write the same cache line on every call. It
         * never stays for good: a rare class cached last would keep the usual one off the fast path.
         */
        private static final int MAX_CHANGES = 16;

        private static final int MISSES_PER_CHANGE = 1024;

        private final Table<V> table;

        private WeakReference<PerClass<V>> last = new WeakReference<PerClass<V>>(null);

        /** Racy: a lost update only allows a few changes more. */
        private int changes;

        protected Cached(Table<V> table) {
            this.table = table;
        }

        /** The entry of {@code receiver} if it is the cached class, else null. */
        protected final PerClass<V> cached(Class<?> receiver) {
            PerClass<V> p = last.get();
            return p != null && p.receiver == receiver ? p : null;
        }

        /** The entry of {@code receiver} after a miss of {@link #cached}. */
        protected final PerClass<V> lookup(Class<?> receiver) {
            PerClass<V> p = table.get(receiver);
            if (changes < MAX_CHANGES || last.get() == null
                    || ThreadLocalRandom.current().nextInt(MISSES_PER_CHANGE) == 0) {
                changes++;
                last = p.ref;
            }
            return p;
        }
    }
}
