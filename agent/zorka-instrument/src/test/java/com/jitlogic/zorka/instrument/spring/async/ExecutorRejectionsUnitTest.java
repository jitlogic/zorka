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

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;

import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.sample;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The counter of rejected tasks: one per call of the application, whichever entry point it takes. */
public class ExecutorRejectionsUnitTest extends ExecutorTestBase {

    private static final Runnable NOTHING = () -> { };

    /** Runs a call that must be rejected; the caller gets the very exception Spring threw. */
    private void assertRejected(Runnable call) {
        try {
            call.run();
        } catch (RuntimeException e) {
            assertEquals("org.springframework.core.task.TaskRejectedException", e.getClass().getName());
            assertSame(app.call(APP, "lastRejection"), e);
            return;
        }
        fail("not rejected");
    }

    /** The Prometheus text after a collection cycle. */
    private List<String> collected() {
        scrape.cycle();
        return scrape.scrape();
    }

    private double rejected(String executor) {
        return sample(collected(), "executor_rejected_total", name(executor));
    }

    private void assertNoneRejected() {
        assertTrue(GaugeScrape.containing(collected(), "executor_rejected_total{").isEmpty());
    }

    @Test
    public void aTaskAFullPoolRejectsIsCountedUnderTheNameOfThePool() throws Exception {
        start();
        CountDownLatch release = new CountDownLatch(1);
        Object pool = pool("testPool", null, 2, 10);
        fill(pool, 12, 2, release);
        assertNoneRejected();

        assertRejected(() -> app.call(APP, "execute", pool, NOTHING));
        assertEquals(1.0, rejected("testPool"), 0);
        assertEquals(1L, ((Number) f.zabbix("executor.rejected.count[testPool]")).longValue());

        assertRejected(() -> app.call(APP, "submit", pool, (Callable<?>) () -> null));
        assertEquals(2.0, rejected("testPool"), 0);
        release.countDown();
    }

    @Test
    public void aSchedulerCountsTheTasksItCannotSchedule() {
        start();
        Object sched = scheduler("sched");
        app.call(APP, "shutdown", sched);

        assertRejected(() -> app.call(APP, "schedule", sched, NOTHING));
        assertEquals(1.0, rejected("sched"), 0);
    }

    @Test
    public void nestedEntryPointsCountOnce() {
        start();
        Object simple = app.call(APP, "simple", "job-");
        app.call(APP, "shutdown", simple);

        assertRejected(() -> app.call(APP, "submit", simple, (Callable<?>) () -> null));
        assertEquals(1.0, rejected("job"), 0);
        assertRejected(() -> app.call(APP, "execute", simple, NOTHING));
        assertEquals(2.0, rejected("job"), 0);
    }

    @Test
    public void anExecutorWithoutAnyNameHasThatOfItsClass() {
        start();
        Object simple = app.call(APP, "simple", "");
        app.call(APP, "shutdown", simple);

        assertRejected(() -> app.call(APP, "execute", simple, NOTHING));
        assertEquals(1.0, rejected("SimpleAsyncTaskExecutor"), 0);
    }

    @Test
    public void anyOtherExceptionIsNotCounted() {
        start();
        Object pool = pool("testPool", null, 1, 1);
        try {
            app.call(APP, "execute", pool, null);
            fail("no exception");
        } catch (NullPointerException e) {
            // the JDK pool's own
        }
        assertNoneRejected();
    }

    @Test
    public void withTheGroupOffNothingIsCounted() {
        start("async.instrument", "no");
        Object pool = pool("testPool", null, 1, 1);
        app.call(APP, "shutdown", pool);

        assertRejected(() -> app.call(APP, "execute", pool, NOTHING));
        assertTrue(GaugeScrape.containing(collected(), "executor_").isEmpty());
        assertNull(f.sdefs().get("EXECUTOR_REJECTED"));
    }
}
