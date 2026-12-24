/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.libs.resilience4j;

import java.lang.ref.WeakReference;

/**
 * The protected calls open on each thread, from the permission to the outcome. An entry is the key of its call's
 * Async Span and refers to the breaker weakly: a call that ends without an outcome leaves its entry behind, which
 * must not keep the application's classes. One instance per Module, so that a reloaded one starts clean.
 */
final class BreakerCalls {

    private static final int DEPTH = 8;

    private static final class Entry extends WeakReference<Object> {
        Entry(Object breaker) {
            super(breaker);
        }
    }

    private static final class Calls {
        /** The open calls, the innermost last. */
        private final Entry[] entries = new Entry[DEPTH];
        private int size;
        /** The breaker that is being told a result and has not reported a success; else null. */
        private Entry result;
    }

    private final ThreadLocal<Calls> threads = new ThreadLocal<Calls>();

    /** Opens a call; with {@value #DEPTH} open already the oldest is forgotten. @return its entry */
    Object push(Object breaker) {
        Calls calls = calls();
        if (calls.size == DEPTH) {
            remove(calls, 0);
        }
        Entry entry = new Entry(breaker);
        calls.entries[calls.size++] = entry;
        return entry;
    }

    /** Closes the innermost open call of the breaker. @return its entry, or null when it has none on this thread */
    Object pop(Object breaker) {
        Calls calls = threads.get();
        if (calls == null) {
            return null;
        }
        for (int i = calls.size - 1; i >= 0; i--) {
            Entry entry = calls.entries[i];
            if (entry.get() == breaker) {
                remove(calls, i);
                release(calls);
                return entry;
            }
        }
        return null;
    }

    /** The breaker is told a result. @return what {@link #endResult} needs to put back; may be null */
    Object beginResult(Object breaker) {
        Calls calls = calls();
        Entry previous = calls.result;
        calls.result = new Entry(breaker);
        return previous;
    }

    /** The breaker reported a success: of the result it is being told, if any. */
    void reported(Object breaker) {
        Calls calls = threads.get();
        if (calls != null && calls.result != null && calls.result.get() == breaker) {
            calls.result = null;
            release(calls);
        }
    }

    /**
     * The breaker has taken the result.
     *
     * @param previous what {@link #beginResult} returned
     * @return true when it did not report a success
     */
    boolean endResult(Object breaker, Object previous) {
        Calls calls = threads.get();
        boolean unreported = calls != null && calls.result != null && calls.result.get() == breaker;
        if (previous instanceof Entry) {
            calls().result = (Entry) previous;
        } else if (calls != null) {
            calls.result = null;
            release(calls);
        }
        return unreported;
    }

    /** @return true when this thread has no open call and is telling no breaker a result */
    boolean idle() {
        return threads.get() == null;
    }

    private Calls calls() {
        Calls calls = threads.get();
        if (calls == null) {
            calls = new Calls();
            threads.set(calls);
        }
        return calls;
    }

    private static void remove(Calls calls, int index) {
        calls.size--;
        System.arraycopy(calls.entries, index + 1, calls.entries, index, calls.size - index);
        calls.entries[calls.size] = null;
    }

    private void release(Calls calls) {
        if (calls.size == 0 && calls.result == null) {
            threads.remove();
        }
    }
}
