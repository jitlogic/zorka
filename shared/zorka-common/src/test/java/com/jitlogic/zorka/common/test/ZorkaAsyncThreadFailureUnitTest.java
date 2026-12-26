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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * {@link ZorkaAsyncThread} keeps its thread running when {@code process} throws a {@link RuntimeException} or an
 * {@link Error} for one record, or when anything else in a cycle does: the records behind it are processed, and the
 * failure is logged once (or counted, for the agent's own log).
 */
public class ZorkaAsyncThreadFailureUnitTest {

    /**
     * Throws for records starting with {@code bad}, {@code soe} or {@code ncdf}; a {@code slow} record sleeps until
     * interrupted, a {@code slow-error} one then throws an {@code Error}.
     */
    private static class Out extends ZorkaAsyncThread<String> {
        final List<String> processed = new CopyOnWriteArrayList<String>();
        final List<Thread> threads = new CopyOnWriteArrayList<Thread>();
        final CountDownLatch entered = new CountDownLatch(1);
        /** Number of flushes still to fail with an {@code Error}. */
        final AtomicInteger flushErrors = new AtomicInteger();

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
                        if (item.startsWith("slow-error")) {
                            throw new NoClassDefFoundError("interrupted in " + item);
                        }
                        throw new RuntimeException("interrupted in " + item, e);
                    }
                }
                if (item.startsWith("bad")) {
                    throw new IllegalStateException("bad record " + item);
                }
                if (item.startsWith("soe")) {
                    throw new StackOverflowError("bad record " + item);
                }
                if (item.startsWith("ncdf")) {
                    throw new NoClassDefFoundError("bad record " + item);
                }
                processed.add(item);
            }
        }

        @Override
        protected void flush() {
            if (flushErrors.getAndDecrement() > 0) {
                throw new NoClassDefFoundError("bad flush");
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

    private static void assertDrainsEarly(ZorkaAsyncThread<String> out) {
        long start = System.nanoTime();
        out.drain(5000);
        long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertTrue("drain took " + ms + " ms", ms < 3000);
    }

    private static void assertProcessedBySameLiveThread(Out out) {
        for (Thread t : out.threads) {
            assertSame("records were not processed by the same thread", out.threads.get(0), t);
        }
        assertTrue("thread died", out.threads.get(0).isAlive());
    }

    private void recordsAfterAnErrorAreProcessed(int plen) throws Exception {
        Out out = new Out("error-plen" + plen, plen);
        out.submit("a");
        out.submit("soe");
        out.submit("b");
        out.submit("ncdf");
        out.submit("c");
        startOut(out);

        assertDrainsEarly(out);
        assertEquals("[a, b, c]", out.processed.toString());
        out.submit("d");
        awaitSize(out.processed, 4);
        assertProcessedBySameLiveThread(out);
    }

    @Test(timeout = 10000)
    public void recordsAfterAnErrorAreProcessedWithOneRecordPerCycle() throws Exception {
        recordsAfterAnErrorAreProcessed(1);
    }

    @Test(timeout = 10000)
    public void recordsAfterAnErrorInTheSameBatchAreProcessed() throws Exception {
        recordsAfterAnErrorAreProcessed(4);
    }

    @Test(timeout = 10000)
    public void theThreadGoesOnAfterAnErrorInFlush() throws Exception {
        Out out = new Out("flush-error", 1);
        out.flushErrors.set(1);
        out.submit("a");
        startOut(out);

        assertDrainsEarly(out);
        out.submit("b");
        awaitSize(out.processed, 2);
        assertProcessedBySameLiveThread(out);
    }

    @Test(timeout = 10000)
    public void theThreadGoesOnAfterAnErrorFromAnOverriddenRunCycle() throws Exception {
        Out out = new Out("cycle-error", 1) {
            @Override
            public void runCycle() {
                try {
                    String item = submitQueue.take();
                    threads.add(Thread.currentThread());
                    if (item.equals("bad")) {
                        throw new StackOverflowError("bad cycle");
                    }
                    processed.add(item);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    cycleDone();
                }
            }
        };
        out.submit("bad");
        startOut(out);

        assertDrainsEarly(out);
        out.submit("a");
        awaitSize(out.processed, 1);
        assertProcessedBySameLiveThread(out);
    }

    /** The lines that name the output, in the order trapped. */
    private static List<MemoryTrapper.TrapperMessage> linesOf(MemoryTrapper mem, String name) {
        List<MemoryTrapper.TrapperMessage> lines = new ArrayList<MemoryTrapper.TrapperMessage>();
        for (MemoryTrapper.TrapperMessage m : mem.getAll()) {
            if (m.getMsg().contains("[" + name + "]")) {
                lines.add(m);
            }
        }
        return lines;
    }

    @Test(timeout = 10000)
    public void eachErrorIsLoggedOnceWithTheOutputName() throws Exception {
        Out out = new Out("warn-error", 1);
        MemoryTrapper mem = new MemoryTrapper();
        savedTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(mem);
        out.flushErrors.set(1);
        out.submit("ncdf1");
        out.submit("a");
        startOut(out);

        assertDrainsEarly(out);

        List<MemoryTrapper.TrapperMessage> lines = linesOf(mem, "ZORKA-warn-error");
        assertEquals(2, lines.size());
        for (MemoryTrapper.TrapperMessage m : lines) {
            assertEquals(ZorkaLogLevel.WARN, m.getLogLevel());
        }
        assertTrue(lines.get(0).getMsg(), lines.get(0).getMsg().contains("bad record ncdf1"));
        assertTrue(lines.get(1).getMsg(), lines.get(1).getMsg().startsWith("Error in processing cycle"));
        assertTrue(lines.get(1).getMsg(), lines.get(1).getMsg().contains("bad flush"));
    }

    @Test(timeout = 10000)
    public void aLogThatThrowsDoesNotEndTheThread() throws Exception {
        Out out = new Out("log-throws", 1);
        final AtomicInteger thrown = new AtomicInteger();
        savedTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(new ZorkaTrapper() {
            @Override
            public void trap(ZorkaLogLevel logLevel, String tag, String msg, Throwable e, Object... args) {
                if (msg.contains("[ZORKA-log-throws]")) {
                    thrown.incrementAndGet();
                    throw new OutOfMemoryError("no memory for the line");
                }
            }
        });
        out.flushErrors.set(1);
        out.submit("soe");
        out.submit("a");
        startOut(out);

        assertDrainsEarly(out);
        out.submit("b");
        awaitSize(out.processed, 2);
        assertProcessedBySameLiveThread(out);
        assertEquals("both failures were to be logged", 2, thrown.get());
    }

    @Test(timeout = 10000)
    public void anErrorOfTheAgentsOwnLogIsCountedNotLoggedIntoItself() throws Exception {
        Feedback out = new Feedback("self-feed-error") {
            @Override
            protected void process(List<String> items) {
                throw new StackOverflowError("always fails");
            }
        };
        savedTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(out);
        out.getSubmitQueue().clear();
        long dropped = AgentDiagnostics.get(AgentDiagnostics.TRAPS_DROPPED);

        out.submit("record");
        out.runCycle();

        assertTrue("failed record was logged into the agent's own log", out.getSubmitQueue().isEmpty());
        assertEquals(dropped + 1, AgentDiagnostics.get(AgentDiagnostics.TRAPS_DROPPED));
    }

    @Test(timeout = 10000)
    public void aFailedFlushOfTheAgentsOwnLogIsCountedNotLoggedIntoItself() throws Exception {
        final List<String> received = new CopyOnWriteArrayList<String>();
        final AtomicInteger flushErrors = new AtomicInteger(1);
        Feedback out = new Feedback("self-feed-flush") {
            @Override
            protected void process(List<String> items) {
                received.addAll(items);
            }

            @Override
            protected void flush() {
                if (flushErrors.getAndDecrement() > 0) {
                    throw new NoClassDefFoundError("bad flush");
                }
            }
        };
        out.start();
        try {
            // Read first: the swap replays earlier lines into the output, so the flush may fail at once.
            long dropped = AgentDiagnostics.get(AgentDiagnostics.TRAPS_DROPPED);
            savedTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(out);

            out.submit("record");
            assertDrainsEarly(out);
            out.submit("after");
            assertDrainsEarly(out);

            assertTrue(received.toString(), received.contains("after"));
            for (String line : received) {
                assertFalse("the failure was logged into itself: " + line, line.contains("[ZORKA-self-feed-flush]"));
            }
            assertEquals(dropped + 1, AgentDiagnostics.get(AgentDiagnostics.TRAPS_DROPPED));
        } finally {
            out.shutdown();
        }
    }

    @Test(timeout = 10000)
    public void aStoppedThreadEndsAlsoWhenItsItemThrowsAnError() throws Exception {
        Out out = new Out("stop-with-error", 1);
        startOut(out);
        out.submit("slow-error");
        assertTrue(out.entered.await(5, TimeUnit.SECONDS));
        Thread t = out.threads.get(0);

        out.shutdown();

        t.join(2000);
        assertFalse("thread still alive 2 s after shutdown during an item that threw an Error", t.isAlive());
    }
}
