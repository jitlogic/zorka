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
package com.jitlogic.zorka.core.test.spy.support;

import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Instrumented by the context hand-off tests: each method is a Probe site that hands the task over (the Probe fetches
 * it into {@code TASK}). Tasks are only ever seen as {@link Runnable} here, because every fixture class is loaded
 * through a loader of its own.
 */
public class HandOffFixture {

    /** Span "P" of the global minimum time; hands the task off, then gives it to the executor. */
    public void viaExecutor(Executor executor, Runnable task) {
        executor.execute(task);
    }

    /** Like {@link #viaExecutor} but the Span "P" is always kept. */
    public void viaExecutorKept(Executor executor, Runnable task) {
        executor.execute(task);
    }

    /** Like {@link #viaExecutor} but "P" stays open until the latch opens (10 s at most) and is kept at 10 s only. */
    public void viaExecutorAwait(Executor executor, Runnable task, CountDownLatch latch) {
        executor.execute(task);
        await(latch);
    }

    /** Like {@link #viaExecutorAwait} but "P" is always kept: a short child ends while its kept parent is open. */
    public void viaExecutorKeptAwait(Executor executor, Runnable task, CountDownLatch latch) {
        executor.execute(task);
        await(latch);
    }

    /** Hands off through the direct call form. */
    public void viaExecutorDirect(Executor executor, Runnable task) {
        executor.execute(task);
    }

    /** Span "P" whose context is one that drops the trace, then a hand-off. */
    public void viaExecutorDropped(Executor executor, Runnable task) {
        executor.execute(task);
    }

    /** Begins an Async Span keyed by the task instead of handing it off. */
    public void viaExecutorAsync(Executor executor, Runnable task) {
        executor.execute(task);
    }

    /** Hands off, then starts a platform thread; returns it. */
    public Thread viaThread(Runnable task) {
        Thread t = new Thread(task);
        t.start();
        return t;
    }

    /** Hands off, then starts a virtual thread through reflection (agent tests compile for Java 8). */
    public Thread viaVirtualThread(Runnable task) {
        try {
            return (Thread) Thread.class.getMethod("startVirtualThread", Runnable.class).invoke(null, task);
        } catch (InvocationTargetException e) {
            throw new RuntimeException(e.getCause());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** Hands off, then runs the task on the calling thread (caller-runs policy). */
    public void inline(Runnable task) {
        task.run();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
