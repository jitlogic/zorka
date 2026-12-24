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
package com.jitlogic.zorka.instrument.spring.scheduling;

import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Whatever the processors of {@code spring/scheduling} do and whatever they meet, runs return or throw what the
 * application's methods do, and subscribers get their signals.
 */
public class SchedulingFaultUnitTest extends SchedulingTestBase {

    private static final String[] PROBES = {
        "SCHEDULED_RUN", "SCHEDULED_REACTIVE_NAME", "SCHEDULED_REACTIVE_BEGIN", "SCHEDULED_REACTIVE_END"};

    private int faults;
    private int ran;

    /** Registers the Probe again, with each of its processors replaced by what {@code wrap} makes. */
    private void replace(String name, UnaryOperator<SpyProcessor> wrap) {
        SpyLib spy = f.agent().getSpyLib();
        SpyDefinition sdef = f.sdefs().get(name);
        spy.add(spy.instance(name)
            .onEnter(wrapped(sdef, SpyLib.ON_ENTER, wrap))
            .onReturn(wrapped(sdef, SpyLib.ON_RETURN, wrap))
            .onError(wrapped(sdef, SpyLib.ON_ERROR, wrap))
            .onSubmit(wrapped(sdef, SpyLib.ON_SUBMIT, wrap))
            .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0])));
    }

    private static SpyDefArg[] wrapped(SpyDefinition sdef, int stage, UnaryOperator<SpyProcessor> wrap) {
        List<SpyDefArg> args = new ArrayList<SpyDefArg>(sdef.getProbes(stage));
        for (SpyProcessor p : sdef.getProcessors(stage)) {
            args.add(wrap.apply(p));
        }
        return args.toArray(new SpyDefArg[0]);
    }

    /** One good and one failing run of each form, and a cancelled one. */
    private void assertRunsUnchanged() {
        int before = ran;
        ((Runnable) call("scheduled", call("foo", (Runnable) () -> ran++))).run();
        assertEquals(before + 1, ran);
        RuntimeException e = new IllegalStateException("app");
        assertThrown(e, (Runnable) call("scheduled", call("foo", (Runnable) () -> {
            throw e;
        })));

        List<Object> subscribers = new ArrayList<Object>();
        List<Runnable> open = new ArrayList<Runnable>();
        Runnable reactive = (Runnable) call("reactive", (Consumer<Object>) subscribers::add, open);
        reactive.run();
        reactive.run();
        reactive.run();
        assertEquals(subscribers, open);
        call("complete", subscribers.get(0));
        call("error", subscribers.get(1), e);
        assertEquals("the signals arrived", subscribers.subList(2, 3), open);
        call("cancel", subscribers.get(2));
    }

    private static void assertThrown(Throwable expected, Runnable run) {
        try {
            run.run();
        } catch (RuntimeException e) {
            assertSame(expected, e);
            return;
        }
        fail("no exception");
    }

    /** One Probe after the other, so that each meets the state the good ones made. */
    private void assertHarmless(UnaryOperator<SpyProcessor> wrap) throws Exception {
        for (String probe : PROBES) {
            start("zorka.log.exceptions", "no");
            faults = 0;
            replace(probe, wrap);
            assertRunsUnchanged();
            assertTrue(probe, faults > 0);
            stopAgent();
        }
    }

    @Test
    public void processorsThatThrowLeaveTheRunsUnchanged() throws Exception {
        assertHarmless(p -> rec -> {
            faults++;
            throw new IllegalStateException("injected fault");
        });
    }

    @Test
    public void processorsThatFailAfterTheirWorkLeaveTheRunsUnchanged() throws Exception {
        assertHarmless(p -> rec -> {
            faults++;
            p.process(rec);
            throw new IllegalStateException("injected fault");
        });
    }

    @Test
    public void processorsThatReturnNullLeaveTheRunsUnchanged() throws Exception {
        assertHarmless(p -> rec -> {
            faults++;
            return null;
        });
    }

    @Test
    public void aRunWithoutABeanOrMethodFailsAsWithoutTheAgent() throws Exception {
        start();
        Method tick = Runnable.class.getMethod("run");

        for (Runnable run : new Runnable[] {
            (Runnable) call("scheduled", null, tick), (Runnable) call("scheduled", "bean", null)}) {
            try {
                run.run();
                fail("no exception");
            } catch (NullPointerException e) {
                // the reflective call's own
            }
        }

        assertTrue(spans("job").isEmpty());
        assertNoMetrics();
    }

    @Test
    public void aSubscriberWithoutARunIsLeftAlone() {
        start();
        List<Object> subscribers = new ArrayList<Object>();
        List<Runnable> open = new ArrayList<Runnable>();
        ((Runnable) call("unnamed", (Consumer<Object>) subscribers::add, open)).run();

        call("cancel", subscribers.get(0));
        call("error", subscribers.get(0), new IllegalStateException("app"));

        assertTrue(open.isEmpty());
        assertTrue(spans("job").isEmpty());
        assertNoMetrics();
    }

    private static class Bean {
    }

    @Test
    public void aNameIsMadeOfAnyClassButOnlyOfAMethod() throws Exception {
        Method run = Runnable.class.getMethod("run");

        assertEquals("Bean.run", ScheduledProbes.jobName(new Bean(), run));
        assertEquals("SchedulingFaultUnitTest$1.run", ScheduledProbes.jobName(new Object() { }, run));
        assertEquals("SchedulingFaultUnitTest.run", ScheduledProbes.jobName((Runnable) () -> { }, run));
        assertEquals("Bean.run", ScheduledProbes.jobName(new SchedulingFaultUnitTest$Bean$$SpringCGLIB$$0(), run));
        assertNull(ScheduledProbes.jobName(null, run));
        assertNull(ScheduledProbes.jobName(new Bean(), null));
        assertNull(ScheduledProbes.jobName(new Bean(), "run"));
    }
}

/** Named as the class of Spring's CGLIB proxy of a nested class. */
class SchedulingFaultUnitTest$Bean$$SpringCGLIB$$0 {
}
