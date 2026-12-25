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

package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.util.AgentThread;
import com.jitlogic.zorka.common.util.WriteTimeout;
import org.junit.Test;

import java.io.IOException;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

/**
 * {@link WriteTimeout}, without a network: a "write" that blocks is one that waits until its socket is closed, as a
 * write to a peer that does not read does.
 */
public class WriteTimeoutUnitTest {

    /** Notes who closed it. */
    private static final class RecordingSocket extends Socket {

        private final CountDownLatch closed = new CountDownLatch(1);
        private final List<Thread> closers = new CopyOnWriteArrayList<Thread>();

        @Override
        public synchronized void close() throws IOException {
            closers.add(Thread.currentThread());
            super.close();
            closed.countDown();
        }

        private void awaitClose() {
            try {
                closed.await();
            } catch (InterruptedException e) {
                throw new AssertionError("interrupted", e);
            }
        }
    }

    /** Makes a write on tcp that lasts until the limit closes it, and returns the thread that closed it. */
    private static Thread expire(final RecordingSocket tcp, int timeout) throws IOException {
        try {
            WriteTimeout.limit(tcp, timeout, () -> tcp.awaitClose());
            fail("The write was not timed out");
        } catch (SocketTimeoutException e) {
            // expected
        }
        return tcp.closers.get(0);
    }

    @Test(timeout = 10000)
    public void closesTheSocketOfAWriteThatTakesTooLong() throws Exception {
        final RecordingSocket tcp = new RecordingSocket();
        final SocketException failure = new SocketException("Socket closed");

        try {
            WriteTimeout.limit(tcp, 50, () -> {
                tcp.awaitClose();
                throw failure;
            });
            fail("The write was not timed out");
        } catch (SocketTimeoutException e) {
            assertEquals("Write timed out after 50 ms", e.getMessage());
            assertSame(failure, e.getCause());
        }

        assertEquals("closed once", 1, tcp.closers.size());
        Thread timer = tcp.closers.get(0);
        assertTrue(String.valueOf(timer), timer instanceof AgentThread);
        assertTrue("daemon", timer.isDaemon());
        assertEquals("ZORKA-write-timeout", timer.getName());
        assertSame("one thread for all", timer, expire(new RecordingSocket(), 50));
    }

    @Test(timeout = 10000)
    public void reportsTheTimeoutWhenTheWriteReturnsJustThen() throws Exception {
        final RecordingSocket tcp = new RecordingSocket();

        try {
            WriteTimeout.limit(tcp, 50, () -> tcp.awaitClose());
            fail("The write was not timed out");
        } catch (SocketTimeoutException e) {
            assertNull(e.getCause());
        }
    }

    @Test(timeout = 10000)
    public void leavesTheSocketOpenAfterAWriteThatReturnsInTime() throws Exception {
        RecordingSocket tcp = new RecordingSocket();

        WriteTimeout.limit(tcp, 500, () -> {});
        // Started later with the same limit, so the limit of the first write has passed when this one ends.
        expire(new RecordingSocket(), 500);

        assertFalse(tcp.isClosed());
    }

    @Test(timeout = 10000)
    public void passesOnTheFailureOfTheWrite() throws Exception {
        RecordingSocket tcp = new RecordingSocket();
        IOException io = new SocketException("Broken pipe");
        RuntimeException unchecked = new IllegalStateException("broken");

        try {
            WriteTimeout.limit(tcp, 500, () -> {
                throw io;
            });
            fail("The failure was lost");
        } catch (IOException e) {
            assertSame(io, e);
        }
        try {
            WriteTimeout.limit(tcp, 500, () -> {
                throw unchecked;
            });
            fail("The failure was lost");
        } catch (RuntimeException e) {
            assertSame(unchecked, e);
        }
        expire(new RecordingSocket(), 500);

        assertFalse(tcp.isClosed());
    }

    @Test(timeout = 10000)
    public void setsNoLimitForTimeoutZero() throws Exception {
        RecordingSocket tcp = new RecordingSocket();
        AtomicBoolean written = new AtomicBoolean();

        WriteTimeout.limit(tcp, 0, () -> written.set(true));
        // A limit of 0 ms taken as one would have passed before this one.
        expire(new RecordingSocket(), 100);

        assertTrue(written.get());
        assertFalse(tcp.isClosed());
    }
}
