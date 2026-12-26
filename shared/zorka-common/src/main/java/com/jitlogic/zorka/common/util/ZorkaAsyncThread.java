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
package com.jitlogic.zorka.common.util;

import com.jitlogic.zorka.common.ZorkaDrainable;
import com.jitlogic.zorka.common.ZorkaService;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.impl.ZorkaLoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * Implements asunchronous processing thread with submit queue.
 *
 * @param <T> type of elements in a queue
 *            <p/>
 *            TODO factor out direct processing functionality (exposing process(), flush(), open(), close() etc.)
 */
public abstract class ZorkaAsyncThread<T> implements Runnable, ZorkaService, ZorkaSubmitter<T>, ZorkaDrainable {

    /** Logger */
    protected final Logger log = LoggerFactory.getLogger(this.getClass());

    /** Queue length */
    protected int qlen;

    /** Submit queue */
    protected BlockingQueue<T> submitQueue;

    /** The submit queue again, for its counts; null without a queue. */
    private CountingQueue<T> counts;

    /** Thred name (will be prefixed with ZORKA-) */
    private final String name;

    /** Processing thread will be working as long as this attribute value is true */
    private final AtomicBoolean running = new AtomicBoolean(false); // TODO use volatile here

    /** Thread object representing actual processing thread. */
    private volatile Thread thread;

    protected boolean countTraps = true;

    /** Maximum number of items taken from queue at once. */
    private int plen;
    
    /** Sleeping interval in milliseconds */
    private long interval = 0l ;

    /** See {@link #canTake}. False for every thread that is not told otherwise: it never asks. */
    private final boolean mayWait;

    /** Guards {@link #drains} and wakes up the thread between two cycles. */
    private final Object pauseLock = new Object();

    /** Number of {@link #drain} calls at work; while there are any, the thread does not pause between cycles. */
    private int drains;

    /**
     * Counts its items for {@link #drain}, here because subclasses use the queue directly. An item is pending from
     * before it is queued until the cycle that took it has processed and flushed it.
     */
    private static final class CountingQueue<T> extends BoundedQueue<T> {

        final AtomicLong pending = new AtomicLong();
        final AtomicLong processed = new AtomicLong();

        /** Items taken in the current cycle; used by the processing thread only. */
        private int taken;

        CountingQueue(int capacity) {
            super(capacity);
        }

        @Override
        public boolean offer(T item) {
            pending.incrementAndGet();
            boolean queued = false;
            try {
                queued = super.offer(item);
            } finally {
                if (!queued) {
                    pending.decrementAndGet();
                }
            }
            return queued;
        }

        @Override
        public boolean offer(T item, long timeout, TimeUnit unit) throws InterruptedException {
            pending.incrementAndGet();
            boolean queued = false;
            try {
                queued = super.offer(item, timeout, unit);
            } finally {
                if (!queued) {
                    pending.decrementAndGet();
                }
            }
            return queued;
        }

        @Override
        public T take() throws InterruptedException {
            T item = super.take();
            taken++;
            return item;
        }

        @Override
        public int drainTo(Collection<? super T> target, int max) {
            int n = super.drainTo(target, max);
            taken += n;
            return n;
        }

        /** In this order: a {@link #drain} reads the two the other way round, so it never misses an item. */
        void cycleDone() {
            processed.addAndGet(taken);
            pending.addAndGet(-taken);
            taken = 0;
        }
    }

    public ZorkaAsyncThread(String name) {
        this(name, 256, 2);
    }

    /**
     * Standard constructor.
     *
     * @param name thread name
     * @param plen
     */
    public ZorkaAsyncThread(String name, int qlen, int plen) {
        this(name, qlen, plen, false);
    }

    /**
     * Constructor for a thread that cannot always process items.
     *
     * @param name thread name
     * @param plen
     * @param mayWait true: items stay in the queue while {@link #canTake} is false; false: it is never asked
     */
    protected ZorkaAsyncThread(String name, int qlen, int plen, boolean mayWait) {
        this.mayWait = mayWait;
        this.name = "ZORKA-" + name;
        this.plen = plen;
        this.qlen = qlen;
        if (qlen > 0) {
            submitQueue = counts = new CountingQueue<T>(qlen);
        }
    }
    
    /**
     * Constructor with interval
     *
     * @param name thread name
     * @param plen
     * @param interval in seconds
     */
    public ZorkaAsyncThread(String name, int qlen, int plen, int interval) {
    	this(name, qlen, plen);
    	
    	// convert to millis
        this.interval = interval * 1000L;
    }
    

