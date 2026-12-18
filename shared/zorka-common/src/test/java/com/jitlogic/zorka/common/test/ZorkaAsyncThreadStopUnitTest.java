package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

/** {@link ZorkaAsyncThread#shutdown()} ends the thread, also when it waits on an empty queue. */
public class ZorkaAsyncThreadStopUnitTest {

    private static final class Out extends ZorkaAsyncThread<String> {
        final List<String> processed = new CopyOnWriteArrayList<String>();

        Out(String name) {
            super(name, 16, 1);
        }

        @Override
        protected void process(List<String> items) {
            processed.addAll(items);
        }
    }

    private static Thread find(String name) {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (name.equals(t.getName())) {
                return t;
            }
        }
        return null;
    }

    @Test(timeout = 10000)
    public void threadWaitingOnEmptyQueueEndsAfterShutdown() throws Exception {
        Out out = new Out("stop-test-empty");
        out.start();
        out.submit("a");
        for (int i = 0; i < 100 && out.processed.isEmpty(); i++) {
            Thread.sleep(10);
        }
        assertEquals("[a]", out.processed.toString());
        Thread t = find("ZORKA-stop-test-empty");
        assertNotNull(t);

        out.shutdown();

        t.join(1000);
        assertFalse("thread still alive 1 s after shutdown", t.isAlive());
    }

    @Test(timeout = 10000)
    public void startAfterShutdownRunsAgain() throws Exception {
        Out out = new Out("stop-test-restart");
        out.start();
        Thread t = find("ZORKA-stop-test-restart");
        out.shutdown();
        t.join(1000);
        assertFalse(t.isAlive());

        out.start();
        out.submit("b");
        for (int i = 0; i < 100 && out.processed.isEmpty(); i++) {
            Thread.sleep(10);
        }
        assertEquals("[b]", out.processed.toString());
        out.shutdown();
    }
}
