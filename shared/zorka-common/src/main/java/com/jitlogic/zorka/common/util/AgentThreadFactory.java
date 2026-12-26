/*
 * Copyright (c) 2012-2026 Rafał Lewczuk All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jitlogic.zorka.common.util;

import java.util.concurrent.LinkedTransferQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/**
 * The only place that constructs an {@link AgentThread}. A thread inherits from the thread that constructs it: its
 * context class loader and {@link InheritableThreadLocal}s. By default that is the calling thread. An agent that runs
 * inside the application switches to a thread of its own ({@link #useConstructingThread()}), so that no agent thread
 * holds anything of an application thread, whoever asks for it.
 * <p>
 * A caller never waits forever: a failure of the constructor is passed back to it, and a request that the constructing
 * thread does not take before it ends is constructed by the caller itself.
 */
public final class AgentThreadFactory {

    /** The constructing thread; null = threads are constructed on the calling thread. */
    private static volatile Constructing constructing;

    private AgentThreadFactory() {
    }

    /** @return a new, not started thread; name and flags are set by the caller */
    public static AgentThread newThread(Runnable target) {
        return newThread(target, null, false);
    }

    /** @return a new, not started thread of this name; flags are set by the caller */
    public static AgentThread newThread(Runnable target, String name) {
        return newThread(target, name, true);
    }

    private static AgentThread newThread(Runnable target, String name, boolean named) {
        Constructing c = constructing;
        if (c == null || c.ended || c.constructsOnCaller()) {
            return construct(target, name, named);
        }
        return c.handOver(target, name, named);
    }

    /**
     * From now on the thread {@code ZORKA-threads}, constructed here on the calling thread, constructs for all
     * threads but the calling one. A {@code ZORKA-threads} of an earlier call is ended.
     */
    public static synchronized void useConstructingThread() {
        Constructing c = new Constructing(Thread.currentThread());
        c.thread.start();
        Constructing previous = constructing;
        constructing = c;
        if (previous != null) {
            previous.end();
        }
    }

    /** Ends {@code ZORKA-threads}; threads are constructed directly again. */
    public static synchronized void constructDirectly() {
        Constructing c = constructing;
        constructing = null;
        if (c != null) {
            c.end();
        }
    }

    private static AgentThread construct(Runnable target, String name, boolean named) {
        return named ? new AgentThread(target, name) : new AgentThread(target);
    }

    /** One thread asked for: handed to the constructing thread and back. Once finished, it holds nothing. */
    private static final class Request {

        static final int NEW = 0, TAKEN = 1, DONE = 2, WITHDRAWN = 3;

        /** {@link #NEW} goes to {@link #TAKEN} and then {@link #DONE}, or to {@link #WITHDRAWN} by the caller. */
        final AtomicInteger state = new AtomicInteger(NEW);
        final boolean named;
        Runnable target;
        String name;
        Thread waiter;
        /** Set before {@link #DONE}, as is {@link #failure}. */
        AgentThread thread;
        Throwable failure;

        Request(Runnable target, String name, boolean named, Thread waiter) {
            this.target = target;
            this.name = name;
            this.named = named;
            this.waiter = waiter;
        }

        /** Drops all references: a queue or a stale queue node may still refer to the request itself. */
        void clear() {
            target = null;
            name = null;
            waiter = null;
            thread = null;
            failure = null;
        }

        /** Takes the result of a {@link #DONE} request. */
        AgentThread result() {
            AgentThread result = thread;
            Throwable thrown = failure;
            clear();
            if (thrown instanceof Error) {
                throw (Error) thrown;
            }
            if (thrown != null) {
                throw (RuntimeException) thrown; // the constructor declares no checked exception
            }
            return result;
        }
    }

    /**
     * The constructing thread with its queue of requests. It only runs constructors: it logs nothing and takes no lock,
     * as the thread that asks may hold any lock of the agent.
     */
    private static final class Constructing implements Runnable {

        /** The thread that switched this on: it constructs directly. */
        private final Thread owner;

        private final LinkedTransferQueue<Request> requests = new LinkedTransferQueue<Request>();

        final AgentThread thread;

        private volatile boolean stopped;

        /** True when {@link #thread} takes no more requests. */
        volatile boolean ended;

        Constructing(Thread owner) {
            this.owner = owner;
            this.thread = construct(this, "ZORKA-threads", true);
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY);
        }

        boolean constructsOnCaller() {
            Thread current = Thread.currentThread();
            return current == owner || current == thread;
        }

        void end() {
            stopped = true;
            thread.interrupt();
        }

        /**
         * Hands a request over and waits for the thread. The request is offered before {@link #ended} is read, and the
         * constructing thread sets {@link #ended} before it empties the queue: one of the two sees the other.
         * <p>
         * A virtual caller does not park: on JDK 25 it may miss the wake-up of an untimed park (JDK-8369227, see
         * {@link BoundedQueue}), and it may hold a lock of the agent here.
         */
        AgentThread handOver(Runnable target, String name, boolean named) {
            Request request = new Request(target, name, named, Thread.currentThread());
            boolean virtual = VirtualThreads.isCurrent();
            boolean interrupted = false;
            requests.offer(request);
            try {
                while (request.state.get() != Request.DONE) {
                    if (ended && request.state.compareAndSet(Request.NEW, Request.WITHDRAWN)) {
                        request.clear();
                        return construct(target, name, named);
                    }
                    if (virtual) {
                        Thread.yield();
                    } else {
                        LockSupport.park(this);
                        // An interrupt does not end the wait; an interrupted thread would not park again.
                        if (Thread.interrupted()) {
                            interrupted = true;
                        }
                    }
                }
                return request.result();
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        @Override
        public void run() {
            try {
                while (!stopped) {
                    try {
                        serve(requests.take());
                    } catch (InterruptedException e) {
                        // by end(), and then the loop ends
                    }
                }
            } finally {
                ended = true;
                for (Request request = requests.poll(); request != null; request = requests.poll()) {
                    LockSupport.unpark(request.waiter);
                }
            }
        }

        /** A method of its own, so that no local of the waiting loop holds a request. */
        private static void serve(Request request) {
            if (!request.state.compareAndSet(Request.NEW, Request.TAKEN)) {
                return;
            }
            Thread waiter = request.waiter;
            try {
                request.thread = construct(request.target, request.name, request.named);
            } catch (Throwable e) {
                request.failure = e;
            }
            request.target = null;
            request.name = null;
            request.state.set(Request.DONE);
            LockSupport.unpark(waiter);
        }
    }
}
