package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.tracedata.TraceMarker;
import org.junit.Test;

import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** What the outputs keep in a {@link TraceMarker}, each on a thread of its own. */
public class TraceMarkerUnitTest {

    private static final int MARKERS = 100000;

    private static TraceMarker[] markers() {
        TraceMarker[] markers = new TraceMarker[MARKERS];
        for (int i = 0; i < MARKERS; i++) {
            markers[i] = new TraceMarker(1, 1L);
        }
        return markers;
    }

    /** Two threads that meet before each index, so that they do the same one at the same time. */
    private static void together(IntConsumer first, IntConsumer second) throws InterruptedException {
        AtomicInteger arrived = new AtomicInteger();
        Thread a = new Thread(() -> meet(arrived, first)), b = new Thread(() -> meet(arrived, second));
        a.setDaemon(true);
        b.setDaemon(true);
        a.start();
        b.start();
        a.join();
        b.join();
    }

    private static void meet(AtomicInteger arrived, IntConsumer action) {
        for (int i = 0; i < MARKERS; i++) {
            arrived.incrementAndGet();
            for (int turns = 0; arrived.get() < 2 * (i + 1); turns++) {
                if (turns > 100) {
                    Thread.yield();
                }
            }
            action.accept(i);
        }
    }

    @Test
    public void eachOutputHasItsOwnUnsentMark() {
        TraceMarker marker = new TraceMarker(1, 1L);
        assertFalse(marker.isUnsent(TraceMarker.EXTERNAL));
        assertFalse(marker.isUnsent(TraceMarker.EMBEDDED));

        marker.markUnsent(TraceMarker.EMBEDDED);
        assertFalse(marker.isUnsent(TraceMarker.EXTERNAL));
        assertTrue(marker.isUnsent(TraceMarker.EMBEDDED));

        marker.markUnsent(TraceMarker.EXTERNAL);
        assertTrue(marker.isUnsent(TraceMarker.EXTERNAL));
        assertTrue(marker.isUnsent(TraceMarker.EMBEDDED));
    }

    @Test(timeout = 60000)
    public void marksSetAtTheSameTimeAreAllKept() throws Exception {
        TraceMarker[] markers = markers();

        together(i -> markers[i].markUnsent(TraceMarker.EXTERNAL), i -> markers[i].markUnsent(TraceMarker.EMBEDDED));

        int lost = 0;
        for (TraceMarker marker : markers) {
            if (!marker.isUnsent(TraceMarker.EXTERNAL) || !marker.isUnsent(TraceMarker.EMBEDDED)) {
                lost++;
            }
        }
        assertEquals("markers that lost a mark", 0, lost);
    }

    @Test(timeout = 60000)
    public void twoEncodersAtTheSameTimeGetTheSameIds() throws Exception {
        TraceMarker[] markers = markers();
        TraceMarker.Ids[] first = new TraceMarker.Ids[MARKERS], second = new TraceMarker.Ids[MARKERS];
        Random firstRandom = new Random(1), secondRandom = new Random(2);

        together(i -> first[i] = markers[i].ids(firstRandom), i -> second[i] = markers[i].ids(secondRandom));

        for (int i = 0; i < MARKERS; i++) {
            assertNotNull(first[i]);
            assertSame("marker " + i, first[i], second[i]);
        }
    }

    @Test
    public void idsAreDrawnOnceAndAreNoDistributedContext() {
        TraceMarker marker = new TraceMarker(1, 1L);

        TraceMarker.Ids ids = marker.ids(new Random(42));

        Random expected = new Random(42);
        assertEquals(expected.nextLong(), ids.traceId1);
        assertEquals(expected.nextLong(), ids.traceId2);
        assertEquals(expected.nextLong(), ids.spanId);
        assertSame(ids, marker.ids(new Random(43)));
        assertNull(marker.getDstate());
    }
}
