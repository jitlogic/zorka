/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.core.test.metrics;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.metrics.*;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.Assert.*;

/**
 * When, on which thread and under which locks a subscriber of the metrics is called: through {@link MetricStore},
 * {@link MetricCollector} and the scheduler. The rows are those of a test source, one for each metric of the store.
 */
public class MetricSubscriptionsUnitTest {

    /** One row for each metric; ids are never used again. */
    private static final class MetricPerRow implements MetricRowSource {

        private final AtomicLong ids = new AtomicLong();
        private final MetricStore store;

        MetricPerRow(MetricStore store) {
            this.store = store;
        }

        @Override
        public View open() {
            Map<StoredMetric<?>, Long> given = new IdentityHashMap<StoredMetric<?>, Long>();
            return () -> {
                List<StoredMetric<?>> metrics = store.metrics();
                List<Object[]> rows = new ArrayList<Object[]>();
                for (Iterator<Map.Entry<StoredMetric<?>, Long>> it = given.entrySet().iterator(); it.hasNext(); ) {
                    Map.Entry<StoredMetric<?>, Long> e = it.next();
                    if (!metrics.contains(e.getKey())) {
                        rows.add(new Object[] {MetricRow.REMOVE, e.getValue()});
                        it.remove();
                    }
                }
                for (StoredMetric<?> m : metrics) {
                    if (!given.containsKey(m)) {
                        long id = ids.incrementAndGet();
                        given.put(m, id);
                        rows.add(new Object[] {MetricRow.ADD, id, MetricRow.GAUGE, m.definition().otelName()});
                    }
                }
                return rows;
            };
        }
    }

    /** Keeps each call as one text, for example {@code "-a +b"}; a wrong row fails the call. */
    private static class Subscriber implements Consumer<List<Object[]>> {

        final List<String> calls = Collections.synchronizedList(new ArrayList<String>());
        final Map<Long, String> series = new HashMap<Long, String>();

        @Override
        public void accept(List<Object[]> rows) {
            StringBuilder call = new StringBuilder();
            for (Object[] row : rows) {
                Long id = (Long) row[MetricRow.ID];
                if (row[MetricRow.OPERATION].equals(MetricRow.ADD)) {
                    String name = (String) row[MetricRow.NAME];
                    assertNull("added twice", series.put(id, name));
                    call.append(" +").append(name);
                } else {
                    String name = series.remove(id);
                    assertNotNull("removed, but not there", name);
                    call.append(" -").append(name);
                }
            }
            calls.add(call.toString().trim());
        }
    }

    private TaskScheduler saved;
    private TestTaskScheduler scheduler;
    private MetricLogCapture log;
    private MetricStore store;
    private MetricSubscriptions subscriptions;
    private MetricCollector collector;
    private long errors;

    @Before
    public void setUp() {
        saved = TaskScheduler.instance();
        scheduler = TestTaskScheduler.instance();
        log = new MetricLogCapture();
        errors = errors();
        newStore(10000, 10000);
    }

    @After
    public void restore() throws Exception {
        log.close();
        use(saved);
    }

