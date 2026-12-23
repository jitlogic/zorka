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

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.ModuleSnapshot;
import org.junit.Test;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.sample;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The gauges of Spring's thread pools, tracked where {@code ExecutorConfigurationSupport.initialize()} returns. */
public class ExecutorGaugesUnitTest extends ExecutorTestBase {

    /** Instances with a pool size series. */
    private List<String> tracked() {
        return GaugeScrape.containing(scrape.scrape(), "executor_pool_size{");
    }

    @Test
    public void aFullPoolShowsItsThreadsAndQueueAndThenItsCompletedTasks() throws Exception {
        start();
        CountDownLatch release = new CountDownLatch(1);
        Object pool = pool("testPool", null, 2, 10);
        fill(pool, 12, 2, release);
        scrape.cycle();

        List<String> text = scrape.scrape();
        assertEquals(2.0, sample(text, "executor_active", name("testPool")), 0);
        assertEquals(10.0, sample(text, "executor_queue", name("testPool")), 0);
        assertEquals(2.0, sample(text, "executor_pool_size", name("testPool")), 0);
        assertEquals(2.0, sample(text, "executor_pool_max", name("testPool")), 0);
        assertEquals(0.0, sample(text, "executor_completed", name("testPool")), 0);
        assertEquals(2.0, f.zabbix("executor.active[testPool]"));
        assertEquals(10.0, f.zabbix("executor.queue[testPool]"));
        assertEquals(2.0, f.zabbix("executor.size[testPool]"));
        assertEquals(2.0, f.zabbix("executor.max[testPool]"));
        String discovery = String.valueOf(f.zabbix("executor.discovery"));
        assertTrue(discovery, discovery.contains("{#NAME}") && discovery.contains("\"testPool\""));

        release.countDown();
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        do {
            Thread.sleep(10);
            scrape.cycle();
            text = scrape.scrape();
        } while (sample(text, "executor_completed", name("testPool")) < 12 && System.nanoTime() < end);
        assertEquals(12.0, sample(text, "executor_completed", name("testPool")), 0);
        assertEquals(12.0, f.zabbix("executor.completed[testPool]"));
        assertEquals(0.0, sample(text, "executor_active", name("testPool")), 0);
        assertEquals(0.0, sample(text, "executor_queue", name("testPool")), 0);
    }

    @Test
    public void aSchedulerShowsItsDelayedTasksAndTheUnboundedMaximumOfTheJdk() {
        start();
        Object sched = scheduler("sched");
        for (int i = 0; i < 3; i++) {
            app.call(APP, "schedule", sched, (Runnable) () -> { });
        }
        scrape.cycle();

        List<String> text = scrape.scrape();
        assertEquals(3.0, sample(text, "executor_queue", name("sched")), 0);
        assertEquals(1.0, sample(text, "executor_pool_size", name("sched")), 0);
        assertEquals(2147483647.0, sample(text, "executor_pool_max", name("sched")), 0);
    }

    @Test
    public void aPoolWithoutBeanNameHasTheNameOfItsThreads() {
        start();
        pool(null, "mail-", 1, 1);
        scrape.cycle();

        assertEquals(1, tracked().size());
        assertEquals(0.0, sample(scrape.scrape(), "executor_pool_size", name("mail")), 0);
    }

    @Test
    public void anExecutorThatIsNoThreadPoolIsNotTracked() {
        start();
        app.call(APP, "holder", "fork", (ExecutorService) ForkJoinPool.commonPool());
        app.call(APP, "holder", "none", null);
        scrape.cycle();

        assertTrue(tracked().toString(), tracked().isEmpty());
    }

    /** A pool that counts the reads of its getters. */
    private static final class CountingPool extends ThreadPoolExecutor {

        private final AtomicInteger reads = new AtomicInteger();

        CountingPool() {
            super(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>());
        }

        @Override
        public int getActiveCount() {
            reads.incrementAndGet();
            return super.getActiveCount();
        }

        @Override
        public int getPoolSize() {
            reads.incrementAndGet();
            return super.getPoolSize();
        }

        @Override
        public int getMaximumPoolSize() {
            reads.incrementAndGet();
            return super.getMaximumPoolSize();
        }

        @Override
        public long getCompletedTaskCount() {
            reads.incrementAndGet();
            return super.getCompletedTaskCount();
        }
    }

    @Test
    public void onlyTheCollectionCycleReadsThePool() {
        start();
        CountingPool pool = new CountingPool();
        app.call(APP, "holder", "counting", pool);
        assertEquals(0, pool.reads.get());

        scrape.cycle();
        assertEquals(4, pool.reads.get());
    }

    @Test
    public void aPoolInitializedTwiceIsTrackedOnce() {
        start();
        Object holder = app.call(APP, "holder", "twice", new CountingPool());
        app.call(APP, "initializeAgain", holder);
        scrape.cycle();
        app.call(APP, "initializeAgain", holder);
        scrape.cycle();

        assertEquals(tracked().toString(), 1, tracked().size());
        assertTrue(tracked().get(0), tracked().get(0).contains(name("twice")));
    }

    @Test
    public void withTheGroupOffNothingIsTrackedOrDeclared() {
        start("async.instrument", "no");
        pool("testPool", null, 2, 10);
        scrape.cycle();

        assertTrue(GaugeScrape.containing(scrape.scrape(), "executor_").isEmpty());
        for (String key : f.agent().getZabbixKeyRegistry().names()) {
            assertFalse(key, key.startsWith("executor."));
        }
        ModuleCatalog.Entry entry = BuiltinModules.catalog().entries().stream()
            .filter(e -> e.id().equals("spring/async")).findFirst().get();
        for (String line : ModuleSnapshot.lines(f, entry)) {
            assertFalse(line, line.toLowerCase(Locale.ROOT).contains("executor"));
        }
    }
}
