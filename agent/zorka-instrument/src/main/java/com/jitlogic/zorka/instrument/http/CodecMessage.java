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
import java.util.concurrent.atomic.AtomicLongFieldUpdater;
import java.util.function.Predicate;

/**
 * An HTTP message whose body a codec reads or writes ({@link SpringCodecModule}'s relay): registered under the message
 * and under each hints map that leads to it, with the running totals of its per-value codec calls. The message is held
 * weakly; the entry expires by age ({@code tracer.async.timeout}) or with the message, and gives way to a new key
 * once its request has ended.
 */
final class CodecMessage extends RegistryEntry {

    private static final AtomicLongFieldUpdater<CodecMessage> BYTES =
        AtomicLongFieldUpdater.newUpdater(CodecMessage.class, "bytes");
    private static final AtomicLongFieldUpdater<CodecMessage> NANOS =
        AtomicLongFieldUpdater.newUpdater(CodecMessage.class, "nanos");

    private final WeakReference<Object> message;
    private volatile long bytes;
    private volatile long nanos;

    /**
     * Age at which an entry whose request was never seen open counts as done (that request is not monitored). A
     * WebClient message is linked just before its request becomes known, so a young entry is kept.
     */
    static final long UNSEEN_NANOS = 1000000000L;

    /** The message's native request or response, which names its server or client request. */
    private final WeakReference<Object> nat;
    private final Predicate<Object> open;
    /** True once the request was seen open. */
    private volatile boolean seen;

    /**
     * @param nat  the message's native request or response
     * @param open tells whether the server or client request of a native request or response is open
     */
    CodecMessage(Object message, Object nat, Predicate<Object> open) {
        this.message = new WeakReference<Object>(message);
        this.nat = new WeakReference<Object>(nat);
        this.open = open;
        this.seen = open.test(nat);
    }

    /** @return the message, or null once collected */
    Object message() {
        return message.get();
    }

    /** @return the message's native request or response, or null once collected */
    Object nat() {
        return nat.get();
    }

    /** The request of the message is open now. */
    void seenOpen() {
        seen = true;
    }

    /** @return the bytes counted so far, after adding {@code n} (0: none known) */
    long addBytes(long n) {
        return n > 0 ? BYTES.addAndGet(this, n) : bytes;
    }

    /** @return the codec time so far in nanoseconds, after adding {@code n} */
    long addNanos(long n) {
        return n > 0 ? NANOS.addAndGet(this, n) : nanos;
    }

    @Override
    boolean expirable() {
        return true;
    }

    /** Done: the request was open and is no more, or did not open for {@link #UNSEEN_NANOS}. */
    @Override
    boolean evictable() {
        Object n = nat.get();
        if (n == null) {
            return true;
        }
        boolean was = seen; // before the lookup: a request that opens after it must not look ended
        if (open.test(n)) {
            seen = true;
            return false;
        }
        return was || System.nanoTime() - registered > UNSEEN_NANOS;
    }

    @Override
    boolean lostWithKey() {
        return message.get() == null;
    }
}