    private static void use(TaskScheduler scheduler) throws Exception {
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, scheduler);
    }

    private void newStore(int interval, int delay) {
        store = new MetricStore(() -> 2);
        subscriptions = new MetricSubscriptions(new MetricPerRow(store));
        collector = new MetricCollector(store, 7, () -> interval, () -> delay, "metrics.interval", subscriptions);
        store.addListener(collector);
    }

    private static long errors() {
        return AgentDiagnostics.get(AgentDiagnostics.BRIDGE_ERRORS);
    }

    private StoredMetric<?> declare(String name) {
        return store.declare(new MetricDefinition(MetricKind.GAUGE, name, "1", null), null);
    }

    private void cycle() {
        scheduler.runCycle("*");
    }

    private static void await(String what, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (!condition.getAsBoolean()) {
            assertTrue(what, System.nanoTime() < deadline);
            Thread.sleep(1);
        }
    }

    @Test
    public void theFirstCallHasEverythingAndComesBeforeSubscribeReturns() {
        declare("a");
        declare("b");
        AtomicReference<Thread> thread = new AtomicReference<Thread>();
        Subscriber s = new Subscriber() {
            @Override
            public void accept(List<Object[]> rows) {
                thread.set(Thread.currentThread());
                super.accept(rows);
            }
        };

        subscriptions.subscribe(s);

        assertEquals(Collections.singletonList("+a +b"), s.calls);
        assertSame(Thread.currentThread(), thread.get());
    }

    @Test
    public void theFirstCallComesAlsoWithoutAnyMetric() {
        Subscriber s = new Subscriber();
        subscriptions.subscribe(s);
        assertEquals(Collections.singletonList(""), s.calls);
    }

    @Test
    public void laterCallsHaveOnlyChangesRemovalsFirst() {
        StoredMetric<?> a = declare("a");
        Subscriber s = new Subscriber();
        subscriptions.subscribe(s);
        cycle();
        declare("b");
        store.release(a);
        assertEquals("before the cycle", Collections.singletonList("+a"), s.calls);

        cycle();
        cycle();

        assertEquals(Arrays.asList("+a", "-a +b"), s.calls);
    }

    /** The values of the interval are those of the cycle, and an export that fails takes nothing from a subscriber. */
    @Test
    public void aCycleCallsAfterTheRollAndBeforeTheExport() {
        StoredCall call = (StoredCall) store.declare(
                new MetricDefinition(MetricKind.CALL, "a", "s", null, "route"), null);
        List<String> order = new ArrayList<String>();
        Subscriber s = new Subscriber();
        subscriptions.subscribe(rows -> {
            s.accept(rows);
            order.add("peak " + call.lastIntervalPeak());
        });
        store.onCollect(() -> order.add("observer"));
        collector.exportTo(record -> {
            order.add("export");
            throw new IllegalStateException("no connection");
        });
        call.enter();
        call.record(1000L, null, "/x");
        declare("b");

        cycle();

        assertEquals(Arrays.asList("peak 0", "observer", "peak 1", "export"), order);
        assertEquals(Arrays.asList("+a", "+b"), s.calls);
    }

    @Test
    public void eachSubscriberHasItsOwnState() {
        declare("a");
        Subscriber first = new Subscriber();
        Runnable end = subscriptions.subscribe(first);
        declare("b");
        Subscriber second = new Subscriber();
        subscriptions.subscribe(second);
        cycle();
        end.run();
        declare("c");
        cycle();

        assertEquals(Arrays.asList("+a", "+b"), first.calls);
        assertEquals(Arrays.asList("+a +b", "+c"), second.calls);
    }

    @Test
    public void noCallIsMadeUnderTheLockOfTheStore() {
        StoredMetric<?> a = declare("a");
        List<Boolean> locked = new ArrayList<Boolean>();
        subscriptions.subscribe(rows -> locked.add(Thread.holdsLock(store)));
        StoredMetric<?> b = declare("b");
        cycle();
        store.release(a);
        store.release(b);
        scheduler.runSingle();

        assertEquals("first call, cycle, last run", Arrays.asList(false, false, false), locked);
    }

    @Test(timeout = 30000)
    public void whileTheFirstCallRunsACycleWaitsWithTheNext() throws Exception {
        declare("a");
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        Subscriber s = new Subscriber() {
            @Override
            public void accept(List<Object[]> rows) {
                super.accept(rows);
                inside.countDown();
                try {
                    goOn.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
        };
        Thread application = new Thread(() -> subscriptions.subscribe(s));
        application.start();
        inside.await();
        declare("b");

        Thread cycle = new Thread(collector);
        cycle.start();
        await("the cycle does not wait", () -> cycle.getState() == Thread.State.BLOCKED);
        assertEquals(Collections.singletonList("+a"), s.calls);
        goOn.countDown();
        cycle.join();
        application.join();

        assertEquals(Arrays.asList("+a", "+b"), s.calls);
    }

    @Test
    public void afterTheLastMetricIsGoneThereIsOneMoreRunWithoutObservers() {
        StoredMetric<?> a = declare("a");
        StoredMetric<?> b = declare("b");
        Subscriber s = new Subscriber();
        subscriptions.subscribe(s);
        int[] observed = {0};
        store.onCollect(() -> observed[0]++);

        store.release(a);
        assertEquals("a metric is left", 0, scheduler.runSingle());
        store.release(b);
        assertEquals("called under the lock of the store", Collections.singletonList("+a +b"), s.calls);

        assertTrue("the cycles have ended", scheduler.getScheduled().isEmpty());
        assertEquals(1, scheduler.runSingle());
        assertEquals(0, scheduler.runSingle());
        assertEquals(2, s.calls.size());
        assertTrue(s.series.isEmpty());
        assertEquals(0, observed[0]);
    }

    @Test
    public void withoutASubscriberTheLastMetricSchedulesNothing() {
        subscriptions.subscribe(new Subscriber()).run();
        store.release(declare("a"));
        assertEquals(0, scheduler.runSingle());
    }

    /** A subscriber has the rows of its first call also when the collector could never be scheduled. */
    @Test
    public void aSchedulerThatRefusesDoesNotReachTheStore() throws Exception {
        AtomicBoolean refuseSingle = new AtomicBoolean();
        List<Runnable> single = new ArrayList<Runnable>();
        use(new TaskScheduler() {
            @Override
            public ScheduledFuture<?> schedule(Runnable runnable, long interval, long delay) {
                throw new IllegalStateException("no thread");
            }

            @Override
            public void scheduleOnce(Runnable runnable) {
                if (refuseSingle.get()) {
                    throw new IllegalStateException("no thread");
                }
                single.add(runnable);
            }
        });
        StoredMetric<?> a = declare("a");
        Subscriber s = new Subscriber();
        subscriptions.subscribe(s);
        store.release(a);
        assertEquals(1, single.size());
        single.get(0).run();
        assertEquals(Arrays.asList("+a", "-a"), s.calls);

        refuseSingle.set(true);
        long before = AgentDiagnostics.get(AgentDiagnostics.PMON_ERRORS);
        store.release(declare("b"));

        assertEquals(before + 1, AgentDiagnostics.get(AgentDiagnostics.PMON_ERRORS));
        assertNull(store.find("b"));
    }

    @Test
    public void afterTheEndNoCallBegins() {
        Subscriber s = new Subscriber();
        Runnable end = subscriptions.subscribe(s);
        declare("a");
        end.run();
        end.run();
        cycle();
        assertEquals(Collections.singletonList(""), s.calls);
    }

    @Test
    public void aConsumerCanEndItsOwnSubscription() {
        Runnable[] end = new Runnable[1];
        Subscriber s = new Subscriber() {
            @Override
            public void accept(List<Object[]> rows) {
                super.accept(rows);
                if (end[0] != null) {
                    end[0].run();
                }
            }
        };
        end[0] = subscriptions.subscribe(s);
        declare("a");
        cycle();
        declare("b");
        cycle();
        assertEquals(Arrays.asList("", "+a"), s.calls);
        assertEquals(errors, errors());
    }

    @Test(timeout = 30000)
    public void theEndDoesNotWaitForARunningCallWhoseFailureIsNoneThen() throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch ended = new CountDownLatch(1);
        Runnable end = subscriptions.subscribe(rows -> {
            if (!rows.isEmpty()) {
                inside.countDown();
                try {
                    ended.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                throw new IllegalStateException("the registry is closed");
            }
        });
        declare("a");
        Thread cycle = new Thread(collector);
        cycle.start();
        inside.await();

        end.run();
        assertTrue("the call has ended", cycle.isAlive());
        ended.countDown();
        cycle.join();

        assertEquals(errors, errors());
        assertEquals(Collections.emptyList(), log.lines(ZorkaLogLevel.WARN, ""));
    }

    /** Ending it while the rows are made is still before the call. */
    @Test
    public void anEndWhileTheRowsAreMadeIsInTime() {
        Runnable[] end = new Runnable[1];
        MetricSubscriptions own = new MetricSubscriptions(() -> () -> {
            if (end[0] != null) {
                end[0].run();
            }
            return Collections.singletonList(new Object[] {MetricRow.ADD, 1L});
        });
        store.addListener(new MetricCollector(store, 7, () -> 10000, () -> 10000, "metrics.interval", own));
        int[] calls = {0};
        end[0] = own.subscribe(rows -> calls[0]++);
        declare("a");
        cycle();
        assertEquals(1, calls[0]);
    }

    @Test
    public void aConsumerThatThrowsStaysAndDisturbsNobody() {
        ((StoredGauge) declare("a")).set(1);
        int[] calls = {0};
        Consumer<List<Object[]>> failing = rows -> {
            calls[0]++;
            throw new NoSuchMethodError("call " + calls[0]);
        };
        subscriptions.subscribe(failing);
        Subscriber other = new Subscriber();
        subscriptions.subscribe(other);
        int[] exports = {0};
        collector.exportTo(record -> {
            exports[0]++;
            return true;
        });
        declare("b");
        cycle();
        cycle();
        declare("c");
        cycle();

        assertEquals("not called again without a change", 3, calls[0]);
        assertEquals(Arrays.asList("+a", "+b", "+c"), other.calls);
        assertEquals(3, exports[0]);
        assertEquals(3, errors() - errors);
        assertEquals(1, log.lines(ZorkaLogLevel.WARN, "The service metrics failed: ").size());
        assertEquals("with its stack trace", 1, log.thrown(ZorkaLogLevel.WARN, "").size());

        subscriptions.subscribe(failing);
        assertEquals("a new subscription", 2, log.lines(ZorkaLogLevel.WARN, "The service metrics failed: ").size());
    }

    @Test
    public void rowsThatCannotBeMadeAreAFailureToo() {
        Subscriber s = new Subscriber();
        new MetricSubscriptions(() -> () -> {
            throw new IllegalStateException("no rows");
        }).subscribe(s);
        assertEquals(Collections.emptyList(), s.calls);
        assertEquals(1, errors() - errors);
    }

    @Test
    public void withoutAConsumerNobodyIsSubscribed() {
        try {
            subscriptions.subscribe(null);
            fail("no exception");
        } catch (NullPointerException e) {
            assertEquals("consumer", e.getMessage());
        }
        store.release(declare("a"));
        assertEquals(0, scheduler.runSingle());
    }

    @Test(timeout = 30000)
    public void changesComeOnTheThreadOfTheScheduler() throws Exception {
        use(new TaskScheduler() { });
        newStore(5, 0);
        Map<String, String> threads = Collections.synchronizedMap(new HashMap<String, String>());
        Subscriber s = new Subscriber() {
            @Override
            public void accept(List<Object[]> rows) {
                super.accept(rows);
                threads.put(calls.get(calls.size() - 1), Thread.currentThread().getName());
            }
        };
        subscriptions.subscribe(s);

        StoredMetric<?> a = declare("a");
        await("no call with the metric", () -> threads.containsKey("+a"));
        store.release(a);
        await("no call with the removal", () -> threads.containsKey("-a"));

        // each further TaskScheduler of a JVM adds a number to the name
        assertTrue(threads.get("+a"), threads.get("+a").startsWith("ZORKA-scheduler"));
        assertEquals(threads.get("+a"), threads.get("-a"));
    }

    /** Threads subscribe, end, declare and release while cycles run; who stays has exactly the rows of the store. */
    @Test(timeout = 60000)
    public void concurrentSubscriptionsAndMetricsLoseNothing() throws Exception {
        use(new TaskScheduler() { });
        newStore(1, 0);
        AtomicReference<String> wrong = new AtomicReference<String>();
        long deadline = System.nanoTime() + 2_000_000_000L;
        ExecutorService threads = Executors.newCachedThreadPool();
        List<Future<List<Subscriber>>> subscribing = new ArrayList<Future<List<Subscriber>>>();
        List<Future<?>> declaring = new ArrayList<Future<?>>();
        try {
            for (int t = 0; t < 4; t++) {
                int seed = t;
                declaring.add(threads.submit(() -> {
                    // few names, so that all metrics are often gone
                    Random random = new Random(seed);
                    while (System.nanoTime() < deadline) {
                        StoredMetric<?> m = declare("m" + random.nextInt(3));
                        if (random.nextInt(4) == 0) {
                            Thread.yield();
                        }
                        store.release(m);
                    }
                }));
                subscribing.add(threads.submit((Callable<List<Subscriber>>) () -> {
                    List<Subscriber> staying = new ArrayList<Subscriber>();
                    while (System.nanoTime() < deadline) {
                        Thread caller = Thread.currentThread();
                        AtomicBoolean called = new AtomicBoolean();
                        Subscriber s = new Subscriber() {
                            @Override
                            public void accept(List<Object[]> rows) {
                                if (called.compareAndSet(false, true) && Thread.currentThread() != caller) {
                                    wrong.set("first call on " + Thread.currentThread());
                                }
                                super.accept(rows);
                            }
                        };
                        Runnable end = subscriptions.subscribe(s);
                        if (staying.size() < 5) {
                            staying.add(s);
                        } else {
                            end.run();
                        }
                    }
                    return staying;
                }));
            }
            for (Future<?> f : declaring) {
                f.get();
            }
            List<Subscriber> staying = new ArrayList<Subscriber>();
            for (Future<List<Subscriber>> f : subscribing) {
                staying.addAll(f.get());
            }
            for (Subscriber s : staying) {
                await("a row of a metric that is gone", () -> names(s).isEmpty());
            }
            declare("last");
            for (Subscriber s : staying) {
                await("no row of the last metric", () -> names(s).equals(Collections.singletonList("last")));
            }
        } finally {
            threads.shutdownNow();
        }
        assertNull(wrong.get());
        assertEquals(Collections.emptyList(), log.lines(ZorkaLogLevel.WARN, ""));
        assertEquals(errors, errors());
    }

    private static List<String> names(Subscriber s) {
        // the map is changed by the scheduler's thread, the list of calls is safe: play the calls again
        List<String> names = new ArrayList<String>();
        List<String> calls;
        synchronized (s.calls) {
            calls = new ArrayList<String>(s.calls);
        }
        for (String call : calls) {
            for (String row : call.split(" ")) {
                if (row.startsWith("+")) {
                    names.add(row.substring(1));
                } else if (row.startsWith("-")) {
                    names.remove(row.substring(1));
                }
            }
        }
        return names;
    }
}
