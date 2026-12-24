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

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Runs of reactive {@code @Scheduled} methods through the transformed fakes of Spring's subscriber classes. The test
 * is the Publisher: it ends each run when, and on the thread, it wants.
 */
public class ScheduledReactiveUnitTest extends SchedulingTestBase {

    private static final String JOB = "Reactive.reactiveTick";

    /** The subscriber of each run, in order. */
    private final List<Object> subscribers = new ArrayList<Object>();
    private final List<Runnable> open = new ArrayList<Runnable>();

    private Runnable reactive() {
        return reactive(subscribers::add);
    }

    private Runnable reactive(Consumer<Object> publisher) {
        return (Runnable) call("reactive", publisher, open);
    }

    private void onOtherThread(Runnable body) throws Exception {
        Throwable[] thrown = new Throwable[1];
        Thread t = new Thread(body, "publisher-1");
        t.setUncaughtExceptionHandler((thread, e) -> thrown[0] = e);
        t.start();
        t.join(10000);
        assertNull(thrown[0]);
    }

    private double millis(TraceRecord span) {
        return (span.getTstop() - span.getTstart()) / 1e6;
    }

    private int openRuns() {
        return f.module(SchedulingModule.class).probes.runs();
    }

    private int openAsyncSpans() {
        return ((LTracer) f.agent().getTracer()).getAsyncTable().size();
    }

    @Test
    public void aRunIsARootSpanUntilThePublisherCompletes() throws Exception {
        start();
        double before = System.currentTimeMillis() / 1000.0;

        reactive().run();
        assertEquals(1, openRuns());
        Thread.sleep(200);
        assertTrue("open", spans("job").isEmpty());
        onOtherThread(() -> call("complete", subscribers.get(0)));

        TraceRecord span = onlySpan("job");
        assertJob(JOB, span);
        assertFalse(error(span));
        assertNull("a Root Span", span.getParent());
        assertTrue(millis(span) + " ms", millis(span) >= 200);
        assertEquals(1, succeeded(JOB), 0);
        double sum = scrape.value(DURATION + "_sum", name(JOB));
        assertTrue(sum + " s", sum >= 0.2 && sum < 10);
        assertEquals(before, scrape.value(LAST_SUCCESS, "job_system=\"spring.scheduling\"", name(JOB)), 2);
        assertEquals(0, openRuns());
    }

    @Test
    public void aRunInsideASpanIsAChildOfIt() {
        start("tracer.distributed", "yes");

        traced(() -> {
            reactive().run();
            return null;
        });
        call("complete", subscribers.get(0));

        SpanContexts.assertChild(onlySpan("outer"), onlySpan("job"));
    }

    @Test
    public void aRunThatCompletesInsideItsSubscriptionIsOneSpan() {
        start();

        reactive(subscriber -> call("complete", subscriber)).run();

        assertJob(JOB, onlySpan("job"));
        assertEquals(1, succeeded(JOB), 0);
        assertEquals(0, openRuns());
    }

    @Test
    public void aRunThatFailsIsAnErrorAndNoSuccess() throws Exception {
        start();

        reactive().run();
        onOtherThread(() -> call("error", subscribers.get(0), new IllegalArgumentException("app")));

        assertTrue(error(onlySpan("job")));
        assertEquals(1, failed(JOB, IllegalArgumentException.class), 0);
        assertEquals(0, succeeded(JOB), 0);
        assertTrue(samples(LAST_SUCCESS).toString(), samples(LAST_SUCCESS).isEmpty());
        assertEquals(0, openRuns());
    }

    @Test
    public void aCancelledRunEndsItsSpanAndIsNotCounted() {
        start();

        reactive().run();
        call("cancel", subscribers.get(0));

        assertFalse(error(onlySpan("job")));
        assertNoMetrics();
        assertEquals(0, openRuns());
    }

    @Test
    public void onlyTheFirstEndOfARunCounts() {
        start();

        reactive().run();
        Object subscriber = subscribers.get(0);
        call("complete", subscriber);
        call("error", subscriber, new IllegalArgumentException("late"));
        call("cancel", subscriber);
        call("complete", subscriber);

        assertFalse(error(onlySpan("job")));
        assertEquals(1, succeeded(JOB), 0);
        assertEquals(1, samples(DURATION + "_count").size());
    }

    @Test
    public void aRunOfARunnableWithoutARecordedNameIsLeftAlone() {
        start();

        ((Runnable) call("unnamed", (Consumer<Object>) subscribers::add, open)).run();
        assertEquals(0, openRuns());
        call("complete", subscribers.get(0));

        assertTrue(spans("job").isEmpty());
        assertNoMetrics();
    }

    @Test
    public void overlappingRunsOfOneRunnableAreSpansOfTheirOwn() {
        start();
        Runnable runnable = reactive();

        runnable.run();
        runnable.run();
        assertEquals(2, openRuns());
        call("error", subscribers.get(1), new IllegalArgumentException("app"));
        call("complete", subscribers.get(0));

        List<TraceRecord> spans = spans("job");
        assertEquals(2, spans.size());
        assertEquals(Arrays.asList(true, false), Arrays.asList(error(spans.get(0)), error(spans.get(1))));
        for (TraceRecord span : spans) {
            assertJob(JOB, span);
        }
        assertEquals(1, succeeded(JOB), 0);
        assertEquals(1, failed(JOB, IllegalArgumentException.class), 0);
        assertEquals(0, openRuns());
    }

    @Test
    public void whileTheRunMapIsFullANewRunIsNeitherASpanNorCounted() {
        // more places for Async Spans than for runs: only the run map's bound refuses a run
        start("tracer.async.max", "20000");
        Runnable runnable = reactive();
        for (int i = 0; i < 10000; i++) {
            runnable.run();
        }
        assertEquals(10000, openRuns());
        assertEquals(10000, openAsyncSpans());

        runnable.run();
        assertEquals(10000, openRuns());
        assertEquals("no Async Span that nothing ends", 10000, openAsyncSpans());
        call("complete", subscribers.get(10000));
        assertTrue(spans("job").isEmpty());
        assertNoMetrics();

        call("complete", subscribers.get(0));
        assertJob(JOB, onlySpan("job"));
        assertEquals(1, succeeded(JOB), 0);

        runnable.run();
        call("complete", subscribers.get(10001));
        assertEquals("a place was free", 2, spans("job").size());
        assertEquals(2, succeeded(JOB), 0);
    }

    @Test
    public void withoutTheTracerARunIsOnlyCounted() {
        start("tracer", "no");

        reactive().run();
        call("complete", subscribers.get(0));

        assertTrue(spans("job").isEmpty());
        assertEquals(1, succeeded(JOB), 0);
        assertFalse(samples(LAST_SUCCESS).isEmpty());
    }

    @Test
    public void whileTheGroupIsOffNothingIsRecorded() {
        start("jobs.instrument", "no");

        reactive().run();
        call("complete", subscribers.get(0));

        assertTrue(open.isEmpty());
        assertTrue(spans("job").isEmpty());
        assertNoMetrics();
    }
}
