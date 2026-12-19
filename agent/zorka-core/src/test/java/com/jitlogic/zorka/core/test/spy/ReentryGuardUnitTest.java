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
package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.DispatchingSubmitter;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** Re-entry guard: instrumented fixture methods run through the real {@link DispatchingSubmitter}. */
public class ReentryGuardUnitTest extends BytecodeInstrumentationFixture {

    private static final String GCLASS = "com.jitlogic.zorka.core.test.spy.support.GuardFixtureClass";

    private final AtomicInteger outerEnter = new AtomicInteger(), outerReturn = new AtomicInteger();
    private final AtomicInteger innerEnter = new AtomicInteger(), innerReturn = new AtomicInteger();

    @Before
    public void useRealSubmitter() {
        MainSubmitter.setSubmitter(new DispatchingSubmitter(engine));
    }

    private static final SpyProcessor DROP = record -> null;

    private static final SpyProcessor FAULT = record -> {
        throw new IllegalStateException("processor fault");
    };

    private static SpyProcessor count(AtomicInteger counter) {
        return record -> {
            counter.incrementAndGet();
            return record;
        };
    }

    /** Definition counting its ENTER and RETURN processor runs on one method. */
    private SpyDefinition counting(String name, String method, String guard, AtomicInteger enter, AtomicInteger ret) {
        SpyDefinition sdef = spy.instance(name)
                .onEnter(count(enter)).onReturn(count(ret))
                .include(spy.byMethod(GCLASS, method));
        return guard != null ? sdef.guard(guard) : sdef;
    }

    private Object fixture() throws Exception {
        return instantiate(engine, GCLASS);
    }

    private void call(Object obj, String method, int times) throws Exception {
        for (int i = 0; i < times; i++) {
            invoke(obj, method);
        }
    }

    private void addOuterAndInner(String outerGuard, String innerGuard) {
        engine.add(counting("outer", "outer", outerGuard, outerEnter, outerReturn));
        engine.add(counting("inner", "inner", innerGuard, innerEnter, innerReturn));
    }

    @Test
    public void testInnerCallSharingGuardSkipsAllItsProcessors() throws Exception {
        addOuterAndInner("g", "g");
        Object obj = fixture();

        call(obj, "outer", 100);

        assertEquals(100, outerEnter.get());
        assertEquals(100, outerReturn.get());
        assertEquals(0, innerEnter.get());
        assertEquals(0, innerReturn.get());
    }

    @Test
    public void testDirectInnerCallsRunTheirProcessors() throws Exception {
        addOuterAndInner("g", "g");
        Object obj = fixture();

        call(obj, "inner", 100);

        assertEquals(100, innerEnter.get());
        assertEquals(100, innerReturn.get());
        assertEquals(0, outerEnter.get());
    }

    @Test
    public void testSecondDefinitionWithSameGuardOnSameMethodCountsAsInnerCall() throws Exception {
        // One guard name per method invocation: the first definition's entry raises the guard, so the second one's
        // entry on the same invocation is an inner call.
        engine.add(counting("first", "other", "g", outerEnter, outerReturn));
        engine.add(counting("second", "other", "g", innerEnter, innerReturn));
        Object obj = fixture();

        call(obj, "other", 10);

        assertEquals(10, outerEnter.get());
        assertEquals(10, outerReturn.get());
        assertEquals(0, innerEnter.get());
        assertEquals(0, innerReturn.get());
    }

    @Test
    public void testDifferentGuardNamesAreIndependent() throws Exception {
        addOuterAndInner("g", "h");
        Object obj = fixture();

        call(obj, "outer", 100);

        assertEquals(100, outerEnter.get());
        assertEquals(100, innerEnter.get());
        assertEquals(100, innerReturn.get());
    }

    @Test
    public void testUnguardedDefinitionsAreNotAffected() throws Exception {
        addOuterAndInner("g", null);
        Object obj = fixture();

        call(obj, "outer", 10);

        assertEquals(10, innerEnter.get());
        assertEquals(10, innerReturn.get());
    }

