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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.spring.async;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Assume;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** {@code @Async} calls through the transformed fakes of Spring's classes, on real threads. */
public class AsyncModuleUnitTest extends AsyncTestBase {

    private static final Executor INLINE = Runnable::run;

    private static Callable<Object> failing(RuntimeException e) {
        return () -> {
            throw e;
        };
    }

    private static void assertFails(Throwable expected, Future<?> future) throws Exception {
        try {
            future.get(10, TimeUnit.SECONDS);
            fail("no exception");
        } catch (ExecutionException e) {
            assertSame(expected, e.getCause());
        }
    }

    /** The fake compiles to the synthetic method Spring has, else the other tests prove nothing. */
    @Test
    public void theFakeHasTheLambdaMethodOfSpring() throws Exception {
        start();
        List<String> lambdas = new ArrayList<String>();
        for (Method m : app.loadClass(AsyncProbes.INTERCEPTOR).getDeclaredMethods()) {
            if (m.getName().startsWith("lambda$")) {
                List<String> args = new ArrayList<String>();
                for (Class<?> c : m.getParameterTypes()) {
                    args.add(c.getName());
                }
                lambdas.add(m.getName() + args);
            }
        }
        assertEquals(Collections.singletonList("lambda$invoke$0[" + AsyncProbes.INVOCATION_TYPE + ", "
            + AsyncProbes.METHOD_TYPE + "]"), lambdas);
    }

