/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.spring.startup;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Whatever the processors of {@code SPRING_STARTUP} do and whatever they meet, {@code run} ends with its own result
 * or exception.
 */
public class SpringStartupFaultUnitTest extends SpringStartupTestBase {

    private static final String SDEF = "SPRING_STARTUP";
    private static final int[] STAGES = {SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT};

    /** What the forced processor does in place of its work. */
    private interface Fault {
        SpyProcessor of(SpyProcessor real);
    }

    private final AtomicInteger faults = new AtomicInteger();

    private int processors() {
        start();
        int count = 0;
        for (int stage : STAGES) {
            count += f.sdefs().get(SDEF).getProcessors(stage).size();
        }
        stopAgent();
        return count;
    }

    private void assertReturns(Object expected, Object application) {
        assertSame(expected, run(application));
    }

    private void assertThrows(RuntimeException expected) {
        try {
            run(application(() -> {
                throw expected;
            }));
            fail("no exception");
        } catch (RuntimeException e) {
            assertSame(expected, e);
        }
    }

    /** A run that returns, one that fails and one that is abandoned, with each processor faulty in turn. */
    private void assertFaultsHarmless(Fault fault) {
        int count = processors();
        assertTrue(count > 0);
        for (int at = 0; at < count; at++) {
            start();
            // the Probe again, with its processor number `replaced`, counted over all stages, replaced by a fault
            int replaced = at;
            AtomicInteger position = new AtomicInteger();
            f.agent().getSpyLib().add(f.sdefs().get(SDEF)
                .mapProcessors(p -> position.getAndIncrement() == replaced ? fault.of(p) : p));
            faults.set(0);
            Object context = context(Collections.singletonMap("spring.application.name", "shop"));

            assertReturns(context, application(() -> context));
            assertThrows(new IllegalStateException("broken bean"));
            assertThrows((RuntimeException) app.call(APP, "abandoned"));

            assertTrue("processor " + at + " did not run", faults.get() > 0);
            stopAgent();
        }
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() {
        assertFaultsHarmless(real -> rec -> {
            faults.incrementAndGet();
            throw new IllegalStateException("injected fault");
        });
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() {
        assertFaultsHarmless(real -> rec -> {
            faults.incrementAndGet();
            return null;
        });
    }

    /**
     * The {@code service.name} of the one Span of a run that returns, in a fresh agent.
     *
     * @param mainApplicationClass what the getter of the application returns (a RuntimeException is thrown)
     * @param environment          the environment of the returned context; null: the run returns no context
     */
    private Object serviceName(Object mainApplicationClass, Supplier<Object> environment) {
        start();
        Object context = environment != null ? app.call(APP, "context", environment.get()) : null;
        assertReturns(context, app.call(APP, "application", mainApplicationClass,
            (Callable<Object>) () -> context));
        Object name = attr(onlySpan(), "service.name");
        stopAgent();
        return name;
    }

    private Object environment(Object applicationName) {
        return app.call(APP, "environment", Collections.singletonMap("spring.application.name", applicationName));
    }

    @Test
    public void unexpectedValuesLeaveTheCallsUnchanged() {
        // loaded outside the agent's TransformingLoader: the same class in every agent of this test
        Object main = SpringStartupFaultUnitTest.class;

        assertEquals("SpringStartupFaultUnitTest", serviceName(main, null));
        assertEquals("SpringStartupFaultUnitTest", serviceName(main, () -> null));
        assertEquals("SpringStartupFaultUnitTest", serviceName(main, () -> new Object()));
        assertEquals("SpringStartupFaultUnitTest",
            serviceName(main, () -> environment(new IllegalStateException("no property"))));
        assertEquals("SpringStartupFaultUnitTest", serviceName(main, () -> environment(42)));
        assertNull(serviceName("not a class", null));
        assertNull(serviceName(new IllegalStateException("no main class"), null));
    }
}
