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
package com.jitlogic.zorka.instrument.apache;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The exchanges that are in a Camel route, each with its {@link Run}: keyed by the exchange, compared by identity and
 * held weakly, bounded in number. A lookup allocates no reference object, so an exchange without a run costs little.
 */
final class CamelRouteRuns {

    /** Most exchanges held; the run of one that does not fit is not {@linkplain Run#mapped() mapped}. */
    static final int MAX = 10000;

    /**
     * One exchange in its (first) route. The frame of the route and the completion of the exchange can run on two
     * threads: the frame writes {@link #detached} and then reads {@link #completed()}, the completion writes the
     * latter and then reads the former, so at least one of them sees both; {@link #apply()} lets only one go on.
     */
    static final class Run {

        private final long start = System.nanoTime();
        private final boolean mapped;
        private final AtomicBoolean completing = new AtomicBoolean();
        private final AtomicBoolean applied = new AtomicBoolean();
        private volatile boolean completed;

        /** Route id, set by the route's entry. */
        String routeId;
        /** The route's frame is left before the completion: its Span (if any) is an Async Span of the exchange. */
        volatile boolean detached;

        private long duration;
        private long redeliveries;
        private Object error;

        private Run(boolean mapped) {
            this.mapped = mapped;
        }

        /** @return false for a run that did not fit: no other thread can find it */
        boolean mapped() {
            return mapped;
        }

        /** @return true for the one caller that is to {@link #complete} this run */
        boolean completing() {
            return completing.compareAndSet(false, true);
        }

        /** Stores how the exchange ended, now. */
        void complete(long redeliveries, Object error) {
            this.duration = System.nanoTime() - start;
            this.redeliveries = redeliveries;
            this.error = error;
            this.completed = true;
        }

        boolean completed() {
            return completed;
        }

        /** @return true for the one caller that is to record the completion */
        boolean apply() {
            return applied.compareAndSet(false, true);
        }

        /** @return nanoseconds from the route's entry to the completion */
        long duration() {
            return duration;
        }

        long redeliveries() {
            return redeliveries;
        }

        /** @return the exception of the exchange, once: it can refer to its exchange, so it is not kept */
        Object takeError() {
            Object ret = error;
            error = null;
            return ret;
        }
    }

    /** Weak key by identity; a cleared key equals only itself. */
    private static final class Key extends WeakReference<Object> {

        private final int hash;

        Key(Object exchange, ReferenceQueue<Object> queue) {
            super(exchange, queue);
            this.hash = System.identityHashCode(exchange);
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
            Object exchange = o instanceof Key ? get() : null;
            return exchange != null && exchange == ((Key) o).get();
        }
    }

    /** Asks for the {@link Key} of its exchange; never stored. The map calls {@code equals} of what it is asked for. */
    private static final class Lookup {

        private final Object exchange;

        Lookup(Object exchange) {
            this.exchange = exchange;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(exchange);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key && ((Key) o).get() == exchange;
        }
    }

    private final ConcurrentHashMap<Object, Run> map = new ConcurrentHashMap<Object, Run>();
    private final ReferenceQueue<Object> queue = new ReferenceQueue<Object>();
    private final AtomicInteger size = new AtomicInteger();
    private final int max;

    CamelRouteRuns() {
        this(MAX);
    }

    CamelRouteRuns(int max) {
        this.max = max;
    }

    /** @return the new run of an exchange that enters a route; null when it has one (or is null) */
    Run enter(Object exchange) {
        drain();
        if (exchange == null || get(exchange) != null) {
            return null;
        }
        if (size.incrementAndGet() > max) {
            size.decrementAndGet();
            return new Run(false);
        }
        Run run = new Run(true);
        if (map.putIfAbsent(new Key(exchange, queue), run) != null) {
            size.decrementAndGet();
            return null;
        }
        return run;
    }

    /** @return the run of the exchange, or null */
    Run get(Object exchange) {
        return exchange != null && size.get() > 0 ? map.get(new Lookup(exchange)) : null;
    }

    /** Forgets this run of the exchange. */
    void drop(Object exchange, Run run) {
        if (exchange != null && map.remove(new Lookup(exchange), run)) {
            size.decrementAndGet();
        }
    }

    /** @return number of exchanges held, without those collected */
    int size() {
        drain();
        return size.get();
    }

    private void drain() {
        Reference<?> r;
        while ((r = queue.poll()) != null) {
            if (map.remove(r) != null) {
                size.decrementAndGet();
            }
        }
    }
}