    @Test
    public void anAsyncCallIsAChildSpanOnThePoolThread() throws Exception {
        start();
        Object interceptor = interceptor(pool, "work-", "workPool");
        int before = tableSize();
        CountDownLatch busy = new CountDownLatch(1);
        pool.execute(() -> {
            try {
                busy.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        Future<?> result = (Future<?>) traced(() -> async(interceptor, "work", () -> Thread.currentThread().getName()));
        assertEquals("handed off", before + 1, tableSize());
        Thread.sleep(20);
        busy.countDown();

        assertEquals("adhoc-3", result.get(10, TimeUnit.SECONDS));
        awaitWorker();
        TraceRecord span = onlySpan("async");
        SpanContexts.assertChild(onlySpan("outer"), span);
        assertEquals("Worker.work", attr(span, "code.function.name"));
        assertEquals("workPool", attr(span, "executor.name"));
        Object wait = attr(span, "async.queue.wait");
        assertTrue("async.queue.wait " + wait, wait instanceof Long && (Long) wait >= 20);
        assertFalse(error(span));
        assertEquals("the hand-off is gone", before, tableSize());
        assertNull(onWorker(() -> f.module(AsyncModule.class).probes.resumed.get()));
    }

    @Test
    public void anAsyncCallOnAVirtualThreadIsTheSameSpan() throws Exception {
        Method startVirtual = null;
        try {
            startVirtual = Thread.class.getMethod("startVirtualThread", Runnable.class);
        } catch (NoSuchMethodException e) {
            Assume.assumeTrue("no virtual threads on this JDK", false);
        }
        final Method sv = startVirtual;
        final List<Thread> threads = Collections.synchronizedList(new ArrayList<Thread>());
        start();
        Object interceptor = interceptor(task -> {
            try {
                threads.add((Thread) sv.invoke(null, task));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }, "work-", "workPool");

        Future<?> result = (Future<?>) traced(() -> async(interceptor, "work", () -> "done"));

        assertEquals("done", result.get(10, TimeUnit.SECONDS));
        threads.get(0).join(10000);
        TraceRecord span = onlySpan("async");
        SpanContexts.assertChild(onlySpan("outer"), span);
        assertEquals("Worker.work", attr(span, "code.function.name"));
        assertEquals("workPool", attr(span, "executor.name"));
        assertTrue(attr(span, "async.queue.wait") instanceof Long);
        assertEquals(0, tableSize());
    }

    private Object executorName(String prefix, String beanName) throws Exception {
        start();
        Object interceptor = interceptor(pool, prefix, beanName);
        traced(() -> async(interceptor, "work", () -> null));
        awaitWorker();
        return attr(onlySpan("async"), "executor.name");
    }

    @Test
    public void withoutABeanNameTheExecutorNameIsTheThreadNamePrefix() throws Exception {
        assertEquals("work", executorName("work-", null));
    }

    @Test
    public void anExecutorWithoutNamesIsNamedAfterItsThread() throws Exception {
        assertEquals("adhoc", executorName(null, null));
    }

    @Test
    public void aCallThatRunsInlineAddsNoSpanAndNoErrorToTheCaller() throws Exception {
        start();
        Object interceptor = interceptor(INLINE, "work-", "workPool");
        RuntimeException e1 = new IllegalStateException("void"), e2 = new IllegalStateException("future");

        Future<?> failed = (Future<?>) traced(() -> {
            async(interceptor, "fire", failing(e1));
            return async(interceptor, "work", failing(e2));
        });

        assertFails(e2, failed);
        assertEquals(Collections.<Throwable>singletonList(e1), uncaught(interceptor));
        assertEquals(0, spans("async").size());
        TraceRecord outer = onlySpan("outer");
        assertFalse(error(outer));
        assertNull(attr(outer, "executor.name"));
    }

    @Test
    public void aCallThatRunsInlineInAnAsyncTaskDoesNotMarkItsSpan() throws Exception {
        start();
        Object outerTask = interceptor(pool, "work-", "workPool"), inline = interceptor(INLINE, null, null);
        RuntimeException e = new IllegalStateException("inner");

        traced(() -> async(outerTask, "work", () -> {
            async(inline, "fire", failing(e));
            assertFails(e, async(inline, "work", failing(e)));
            return null;
        }));
        awaitWorker();

        assertFalse(error(onlySpan("async")));
        assertEquals(Collections.<Throwable>singletonList(e), uncaught(inline));
    }

    /** The flag of the outer frame is back after an inline call: its own failure still marks its Span. */
    @Test
    public void aTaskThatFailsAfterAnInlineCallIsAnError() throws Exception {
        start();
        Object outerTask = interceptor(pool, "work-", "workPool"), inline = interceptor(INLINE, null, null);
        RuntimeException e = new IllegalStateException("outer");

        traced(() -> async(outerTask, "fire", () -> {
            async(inline, "work", () -> null);
            throw e;
        }));
        awaitWorker();

        assertTrue(error(onlySpan("async")));
        assertEquals(Collections.<Throwable>singletonList(e), uncaught(outerTask));
    }

    @Test
    public void aCallOutsideAnySpanMakesNoneAndNothingStaysOnTheThread() throws Exception {
        start();
        Object interceptor = interceptor(pool, "work-", "workPool");
        traced(() -> async(interceptor, "work", () -> null));
        awaitWorker();
        assertEquals(1, spans("async").size());

        for (int i = 0; i < 2; i++) {
            assertEquals("r", async(interceptor, "work", () -> "r").get(10, TimeUnit.SECONDS));
        }
        awaitWorker();

        assertEquals(1, spans("async").size());
        assertEquals(1, spans("outer").size());
        assertEquals(0, tableSize());
    }

    @Test
    public void failingTasksGiveErrorSpansAndTheirExceptionsArriveUnchanged() throws Exception {
        start();
        Object interceptor = interceptor(pool, "work-", "workPool");
        RuntimeException e1 = new IllegalStateException("future"), e2 = new IllegalStateException("void");

        Future<?> failed = (Future<?>) traced(() -> {
            async(interceptor, "fire", failing(e2));
            return async(interceptor, "work", failing(e1));
        });

        assertFails(e1, failed);
        awaitWorker();
        assertEquals(Collections.<Throwable>singletonList(e2), uncaught(interceptor));
        List<TraceRecord> spans = spans("async");
        assertEquals(2, spans.size());
        for (TraceRecord span : spans) {
            assertTrue("" + attr(span, "code.function.name"), error(span));
            SpanContexts.assertChild(onlySpan("outer"), span);
        }
        assertFalse(error(onlySpan("outer")));
    }

    @Test
    public void withTheGroupOffNoProbeIsRegistered() {
        start("async.instrument", "no");

        assertEquals(Collections.singleton("OUTER"), f.sdefs().keySet());
    }
}