    @Test
    public void testGuardIsReleasedAfterInnerCallThatThrew() throws Exception {
        engine.add(counting("outer", "outerCatching", "g", outerEnter, outerReturn));
        engine.add(counting("inner", "innerThrowing", "g", innerEnter, innerReturn));
        Object obj = fixture();

        call(obj, "outerCatching", 5);
        assertEquals(5, outerEnter.get());
        assertEquals("inner call is skipped inside outer", 0, innerEnter.get());

        call(obj, "innerThrowing", 5);
        assertEquals("guard released: inner runs again", 5, innerEnter.get());
    }

    @Test
    public void testGuardIsReleasedAfterOuterEnterChainDroppedTheRecord() throws Exception {
        engine.add(spy.instance("outer").onEnter(DROP).onReturn(count(outerReturn))
                .include(spy.byMethod(GCLASS, "outer")).guard("g"));
        engine.add(counting("inner", "inner", "g", innerEnter, innerReturn));
        Object obj = fixture();

        call(obj, "outer", 5);
        call(obj, "inner", 5);

        assertEquals(0, outerReturn.get());
        assertEquals(5, innerEnter.get());
        assertEquals(5, innerReturn.get());
    }

    @Test
    public void testGuardIsReleasedAfterProcessorThatThrew() throws Exception {
        engine.add(spy.instance("outer").onEnter(FAULT).onReturn(FAULT).include(spy.byMethod(GCLASS, "outer")).guard("g"));
        engine.add(counting("inner", "inner", "g", innerEnter, innerReturn));
        Object obj = fixture();

        call(obj, "outer", 5);
        call(obj, "inner", 5);

        assertEquals(5, innerEnter.get());
        assertEquals(5, innerReturn.get());
    }

    @Test
    public void testThreadsHaveTheirOwnGuardDepth() throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(2);
        Runnable hook = () -> {
            try {
                barrier.await(10, TimeUnit.SECONDS);   // both threads are inside outerHooked at the same time
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        engine.add(counting("outerHooked", "outerHooked", "g", outerEnter, outerReturn));
        engine.add(counting("inner", "inner", "g", innerEnter, innerReturn));
        final Object fx = fixture();
        Throwable[] failures = new Throwable[2];
        Thread[] threads = new Thread[2];
        for (int i = 0; i < 2; i++) {
            final int n = i;
            threads[i] = new Thread(() -> {
                try {
                    Object r = invoke(fx, "outerHooked", hook);
                    if (r instanceof Throwable) {
                        failures[n] = (Throwable) r;
                    }
                } catch (Exception e) {
                    failures[n] = e;
                }
            });
            threads[i].start();
        }
        for (Thread t : threads) {
            t.join(20000);
        }

        assertNull(failures[0]);
        assertNull(failures[1]);
        assertEquals("each thread gets its own outermost run", 2, outerEnter.get());
        assertEquals(2, outerReturn.get());
        assertEquals("inner (called from outerHooked) is skipped on both threads", 0, innerEnter.get());
    }

    @Test
    public void testInnerCallStaysPlainMethodCallInTraceWithoutGuardedProbeAttributes() throws Exception {
        int attr = symbols.symbolId("guarded");
        SpyProcessor attrProcessor = record -> {
            tracerObj.getHandler().newAttr(0, attr, "v");
            return record;
        };
        engine.add(spy.instance("outer").onEnter(attrProcessor)
                .include(spy.byMethod(GCLASS, "outer")).guard("g"));
        engine.add(spy.instance("inner").onEnter(attrProcessor)
                .include(spy.byMethod(GCLASS, "inner")).guard("g"));
        tracer.include(spy.byMethod(GCLASS, "~^[a-zA-Z_].*"));
        Object obj = fixture();

        invoke(obj, "outer");

        List<Object> actions = traceBuilder.listAttr("action");
        assertEquals(Arrays.<Object>asList("traceEnter", "newAttr", "traceEnter", "traceReturn", "traceReturn"), actions);
    }

    @Test
    public void testGuardNameMustNotBeNullOrEmpty() {
        try {
            spy.instance("x").guard(null);
            fail("null guard name");
        } catch (IllegalArgumentException e) {
            // expected
        }
        try {
            spy.instance("x").guard("");
            fail("empty guard name");
        } catch (IllegalArgumentException e) {
            // expected
        }
    }
}
