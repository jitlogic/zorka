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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Faults in the Probes of Spring's executors: processors that throw, and values of unexpected types. Every call keeps
 * its result or its exception.
 */
public class ExecutorProbesFaultUnitTest extends ExecutorTestBase {

    /**
     * The engine guards every processor, so a processor of a Probe that throws is counted in the faults of its
     * Module and the call stays unchanged. The Probes here are built on a context whose {@code Dyn} throws, in a
     * Module of the agent other than {@code spring/async}, because the processors never throw on real objects.
     */
    @Test
    public void processorsThatThrowAreCountedAndLeaveTheCallsUnchanged() throws Exception {
        startWith("zabbix");
        ModuleSlot host = slot("zabbix");
        ModuleContext ctx = withThrowingDyn(host.context());
        new ExecutorProbes(ctx, ctx.group("async")).register();
        long before = host.faults().errors();

        Object pool = pool("testPool", null, 1, 1);
        assertEquals("fault of the pool's initialize", before + 1, host.faults().errors());
        Object sched = scheduler("sched");
        assertEquals("fault of the scheduler's initialize", before + 2, host.faults().errors());
        Future<?> result = (Future<?>) app.call(APP, "submit", pool, (Callable<?>) () -> "result");
        assertEquals("result", result.get(10, TimeUnit.SECONDS));
        assertEquals("no fault of an accepted task", before + 2, host.faults().errors());

        CountDownLatch release = new CountDownLatch(1);
        fill(pool, 1, 1, release);
        app.call(APP, "execute", pool, NOTHING);
        assertRejected(() -> app.call(APP, "execute", pool, NOTHING));
        assertEquals("fault of the full pool's rejection", before + 3, host.faults().errors());
        release.countDown();

        app.call(APP, "shutdown", sched);
        assertRejected(() -> app.call(APP, "schedule", sched, NOTHING));
        assertEquals("fault of the scheduler's rejection", before + 4, host.faults().errors());

        Object simple = app.call(APP, "simple", "job-");
        app.call(APP, "shutdown", simple);
        assertRejected(() -> app.call(APP, "submit", simple, (Callable<?>) () -> null));
        assertEquals("one fault, though submit calls execute", before + 5, host.faults().errors());
        assertRejected(() -> app.call(APP, "submit", simple, (Callable<?>) () -> null));
        assertEquals("the guard was released after the fault", before + 6, host.faults().errors());

        scrape.cycle();
        assertTrue(GaugeScrape.containing(scrape.scrape(), "executor_").isEmpty());
    }

    private ModuleSlot slot(String id) {
        for (ModuleSlot s : f.slots()) {
            if (id.equals(s.id())) {
                return s;
            }
        }
        throw new AssertionError("no Module " + id + " in " + f.createdModules());
    }

    /** @return the context, but for a {@code Dyn} whose every call throws */
    private static ModuleContext withThrowingDyn(final ModuleContext real) {
        final Dyn dyn = (Dyn) Proxy.newProxyInstance(Dyn.class.getClassLoader(), new Class<?>[] {Dyn.class},
            (proxy, m, args) -> {
                throw new IllegalStateException("injected fault: Dyn." + m.getName());
            });
        return (ModuleContext) Proxy.newProxyInstance(ModuleContext.class.getClassLoader(),
            new Class<?>[] {ModuleContext.class}, (proxy, m, args) -> {
                if ("dyn".equals(m.getName())) {
                    return dyn;
                }
                try {
                    return m.invoke(real, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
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
