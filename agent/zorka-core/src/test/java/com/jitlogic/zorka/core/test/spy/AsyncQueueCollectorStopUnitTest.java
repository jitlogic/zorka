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
package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.plugins.AsyncQueueCollector;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** {@link AsyncQueueCollector#stop()} must end the collector thread, also when it is blocked or busy. */
public class AsyncQueueCollectorStopUnitTest extends ZorkaFixture {

    private static final String THREAD_NAME = "ZORKA-collect-queue-processor";

    /** Waits (at most 2 s) for the collector thread that was started after {@code before} was taken. */
    private static Thread findNewCollectorThread(Set<Thread> before) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 2000;
        while (System.currentTimeMillis() < deadline) {
            for (Thread t : Thread.getAllStackTraces().keySet()) {
                if (!before.contains(t) && THREAD_NAME.equals(t.getName())) {
                    return t;
                }
            }
            Thread.sleep(5);
        }
        throw new AssertionError("collector thread was not started");
    }

    private static void awaitState(Thread t, Thread.State state) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 2000;
        while (t.getState() != state && System.currentTimeMillis() < deadline) {
            Thread.sleep(5);
        }
        assertEquals("collector thread state", state, t.getState());
    }

    @Test(timeout = 10000)
    public void stopEndsIdleCollectorThread() throws Exception {
        Set<Thread> before = Thread.getAllStackTraces().keySet();
        AsyncQueueCollector col = new AsyncQueueCollector();
        try {
            col.start();
            Thread t = findNewCollectorThread(before);

            // blocked in take() on the empty queue
            awaitState(t, Thread.State.WAITING);

            col.stop();
            t.join(2000);
            assertFalse("collector thread still alive after stop()", t.isAlive());
        } finally {
            col.stop();
        }
    }

    @Test(timeout = 10000)
    public void stopWithQueuedRecordsEndsThreadWithoutErrorLog() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch gate = new CountDownLatch(1);

        SpyDefinition sdef = spy.instance("x").onSubmit((SpyProcessor) r -> {
            calls.incrementAndGet();
            entered.countDown();
            try {
                gate.await();
            } catch (InterruptedException e) {
                throw new RuntimeException("interrupted", e);
            }
            return r;
        });
        SpyContext ctx = new SpyContext(sdef, "some.Class", "someMethod", "()V", 1);
        Map<String, Object> rec = ZorkaUtil.map(".CTX", ctx, ".STAGE", SpyLib.ON_SUBMIT, ".STAGES", 0);

        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();

        Set<Thread> before = Thread.getAllStackTraces().keySet();
        AsyncQueueCollector col = new AsyncQueueCollector();
        try {
            col.start();
            Thread t = findNewCollectorThread(before);

            col.process(rec);
            assertTrue("record was not picked up", entered.await(2, TimeUnit.SECONDS));
            for (int i = 0; i < 3; i++) {
                col.process(rec);
            }
            assertEquals(4, col.getSubmittedRecords());

            // the processor is blocked on gate: the stop must interrupt it
            col.stop();
            t.join(2000);
            assertFalse("collector thread still alive after stop()", t.isAlive());

            assertEquals("queued records must be dropped, not processed", 1, calls.get());
            List<String> errors = new ArrayList<String>();
            for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                if (m.getLogLevel() == ZorkaLogLevel.ERROR
                        && AsyncQueueCollector.class.getSimpleName().equals(m.getTag())) {
                    errors.add(String.valueOf(m));
                }
            }
            assertEquals("error log from a normal stop: " + errors, 0, errors.size());
        } finally {
            gate.countDown();
            col.stop();
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }
}
