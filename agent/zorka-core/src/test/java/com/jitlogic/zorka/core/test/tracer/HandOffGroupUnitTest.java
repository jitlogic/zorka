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

import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;

import static com.jitlogic.zorka.common.stats.AgentDiagnostics.*;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** The submitter and its resumed child are submitted or dropped together (minimum trace time 50 ms). */
public class HandOffGroupUnitTest extends HandOffTestBase {

    private final RecordingPool pool = new RecordingPool();

    @Before
    public void minimumTraceTime() {
        TraceMarker.setMinTraceTime(50 * MS); // the base restores the saved value
    }

    @After
    public void shutdownPool() {
        pool.shutdownNow();
    }

    @Test
    public void shortParentAndShortChildAreBothDropped() throws Exception {
        invoke(fx, "viaExecutor", pool, newTask());
        pool.awaitTask();

        assertEquals(0, records().size());
        assertEquals(dropped0 + 2, count(TRACES_DROPPED));
        assertEquals(resumes0 + 1, count(RESUMES));
    }

    @Test
    public void shortGrandchildIsDroppedWithAShortRoot() throws Exception {
        invoke(fx, "viaExecutor", pool, newRelay(pool, newTask()));
        pool.awaitTask();
        pool.awaitTask();

        assertEquals(0, records().size());
        assertEquals("root, resumed relay and resumed grandchild", dropped0 + 3, count(TRACES_DROPPED));
        assertEquals(resumes0 + 2, count(RESUMES));
    }

    @Test
    public void longChildKeepsAShortParentThatIsStillOpen() throws Exception {
        CountDownLatch childDone = new CountDownLatch(1);
        pool.afterLatch = childDone;

        invoke(fx, "viaExecutorAwait", pool, newTask(null, 60), childDone);

        List<TraceRecord> recs = awaitRecords(2);
        assertEquals(2, recs.size());
        assertEquals("the child ended first and was submitted at once", "worker", name(recs.get(0).getTraceId()));
        assertEquals("P", name(recs.get(1).getTraceId()));
        assertTrue(recs.get(1).getDuration() < 10000 * MS);
    }

    @Test
    public void shortChildPendingUntilItsKeptParentEndsIsSubmittedWhole() throws Exception {
        CountDownLatch childDone = new CountDownLatch(1);
        pool.afterLatch = childDone;

        invoke(fx, "viaExecutorKeptAwait", pool, newTask(), childDone);

        List<TraceRecord> recs = awaitRecords(2);
        assertEquals(2, recs.size());
        assertEquals("the owner is submitted first, then its pending member", "P", name(recs.get(0).getTraceId()));
        TraceRecord child = recs.get(1);
        assertEquals("worker", name(child.getTraceId()));
        assertTrue(child.getDuration() < 50 * MS);
        assertEquals("the pending record was not reused", "run", name(child.getMethodId()));
        assertEquals(1, child.numChildren());
        assertEquals("nested", name(child.getChild(0).getMethodId()));
    }

    @Test
    public void shortChildEndingAfterASubmittedParentIsSubmitted() throws Exception {
        CountDownLatch gate = new CountDownLatch(1);

        invoke(fx, "viaExecutorKept", pool, newTask(gate, 2));
        assertEquals("the parent is submitted, the child still waits", 1, records().size());
        gate.countDown();
        pool.awaitTask();

        List<TraceRecord> recs = awaitRecords(2);
        assertEquals(2, recs.size());
        assertEquals("P", name(recs.get(0).getTraceId()));
        assertEquals("worker", name(recs.get(1).getTraceId()));
        assertTrue(recs.get(1).getDuration() < 50 * MS);
    }
}
