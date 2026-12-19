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

package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** {@code tracer.async.max} and {@code tracer.async.timeout} from zorka.properties, with a bound of 100. */
public class AsyncConfigUnitTest extends ZorkaFixture {

    public AsyncConfigUnitTest() {
        configProperties.setProperty("tracer", "yes");
        configProperties.setProperty("tracer.async.max", "100");
        configProperties.setProperty("tracer.async.timeout", "1000");
    }

    @Test
    public void tableUsesTheConfiguredBounds() {
        LTracer lt = (LTracer) agentInstance.getTracer();

        assertEquals(100, lt.getAsyncTable().getMax());
        assertEquals(1000L * 1000000L, lt.getAsyncTable().getTimeoutNanos());
    }

    @Test
    public void the101stBeginAddsNothingAndIsCounted() {
        long begun = AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN);
        long overflow = AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW);
        Object[] keys = new Object[101];

        for (int i = 0; i < keys.length; i++) {
            keys[i] = new Object();
            tracer.asyncSpanBegin("t", keys[i]);
        }

        assertEquals(begun + 100, AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN));
        assertEquals(overflow + 1, AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW));
        assertEquals(100, ((LTracer) agentInstance.getTracer()).getAsyncTable().size());
        long ended = AgentDiagnostics.get(AgentDiagnostics.ASYNC_ENDED);
        tracer.asyncSpanEnd(keys[100], null); // never begun
        assertEquals(ended, AgentDiagnostics.get(AgentDiagnostics.ASYNC_ENDED));
    }

    @Test(timeout = 60000)
    public void eightThreadsBeginningAndEndingOnDistinctKeysFinishWithoutBlocking() throws Exception {
        long begun = AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN);
        long overflow = AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW);
        final java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        List<Thread> threads = new ArrayList<Thread>();

        for (int i = 0; i < 8; i++) {
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        go.await();
                    } catch (InterruptedException e) {
                        return;
                    }
                    for (int j = 0; j < 10000; j++) {
                        Object key = new Object();
                        tracer.asyncSpanBegin("t", key);
                        tracer.asyncSpanEnd(key, null);
                    }
                }
            });
            t.start();
            threads.add(t);
        }

        long t0 = System.nanoTime();
        go.countDown();
        for (Thread t : threads) {
            t.join(10000);
            assertFalse("a thread is blocked", t.isAlive());
        }

        assertTrue("took " + (System.nanoTime() - t0) / 1000000L + " ms", System.nanoTime() - t0 < 10000L * 1000000L);
        assertEquals(80000, AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN) - begun
                + AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW) - overflow);
        assertEquals(0, ((LTracer) agentInstance.getTracer()).getAsyncTable().size());
    }
}
