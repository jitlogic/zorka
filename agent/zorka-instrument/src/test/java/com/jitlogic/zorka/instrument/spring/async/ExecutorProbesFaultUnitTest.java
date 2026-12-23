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

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Faults in the Probes of Spring's executors: processors that throw or return null, and values of unexpected types.
 * Every call keeps its result or its exception.
 */
public class ExecutorProbesFaultUnitTest extends ExecutorTestBase {

    /** Runs of the faulty processors: the calls did reach them. */
    private final AtomicInteger faults = new AtomicInteger();
    private final SpyProcessor throwing = rec -> {
        faults.incrementAndGet();
        throw new IllegalStateException("injected fault");
    };
    private final SpyProcessor returningNull = rec -> {
        faults.incrementAndGet();
        return null;
    };

    /** Registers both Probes in place of the Module's, with these processors. */
    private void startWithProcessors(SpyProcessor track, SpyProcessor reject) {
        startWith("zabbix");
        SpyLib spy = f.agent().getSpyLib();
        spy.add(
            spy.instance("TRACK").onReturn(spy.fetchArg(ExecutorProbes.THIS, 0), track)
                .include(spy.byMethod(ExecutorProbes.SUPPORT, "initialize")),
            spy.instance("REJECTED").onError(spy.fetchError(ExecutorProbes.EX), reject)
                .include(spy.byMethod(ExecutorProbes.POOL_EXECUTOR, ExecutorProbes.ENTRY_POINTS)));
    }

    private void assertCallsUnchanged() throws Exception {
        Object pool = pool("testPool", null, 1, 1);
        Future<?> result = (Future<?>) app.call(APP, "submit", pool, (Callable<?>) () -> "result");
        assertEquals("result", result.get(10, TimeUnit.SECONDS));

        CountDownLatch release = new CountDownLatch(1);
        fill(pool, 1, 1, release);
        app.call(APP, "execute", pool, (Runnable) () -> { });
        try {
            app.call(APP, "execute", pool, (Runnable) () -> { });
            fail("not rejected");
        } catch (RuntimeException e) {
            assertSame(app.call(APP, "lastRejection"), e);
        }
        release.countDown();
        assertEquals("one initialize, one rejection", 2, faults.get());
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() throws Exception {
        startWithProcessors(throwing, throwing);
        assertCallsUnchanged();
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() throws Exception {
        startWithProcessors(returningNull, returningNull);
        assertCallsUnchanged();
    }

    /** An executor whose {@code executor} is no executor and whose names are no strings. */
    @SuppressWarnings("unused")
    private static final class OddExecutor {
        private final Object executor = "not an executor";
        private final Object beanName = 17;
        private final Object threadNamePrefix = new Object();
    }

    private static Map<String, Object> record(Object self, Object error) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(ExecutorProbes.THIS, self);
        rec.put(ExecutorProbes.EX, error);
        return rec;
    }

    @Test
    public void unexpectedTypesAreNeitherTrackedNorCounted() {
        start();
        Object rejection = app.call(APP, "rejection");

        f.run("EXECUTOR_TRACK", record(null, null), SpyLib.ON_RETURN);
        f.run("EXECUTOR_TRACK", record(new OddExecutor(), null), SpyLib.ON_RETURN);
        f.run("EXECUTOR_REJECTED", record(null, rejection), SpyLib.ON_ERROR);
        f.run("EXECUTOR_REJECTED", record(new OddExecutor(), null), SpyLib.ON_ERROR);
        f.run("EXECUTOR_REJECTED", record(new OddExecutor(), "not a Throwable"), SpyLib.ON_ERROR);
        scrape.cycle();
        assertTrue(GaugeScrape.containing(scrape.scrape(), "executor_").isEmpty());

        f.run("EXECUTOR_REJECTED", record(new OddExecutor(), rejection), SpyLib.ON_ERROR);
        scrape.cycle();
        assertEquals(1.0, GaugeScrape.sample(scrape.scrape(), "executor_rejected_total", name("OddExecutor")), 0);
    }
}