    /**
     * This method starts thread.
     */
    public void start() {
        synchronized (this) {
            if (thread == null) {
                try {
                    open();
                    if (qlen > 0) {
                        thread = AgentThreadFactory.newThread(this);
                        thread.setName(name);
                        thread.setDaemon(true);
                        running.set(true);
                        thread.start();
                        log.debug("Started new thread for output: {}", this.name);
                    }
                } catch (Exception e) {
                    handleError("Error starting thread", e);
                }
            }
        }
    }

    /**
     * This method causes thread to stop (soon): it also wakes it up when it waits for items or sleeps. An item being
     * processed at that moment may be cut short.
     */
    public void stop() {
        running.set(false);
        synchronized (this) {
            if (thread != null) {
                thread.interrupt();
            }
        }
    }

    @Override
    public void run() {
        init();
        while (running.get()) {
            try {
                runCycle();
            } catch (Throwable e) {
                // Here and not in runCycle(), which subclasses override.
                cycleFailed("Error in processing cycle [" + name + "]", e);
            }

            try {
                pause();
            } catch (InterruptedException e) {
                if (running.get()) {
                    log.error("Interrupted sleeping", e);
                }
            }
        }

        synchronized (this) {
            close();
            thread = null;
        }
    }

    /** Waits {@link #interval} between two cycles; a {@link #drain} ends the wait. */
    private void pause() throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(interval);
        synchronized (pauseLock) {
            long left;
            while (drains == 0 && (left = end - System.nanoTime()) > 0) {
                TimeUnit.NANOSECONDS.timedWait(pauseLock, left);
            }
        }
    }

    /**
     * Takes the next item from the submit queue (waiting for it, and until {@link #canTake}), together with up to
     * {@code plen - 1} more already queued, and processes them. Items are handed to {@link #process} one at a time (see
     * {@link #processItem}).
     */
    public void runCycle() {
        try {
            log.trace("runCycle: waiting for input items");
            T obj = mayWait ? takeWhenAllowed() : submitQueue.take();
            if (obj != null) {
                log.trace("runCycle: got item, looking for more");
                List<T> lst = new ArrayList<T>(plen);
                lst.add(obj);
                if (plen > 1) {
                    submitQueue.drainTo(lst, plen-1);
                }
                log.trace("runCycle: processing {} items", lst.size());
                for (T item : lst) {
                    processItem(item);
                }
                flush();
            }
        } catch (InterruptedException e) {
            if (running.get()) {
                log.error("Cannot perform run cycle", e);
            }
        } finally {
            cycleDone();
        }
    }

    /**
     * Ends a cycle: the items taken from the queue in it count as processed for {@link #drain}. A subclass that
     * overrides {@link #runCycle} calls this on the processing thread, after it has processed and flushed them.
     */
    protected void cycleDone() {
        counts.cycleDone();
    }

    /**
     * Whether items can be processed now. While not, they stay in the queue. Asked only when the constructor was told
     * so, by any thread. Takes no lock, does not wait and logs nothing: the thread asks between its look at the queue
     * and its park, and anything that parks there may use up a {@link #wakeUp}.
     */
    protected boolean canTake() {
        return true;
    }

    /** Lets the thread ask {@link #canTake} again: called, from any thread, after its answer may have changed. */
    protected final void wakeUp() {
        LockSupport.unpark(thread);
    }

    private boolean mustWait() {
        return mayWait && !canTake();
    }

    /**
     * Waits until an item is there and may be processed, and only then takes it: also a thread that waits on an empty
     * queue when {@link #canTake} becomes false leaves the next item in the queue.
     */
    private T takeWhenAllowed() throws InterruptedException {
        while (submitQueue.peek() == null || !canTake()) {
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }
            // Nothing may come between the look and the park: it could use up the permit of a wakeUp()
            LockSupport.park(this);
        }
        // Returns at once, as nobody else takes items; not poll(), which drain() would not count
        return submitQueue.take();
    }

    /**
     * Submits object to a queue.
     *
     * @param obj object to be submitted
     * @return true when the object was queued (or processed directly); false when the queue was full (on a platform
     * thread: stayed full for 1 ms, unless items have to wait) or the submit failed: the object is lost and the caller
     * counts it
     */
    public boolean submit(T obj) {

        if (log.isTraceEnabled()) {
            log.trace("Submitting: " + obj);
        }

        try {
            if (qlen > 0) {
                return enqueue(obj);
            } else {
                process(Collections.singletonList(obj));
                return true;
            }
        } catch (Exception e) {
            log.error("Error submitting item [" + name + "]", e);
            return false;
        }
    }

    /**
     * Puts an object into the submit queue. With the queue full, a platform thread waits up to 1 ms for room. A virtual
     * thread never waits: on JDK 25 it may miss the wake-up of a later wait of its own (JDK-8369227). Nor does any
     * thread while items have to wait ({@link #canTake}), as no room is made then. Wakes up a thread that may wait.
     *
     * @return false when there was no room
     */
    protected final boolean enqueue(T obj) {
        boolean queued = offer(obj);
        if (queued && mayWait) {
            wakeUp();
        }
        return queued;
    }

    private boolean offer(T obj) {
        if (submitQueue.offer(obj)) {
            return true;
        }
        if (VirtualThreads.isCurrent() || mustWait()) {
            return false;
        }
        try {
            return submitQueue.offer(obj, 1, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            // The caller is an application thread: give it its interrupt flag back
            // and do not drop the record because of it (plain offer ignores the flag).
            Thread.currentThread().interrupt();
            log.debug("Caller interrupted while submitting [{}], retrying without wait", name);
            return submitQueue.offer(obj);
        }
    }


    /**
     * Processes items taken from the submit queue. A {@link RuntimeException} or an {@link Error} thrown from here
     * loses only the item it was called for: the thread logs it and goes on with the next item.
     *
     * @param obj items to process
     */
    protected abstract void process(List<T> obj);

    /**
     * Processes one item, guarding the thread and the items behind it against anything {@link #process} throws.
     *
     * @param item item to process
     */
    private void processItem(T item) {
        try {
            process(Collections.singletonList(item));
        } catch (Throwable e) {
            cycleFailed("Error processing item [" + name + "]", e);
        }
    }

    /**
     * Logs a failure of the processing thread once, with the output name, and never throws: the thread goes on. When
     * this output is the agent's own log, a line would be submitted back to this same queue and fail again: the
     * failure is counted in {@code TRAPS_DROPPED} instead.
     */
    private void cycleFailed(String message, Throwable e) {
        try {
            if (ZorkaLoggerFactory.getInstance().getTrapper() == this) {
                AgentDiagnostics.inc(AgentDiagnostics.TRAPS_DROPPED);
            } else if (log.isDebugEnabled()) {
                log.warn(message, e);
            } else {
                log.warn(message + ": " + ThrowableUtil.text(e));
            }
        } catch (Throwable ignored) {
            // Logging can fail too, e.g. after an OutOfMemoryError; there is nowhere left to say so.
        }
    }


    /**
     * Override this method if some resources have to be allocated
     * before thread starts (eg. network socket).
     */
    public void open() {

    }

    /**
     * Override this method if some resources need to be allocated
     * in the background thread before starting processing work.
     */
    protected void init() {

    }


    /**
     * Override this method if some resources have to be disposed
     * after thread stops (eg. network socket)
     */
    public void close() {

    }


    /**
     * Flushes unwritten data to disk if necessary.
     */
    protected void flush() {

    }

    /**
     * Waits until every item queued before this call is processed and flushed. Returns at once when there is no
     * running thread to do it, or when items have to wait ({@link #canTake}), also when that begins during the call.
     */
    @Override
    public void drain(long timeoutMs) {
        Thread t = thread;
        if (counts == null || t == null || mustWait()) {
            return;
        }
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        long pending = counts.pending.get();
        long target = pending + counts.processed.get();
        pauseBetweenCycles(false);
        try {
            while (running.get() && t.isAlive() && counts.pending.get() > 0 && counts.processed.get() < target
                    && !mustWait() && System.nanoTime() - end < 0) {
                Thread.sleep(10);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            pauseBetweenCycles(true);
        }
    }

    private void pauseBetweenCycles(boolean on) {
        synchronized (pauseLock) {
            drains += on ? -1 : 1;
            pauseLock.notifyAll();
        }
    }

    public void shutdown() {
        close();
        stop();
    }

    /**
     * Error handling method - called when processing errors occur.
     *
     * @param message error message
     * @param e       exception object
     */
    protected void handleError(String message, Throwable e) {
        if (log != null) {
            log.error(message, e);
        }
    }

    public void disableTrapCounter() {
        countTraps = false;
    }

    public BlockingQueue<T> getSubmitQueue() {
        return submitQueue;
    }

    public int getQueueLength() {
        return qlen;
    }
}
