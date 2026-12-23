package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import org.junit.After;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * {@link ZorkaAsyncThread} keeps its thread running when {@code process} throws a {@link RuntimeException} for one
 * record: the records behind it are processed, and the failure is logged once (or counted, for the agent's own log).
 */
public class ZorkaAsyncThreadFailureUnitTest {

    /** Throws for records starting with {@code bad}; a {@code slow} record sleeps until interrupted. */
    private static class Out extends ZorkaAsyncThread<String> {
        final List<String> processed = new CopyOnWriteArrayList<String>();
        final List<Thread> threads = new CopyOnWriteArrayList<Thread>();
        final CountDownLatch entered = new CountDownLatch(1);

        Out(String name, int plen) {
            super(name, 16, plen);
        }

        @Override
        protected void process(List<String> items) {
            for (String item : items) {
                threads.add(Thread.currentThread());
                if (item.startsWith("slow")) {
                    entered.countDown();
                    try {
                        Thread.sleep(10000);
                    } catch (InterruptedException e) {
                        throw new RuntimeException("interrupted in " + item, e);
                    }
                }
                if (item.startsWith("bad")) {
                    throw new IllegalStateException("bad record " + item);
                }
                processed.add(item);
            }
        }
    }

    /** The agent's own log: every trapped line is submitted to it, and {@code process} always throws. */
    private static class Feedback extends ZorkaAsyncThread<String> implements ZorkaTrapper {
        Feedback(String name) {
            super(name, 16, 1);
        }

        @Override
        public void trap(ZorkaLogLevel logLevel, String tag, String msg, Throwable e, Object... args) {
            submit(tag + " " + msg);
        }

        @Override
        protected void process(List<String> items) {
            throw new IllegalStateException("always fails");
        }
    }

    private static final String OUT_TAG = Out.class.getName().substring(Out.class.getName().lastIndexOf('.') + 1);

    private ZorkaTrapper savedTrapper;

    private Out started;

    @After
    public void tearDown() {
        if (started != null) {
            started.shutdown();
        }
        if (savedTrapper != null) {
            ZorkaLoggerFactory.getInstance().swapTrapper(savedTrapper);
        }
    }

    private static void awaitSize(List<?> lst, int size) throws InterruptedException {
        for (int i = 0; i < 500 && lst.size() < size; i++) {
            Thread.sleep(10);
        }
        assertEquals(size, lst.size());
    }

    private void startOut(Out out) {
        started = out;
        out.start();
    }

    @Test(timeout = 10000)
    public void recordsAfterFailedOneAreProcessedWithOneRecordPerCall() throws Exception {
        Out out = new Out("fail-plen1", 1);
        out.submit("a");
        out.submit("bad");
        out.submit("b");
        out.submit("c");
        startOut(out);

        awaitSize(out.processed, 3);
        assertEquals("[a, b, c]", out.processed.toString());
        for (Thread t : out.threads) {
            assertSame("records were not processed by the same thread", out.threads.get(0), t);
        }
        assertTrue("thread died after a failed record", out.threads.get(0).isAlive());
    }

    @Test(timeout = 10000)
    public void recordsAfterFailedOneInTheSameBatchAreProcessed() throws Exception {
        Out out = new Out("fail-plen4", 4);
        out.submit("a");
        out.submit("bad");
        out.submit("b");
        out.submit("c");
        startOut(out);

        awaitSize(out.processed, 3);
        assertEquals("[a, b, c]", out.processed.toString());
        assertTrue("thread died after a failed record", out.threads.get(0).isAlive());
    }

    @Test(timeout = 10000)
    public void eachFailureIsLoggedOnceWithOutputNameAndExceptionText() throws Exception {
        Out out = new Out("warn-test", 1);
        MemoryTrapper mem = new MemoryTrapper();
        savedTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(mem);
        out.submit("bad1");
        out.submit("bad2");

        out.runCycle();
        out.runCycle();

        List<MemoryTrapper.TrapperMessage> lines = new ArrayList<MemoryTrapper.TrapperMessage>();
        // swapTrapper replays the earlier messages of the global trapper too: keep only this output's lines
        for (MemoryTrapper.TrapperMessage m : mem.getAll()) {
            if (OUT_TAG.equals(m.getTag()) && m.getMsg().contains("[ZORKA-warn-test]")) {
                lines.add(m);
            }
        }
        assertEquals(2, lines.size());
        assertEquals(ZorkaLogLevel.WARN, lines.get(0).getLogLevel());
        assertTrue(lines.get(0).getMsg(), lines.get(0).getMsg().contains("ZORKA-warn-test"));
        assertTrue(lines.get(0).getMsg(), lines.get(0).getMsg().contains("bad record bad1"));
        assertTrue(lines.get(1).getMsg(), lines.get(1).getMsg().contains("bad record bad2"));
        assertNull(lines.get(0).getE());
    }

    @Test(timeout = 10000)
    public void threadWaitingOnEmptyQueueEndsAfterShutdownFollowingAFailedRecord() throws Exception {
        Out out = new Out("stop-after-fail", 1);
        startOut(out);
        out.submit("bad");
        out.submit("a");
        awaitSize(out.processed, 1);
        Thread t = out.threads.get(0);

        out.shutdown();

        t.join(2000);
        assertFalse("thread still alive 2 s after shutdown", t.isAlive());
    }

    @Test(timeout = 10000)
    public void shutdownDuringProcessEndsTheThreadWhenProcessTurnsTheInterruptIntoARuntimeException() throws Exception {
        Out out = new Out("stop-in-process", 1);
        startOut(out);
        out.submit("slow");
        assertTrue(out.entered.await(5, TimeUnit.SECONDS));
        Thread t = out.threads.get(0);

        out.shutdown();

        t.join(2000);
        assertFalse("thread still alive 2 s after shutdown during process", t.isAlive());
    }

    @Test(timeout = 10000)
    public void failureOfTheAgentsOwnLogIsCountedNotLoggedIntoItself() throws Exception {
        Feedback out = new Feedback("self-feed");
        savedTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(out);
        out.getSubmitQueue().clear();
        long dropped = AgentDiagnostics.get(AgentDiagnostics.TRAPS_DROPPED);

        out.submit("record");
        out.runCycle();

        assertTrue("failed record was logged into the agent's own log", out.getSubmitQueue().isEmpty());
        assertEquals(dropped + 1, AgentDiagnostics.get(AgentDiagnostics.TRAPS_DROPPED));
    }
}
