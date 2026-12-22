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

import java.util.concurrent.atomic.AtomicLong;

/**
 * Stream state of a streaming server response (SSE, {@code ResponseBodyEmitter}, streaming {@code Flux}): start
 * time, event and byte counters and the send-failure flag. {@link HttpModule} keeps it under the stream's own key
 * (an emitter, a hints map) and attaches it to the request; the request's terminal event writes the stream
 * attributes and records {@code http.server.stream.duration} instead of {@code http.server.request.duration}.
 * An attached state, its request and its Async Span live up to {@code http.stream.timeout} instead of
 * {@code tracer.async.timeout}; an unattached one (early sends) keeps the latter.
 * Counting runs on any thread, with no lock beyond the atomics.
 */
public final class HttpStream extends RegistryEntry {

    /** Clock reading when the stream was created (attach, or the first early send). */
    final long start;
    /** True for an SSE response ({@code text/event-stream}). */
    final boolean sse;

    private final AtomicLong events = new AtomicLong();
    private final AtomicLong bytes = new AtomicLong();
    private volatile boolean sendFailed;
    private volatile boolean initializing;
    /** The request it is attached to; null for an MVC emitter's state before {@code initialize}. */
    volatile ServerRequest request;

    HttpStream(long start, boolean sse) {
        this.start = start;
        this.sse = sse;
    }

    /** Counts one event of {@code size} bytes (0 when not known). */
    public void event(long size) {
        events.incrementAndGet();
        bytes(size);
    }

    /** Adds bytes without an event (positive sizes only). */
    public void bytes(long size) {
        if (size > 0) {
            bytes.addAndGet(size);
        }
    }

    /** Adds what an unattached state counted (early sends of a further emitter of the same request). */
    void add(HttpStream early) {
        events.addAndGet(early.events());
        bytes(early.size());
        if (early.failed()) {
            sendFailed();
        }
    }

    /** A send failed with an {@code IOException}: the client went away. */
    public void sendFailed() {
        sendFailed = true;
    }

    /** @return events counted so far */
    public long events() {
        return events.get();
    }

    /** @return bytes counted so far */
    public long size() {
        return bytes.get();
    }

    /** @return true after {@link #sendFailed()} */
    public boolean failed() {
        return sendFailed;
    }

    /** @return true for an SSE response */
    public boolean sse() {
        return sse;
    }

    /** @return true while the emitter's {@code initialize} runs (its replay of early sends is not counted again) */
    public boolean initializing() {
        return initializing;
    }

    /** Marks the emitter's {@code initialize} as running or done. */
    public void initializing(boolean on) {
        initializing = on;
    }

    @Override
    boolean expirable() {
        return true;
    }

    /** Emitters of one request share this state: it is lost with its last key (the collected one is already removed). */
    @Override
    boolean lostWithKey() {
        return keyHandles().isEmpty();
    }

    @Override
    boolean evictable() {
        ServerRequest r = request;
        return r != null && r.isClaimed();
    }
}
