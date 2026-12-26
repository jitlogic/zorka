/*
 * Copyright (c) 2012-2026 Rafał Lewczuk All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jitlogic.zorka.common.util;

import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A time limit for writing to a blocking {@link Socket}, which has none of its own ({@code setSoTimeout} limits reads
 * only): a peer that stops reading blocks the write until another thread closes the socket. One daemon thread, shared
 * by all callers, does that.
 */
public final class WriteTimeout {

    /** A write to a socket. */
    public interface Write {
        void run() throws IOException;
    }

    private WriteTimeout() {
    }

    /**
     * Runs a write on the calling thread and closes the socket when it takes longer than the limit, which ends the
     * blocked write. A limit that passes after the write has returned closes nothing.
     *
     * @param tcp     the socket written to; for TLS the plain socket underneath, as closing an {@code SSLSocket} waits
     *                for the blocked write
     * @param timeout milliseconds the whole write may take, 0 = no limit
     * @param write   the write
     * @throws SocketTimeoutException if the limit passed, also when the write returned just then; the socket is closed
     *                                then, and a failure of the write is the cause
     * @throws IOException            a failure of the write within the limit, passed on as it is
     */
    public static void limit(Socket tcp, int timeout, Write write) throws IOException {
        if (timeout <= 0) {
            write.run();
            return;
        }
        Deadline deadline = new Deadline(tcp);
        ScheduledFuture<?> task = Timer.EXECUTOR.schedule(deadline, timeout, TimeUnit.MILLISECONDS);
        try {
            write.run();
        } catch (IOException | RuntimeException e) {
            if (deadline.expired()) throw timedOut(timeout, e);
            throw e;
        } finally {
            deadline.expired(); // after an Error too: the socket is not to be closed from now on
            task.cancel(false);
        }
        if (deadline.expired()) throw timedOut(timeout, null);
    }

    private static SocketTimeoutException timedOut(int timeout, Exception failure) {
        SocketTimeoutException e = new SocketTimeoutException("Write timed out after " + timeout + " ms");
        if (failure != null) e.initCause(failure);
        return e;
    }

    /** The limit of one write: ended by the writer or by the timer, whichever is first. */
    private static final class Deadline implements Runnable {

        private static final int ACTIVE = 0, DONE = 1, EXPIRED = 2;

        private final AtomicInteger state = new AtomicInteger(ACTIVE);
        private final Socket tcp;

        private Deadline(Socket tcp) {
            this.tcp = tcp;
        }

        @Override
        public void run() {
            if (state.compareAndSet(ACTIVE, EXPIRED)) ZorkaUtil.close(tcp);
        }

        /** Called by the writer: ends the limit, unless the timer has already done so. */
        private boolean expired() {
            state.compareAndSet(ACTIVE, DONE);
            return state.get() == EXPIRED;
        }
    }

    /** Started with the first limited write. */
    private static final class Timer {

        private static final ScheduledThreadPoolExecutor EXECUTOR = create();

        private static ScheduledThreadPoolExecutor create() {
            ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, task -> {
                AgentThread thread = AgentThreadFactory.newThread(task, "ZORKA-write-timeout");
                thread.setDaemon(true);
                thread.setPriority(Thread.NORM_PRIORITY);
                return thread;
            });
            // Otherwise a cancelled deadline, and its socket, would be held until its time.
            executor.setRemoveOnCancelPolicy(true);
            return executor;
        }
    }
}
