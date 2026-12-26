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

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpySubmitter;
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.jitlogic.zorka.core.spy.SpyLib.ON_ENTER;
import static com.jitlogic.zorka.core.spy.SpyLib.SF_IMMEDIATE;
import static org.junit.Assert.*;

/** {@link MainSubmitter#submit}: re-entry, disabling of the trace handler and errors of the submitter. */
public class MainSubmitterUnitTest {

    /** Handler recording whether it is disabled. */
    private static final class Handler extends LTraceHandler {
        volatile boolean off;
        int disables;

        Handler() {
            super(null, null, null);
        }

        @Override
        public void disable() {
            off = true;
            disables++;
        }

        @Override
        public void enable() {
            off = false;
        }
    }

    private static final class FakeTracer extends Tracer {
        private final ThreadLocal<Handler> handlers = ThreadLocal.withInitial(Handler::new);

        FakeTracer() {
            super(null, null, null);
        }

        @Override
        public Handler getHandler() {
            return handlers.get();
        }

        @Override
        public boolean submit(SymbolicRecord item) {
            return true;
        }

        @Override
        public void shutdown() {
        }
    }

    private final FakeTracer tracer = new FakeTracer();

    private final List<Integer> submitted = new ArrayList<>();

    @Before
    public void install() {
        MainSubmitter.setTracer(tracer);
    }

    @After
    public void uninstall() {
        MainSubmitter.setSubmitter(null);
        MainSubmitter.setTracer(null);
    }

    private void submit(int id) {
        MainSubmitter.submit(ON_ENTER, id, SF_IMMEDIATE, new Object[0]);
    }

    private void onSubmit(SpySubmitter submitter) {
        MainSubmitter.setSubmitter(submitter);
    }

    @Test
    public void testSubmitterRunsWithHandlerDisabled() {
        List<Boolean> off = new ArrayList<>();
        onSubmit((stage, id, flags, vals) -> off.add(tracer.getHandler().off));

        submit(1);

        assertEquals(1, off.size());
        assertTrue(off.get(0));
        assertFalse(tracer.getHandler().off);
    }

    @Test
    public void testNestedSubmitIsIgnoredAndLeavesHandlerDisabled() {
        List<Boolean> offAfterNested = new ArrayList<>();
        onSubmit((stage, id, flags, vals) -> {
            submitted.add(id);
            submit(id + 1);
            offAfterNested.add(tracer.getHandler().off);
        });

        submit(1);
        submit(10);

        assertEquals(List.of(1, 10), submitted);
        assertEquals(List.of(true, true), offAfterNested);
        assertEquals(2, tracer.getHandler().disables);
        assertFalse(tracer.getHandler().off);
    }

    @Test
    public void testErrorOfSubmitterIsCaughtAndNextSubmitArrives() {
        long errors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
        onSubmit((stage, id, flags, vals) -> {
            submitted.add(id);
            if (id == 1) {
                throw new Error("boom");
            }
        });

        submit(1);
        assertFalse(tracer.getHandler().off);
        submit(2);

        assertEquals(List.of(1, 2), submitted);
        assertEquals(errors + 1, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }

    @Test
    public void testOtherThreadIsNotBlockedBySubmitInProgress() throws Exception {
        CountDownLatch inside = new CountDownLatch(1), release = new CountDownLatch(1);
        List<Integer> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
        onSubmit((stage, id, flags, vals) -> {
            seen.add(id);
            if (id == 1) {
                inside.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        Thread blocked = new Thread(() -> submit(1));
        blocked.start();
        assertTrue(inside.await(10, TimeUnit.SECONDS));

        submit(2);

        assertEquals(List.of(1, 2), seen);
        release.countDown();
        blocked.join(10000);
        assertFalse(blocked.isAlive());
    }

    @Test
    public void testTracerSwappedDuringSubmitReleasesTheHandlerItDisabled() {
        TraceHandler first = tracer.getHandler();
        FakeTracer other = new FakeTracer();
        onSubmit((stage, id, flags, vals) -> MainSubmitter.setTracer(other));

        submit(1);

        assertFalse(((Handler) first).off);
        assertEquals(0, other.getHandler().disables);
    }

    @Test
    public void testWithoutTracerSubmissionIsSkippedAndNothingIsThrown() {
        long errors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
        onSubmit((stage, id, flags, vals) -> submitted.add(id));
        MainSubmitter.setTracer(null);

        submit(1);

        assertTrue(submitted.isEmpty());
        assertEquals(errors + 1, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));

        MainSubmitter.setTracer(tracer);
        submit(2);
        assertEquals(List.of(2), submitted);
    }

    @Test
    public void testWithoutSubmitterHandlerIsReleased() {
        submit(1);

        assertFalse(tracer.getHandler().off);
    }

    /** A failed start of the Embedded Agent leaves woven methods without a tracer: they must not fill the log. */
    @Test
    public void testWithoutTracerTheTracerProbesLogNothing() {
        MemoryTrapper log = new MemoryTrapper();
        ZorkaTrapper old = ZorkaLoggerFactory.getInstance().swapTrapper(log);
        try {
            log.drain(); // takes over what the replaced one held
            MainSubmitter.setTracer(null);

            MainSubmitter.traceEnter(1);
            MainSubmitter.traceReturn();
            MainSubmitter.traceError(new IllegalStateException("boom"));

            assertEquals("[]", log.getAll().toString());
        } finally {
            ZorkaLoggerFactory.getInstance().swapTrapper(old);
        }
    }
}
