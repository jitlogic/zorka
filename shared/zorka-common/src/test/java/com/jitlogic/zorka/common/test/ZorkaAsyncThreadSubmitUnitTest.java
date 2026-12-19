package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import org.junit.After;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** {@link ZorkaAsyncThread#submit} runs on the caller's thread and must not swallow the caller's interrupt. */
public class ZorkaAsyncThreadSubmitUnitTest {

    /** Never started, so submitted items stay in the queue. */
    private static final class Out extends ZorkaAsyncThread<String> {
        Out(int qlen) {
            super("submit-test", qlen, 1);
        }

        @Override
        protected void process(List<String> items) {
        }
    }

    @After
    public void clearInterrupt() {
        Thread.interrupted();
    }

    @Test
    public void interruptedCallerKeepsFlagAndRecordIsQueued() {
        Out out = new Out(4);

        Thread.currentThread().interrupt();
        boolean submitted = out.submit("a");
        boolean flag = Thread.interrupted();

        assertTrue("record dropped only because the caller was interrupted", submitted);
        assertEquals("[a]", out.getSubmitQueue().toString());
        assertTrue("interrupt flag of the caller was lost", flag);
    }

    @Test
    public void interruptedCallerKeepsFlagWhenQueueFull() {
        Out out = new Out(1);
        assertTrue(out.submit("a"));

        Thread.currentThread().interrupt();
        boolean submitted = out.submit("b");
        boolean flag = Thread.interrupted();

        assertFalse(submitted);
        assertEquals("[a]", out.getSubmitQueue().toString());
        assertTrue("interrupt flag of the caller was lost", flag);
    }

    @Test
    public void notInterruptedCallerIsUnchanged() {
        Out out = new Out(4);

        boolean submitted = out.submit("a");

        assertTrue(submitted);
        assertEquals("[a]", out.getSubmitQueue().toString());
        assertFalse(Thread.currentThread().isInterrupted());
    }
}
