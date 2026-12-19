package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.core.spy.plugins.AsyncQueueCollector;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** {@link AsyncQueueCollector#process} runs on the caller's (application) thread and must not swallow its interrupt. */
public class AsyncQueueCollectorSubmitUnitTest {

    private static final int QUEUE_CAPACITY = 128;

    @After
    public void clearInterrupt() {
        Thread.interrupted();
    }

    /** Never started, so submitted records stay in the queue. */
    private static AsyncQueueCollector collector() {
        return new AsyncQueueCollector();
    }

    private static Map<String, Object> record() {
        return new HashMap<String, Object>();
    }

    @Test
    public void interruptedCallerKeepsFlagAndRecordIsQueued() {
        AsyncQueueCollector col = collector();

        Thread.currentThread().interrupt();
        col.process(record());
        boolean flag = Thread.interrupted();

        assertTrue("interrupt flag of the caller was lost", flag);
        assertEquals(1, col.getSubmittedRecords());
        assertEquals(0, col.getDroppedRecords());
    }

    @Test
    public void interruptedCallerKeepsFlagWhenQueueFullAndCountsDropOnce() {
        AsyncQueueCollector col = collector();
        for (int i = 0; i < QUEUE_CAPACITY; i++) {
            col.process(record());
        }

        Thread.currentThread().interrupt();
        col.process(record());
        boolean flag = Thread.interrupted();

        assertTrue("interrupt flag of the caller was lost", flag);
        assertEquals(QUEUE_CAPACITY, col.getSubmittedRecords());
        assertEquals(1, col.getDroppedRecords());
    }

    @Test
    public void notInterruptedCallerIsUnchanged() {
        AsyncQueueCollector col = collector();

        col.process(record());

        assertFalse(Thread.currentThread().isInterrupted());
        assertEquals(1, col.getSubmittedRecords());
        assertEquals(0, col.getDroppedRecords());
    }
}
