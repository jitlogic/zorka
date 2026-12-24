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
package com.jitlogic.zorka.instrument.libs.quartz;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Runs of Quartz jobs through transformed fakes of {@code Job} and {@code JobExecutionContext}. */
public class QuartzJobUnitTest extends QuartzTestBase {

    private int ran;

    private void run(String kind, String name) {
        int before = ran;
        execute(kind, name, FIRED, PLANNED, () -> ran++);
        assertEquals("the job ran", before + 1, ran);
    }

    /** A run that throws Quartz's own exception. */
    private void runFailing(String name) {
        Exception e = jobFailure();
        try {
            execute("plain", name, FIRED, PLANNED, () -> {
                throw e;
            });
        } catch (IllegalStateException thrown) {
            assertSame(e, thrown.getCause());
            return;
        }
        fail("no exception");
    }

    @Test
    public void aRunIsASpanWithItsScheduleDelay() {
        start();

        run("plain", "j1");

        TraceRecord span = onlySpan();
        assertEquals("quartz", attr(span, "job.system"));
        assertEquals("j1", attr(span, "job.name"));
        assertEquals("DEFAULT", attr(span, "job.group"));
        assertEquals("2", attr(span, "job.refire_count"));
        assertEquals(250L, attr(span, "job.schedule.delay"));
        assertFalse(error(span));
    }

    @Test
    public void aRunIsCountedWithItsDelayAndSetsTheLastSuccess() {
        start();
        double before = System.currentTimeMillis() / 1000.0;

        run("plain", "j1");

        assertEquals(1, value(DURATION + "_count", "j1"), 0);
        assertEquals(1, value(DELAY + "_count", "j1"), 0);
        assertEquals(0.25, value(DELAY + "_sum", "j1"), 0.001);
        assertEquals(before, value(LAST_SUCCESS, "j1"), 5);
    }

    @Test
    public void aRunBeforeItsPlannedTimeHasNoDelay() {
        start();

        execute("plain", "j1", PLANNED, FIRED, () -> null);

        assertEquals(0L, attr(onlySpan(), "job.schedule.delay"));
        assertEquals(1, value(DELAY + "_count", "j1"), 0);
        assertEquals(0, value(DELAY + "_sum", "j1"), 0);
    }

    @Test
    public void aRunWithoutAPlannedTimeIsCountedWithoutADelay() {
        start();

        execute("plain", "j1", FIRED, null, () -> null);

        assertNull(attr(onlySpan(), "job.schedule.delay"));
        assertTrue(samples(DELAY + "_count").isEmpty());
        assertEquals(1, value(DURATION + "_count", "j1"), 0);
    }

    @Test
    public void whatTheRunDoesNotHaveIsNoAttribute() {
        start();

        execute("plain", "j1", FIRED, null, () -> null);

        TraceRecord span = onlySpan();
        for (String name : new String[] {"job.description", "job.scheduled_time", "job.next_fire_time",
            "job.quartz.volatile", "job.quartz.stateful"}) {
            assertNull(name, attr(span, name));
        }
        assertEquals("true", attr(span, "job.quartz.concurrency_disallowed"));
    }

    @Test
    public void aFailedRunIsAnErrorOfTheDurationOnly() {
        start();

        runFailing("j1");

        assertTrue(error(onlySpan()));
        List<String> runs = samples(DURATION + "_count");
        assertEquals(runs.toString(), 1, runs.size());
        assertTrue(runs.toString(), runs.get(0).contains("error_type=\"org.quartz.JobExecutionException\""));
        List<String> delays = samples(DELAY + "_count");
        assertEquals(delays.toString(), 1, delays.size());
        assertFalse(delays.toString(), delays.get(0).contains("error_type"));
        assertTrue(samples(LAST_SUCCESS).isEmpty());
    }

    @Test
    public void aFailedRunLeavesTheLastSuccessAsItWas() throws Exception {
        start();
        run("plain", "j1");
        double last = value(LAST_SUCCESS, "j1");
        Thread.sleep(20);

        runFailing("j1");

        assertEquals(last, value(LAST_SUCCESS, "j1"), 0);
    }

    @Test
    public void aJobThatDeclaresOnlyInterruptableJobIsCovered() {
        start();

        run("interruptable", "j1");

        assertEquals("j1", attr(onlySpan(), "job.name"));
        assertEquals(1, value(DURATION + "_count", "j1"), 0);
    }

    @Test
    public void anExecuteThatCallsSuperIsOneRun() {
        start();

        run("overriding", "j1");

        onlySpan();
        assertEquals(1, value(DURATION + "_count", "j1"), 0);
        assertEquals(1, value(DELAY + "_count", "j1"), 0);
    }

    @Test
    public void withoutTheTracerARunIsOnlyCounted() {
        start("tracer", "no");

        run("plain", "j1");

        assertTrue(spans().isEmpty());
        assertEquals(1, value(DURATION + "_count", "j1"), 0);
        assertEquals(1, value(DELAY + "_count", "j1"), 0);
        assertFalse(samples(LAST_SUCCESS).isEmpty());
    }

    @Test
    public void theObsoleteSwitchesChangeNothing() {
        start("quartz.trace", "no", "quartz.trace.time", "3600000", "quartz.stats", "no");

        run("plain", "j1");

        onlySpan();
        assertEquals(1, value(DURATION + "_count", "j1"), 0);
    }

    @Test
    public void whileTheGroupIsOffNothingIsRegisteredOrDeclared() {
        start("jobs.instrument", "no");

        run("plain", "j1");
        misfire("j1", () -> ran++);

        for (String sdef : f.sdefs().keySet()) {
            assertFalse(sdef, sdef.startsWith("QUARTZ_"));
        }
        assertTrue(spans().isEmpty());
        assertNoMetrics();
    }
}
