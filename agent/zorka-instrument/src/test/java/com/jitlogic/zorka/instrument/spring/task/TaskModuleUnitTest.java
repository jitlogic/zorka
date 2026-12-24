package com.jitlogic.zorka.instrument.spring.task;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Executions of Spring Cloud Task through the transformed fakes of its lifecycle listener. */
public class TaskModuleUnitTest extends TaskTestBase {

    private static final String[] TASK = {"job_system=\"spring.cloud.task\"", "job_name=\"nightly\""};

    private double count() {
        return scrape.value(DURATION, TASK);
    }

    private double errors(String type) {
        return scrape.value(DURATION, TASK[0], TASK[1], "error_type=\"" + type + "\"");
    }

    private void assertNoMetrics() {
        assertTrue(GaugeScrape.containing(scrape.collected(), "job_").isEmpty());
    }

    /** The first call of this step throws. */
    private static Consumer<String> failingOnceAt(String failing, RuntimeException e) {
        boolean[] thrown = new boolean[1];
        return step -> {
            if (step.equals(failing) && !thrown[0]) {
                thrown[0] = true;
                throw e;
            }
        };
    }

    private void assertThrows(RuntimeException expected, String method, Object task) {
        try {
            call(method, task);
        } catch (RuntimeException e) {
            assertSame(expected, e);
            return;
        }
        fail("no exception");
    }

    @Test
    public void anExecutionIsARootSpanFromItsStartToItsEnd() throws Exception {
        start("agent.attrs.local.service", "reports");
        double before = System.currentTimeMillis() / 1000.0;
        Object task = task(0, GOOD);

        call("start", task);
        Thread.sleep(100);
        assertTrue("open", spans("job").isEmpty());
        call("ready", task);

        TraceRecord span = onlySpan("job");
        assertNull("a Root Span", span.getParent());
        assertTrue(span.getTstop() - span.getTstart() >= 100000000L);
        assertEquals("spring.cloud.task", attr(span, "job.system"));
        assertEquals("nightly", attr(span, "job.name"));
        assertEquals(7L, attr(span, "job.execution.id"));
        assertEquals(0, attr(span, "job.exit_code"));
        assertEquals("reports", attr(span, "local.service"));
        assertFalse(error(span));
        assertEquals(1, count(), 0);
        assertTrue(GaugeScrape.containing(samples(DURATION), "error_type").isEmpty());
        assertEquals("the time of the execution", 90, scrape.value("job_duration_seconds_sum", TASK), 0.001);
        assertEquals(before, scrape.value(LAST_SUCCESS, TASK), 2);
    }

    @Test
    public void theContextCloseAfterTheEndChangesNothing() {
        start();
        Object task = task(0, GOOD);

        call("start", task);
        call("ready", task);
        call("stop", task);
        call("failed", task, new IllegalStateException("late"));

        assertFalse(error(onlySpan("job")));
        assertEquals(1, count(), 0);
        assertEquals(1, samples(DURATION).size());
    }

    /** {@code spring.cloud.task.closecontext-enabled}: the end closes the context, which stops the listener. */
    @Test
    public void anEndThatClosesTheContextItselfIsOneEnd() {
        start();
        Object[] task = new Object[1];
        task[0] = task(0, step -> {
            if ("close".equals(step)) {
                call("stop", task[0]);
            }
        });

        call("start", task[0]);
        call("ready", task[0]);

        assertFalse(error(onlySpan("job")));
        assertEquals(1, count(), 0);
    }

    @Test
    public void aFailedApplicationIsAnErrorAndNoSuccess() {
        start();
        Object task = task(3, GOOD);

        call("start", task);
        call("failed", task, new IllegalArgumentException("app"));

        TraceRecord span = onlySpan("job");
        assertTrue(error(span));
        assertEquals("java.lang.IllegalArgumentException", exception(span));
        assertEquals(3, attr(span, "job.exit_code"));
        assertEquals(1, errors("java.lang.IllegalArgumentException"), 0);
        assertTrue(samples(LAST_SUCCESS).isEmpty());
    }

    @Test
    public void aFailureLeavesTheLastSuccessAsItWas() throws Exception {
        start();
        Object good = task(0, GOOD);
        call("start", good);
        call("ready", good);
        double last = scrape.value(LAST_SUCCESS, TASK);
        Thread.sleep(20);

        Object bad = task(3, GOOD);
        call("start", bad);
        call("failed", bad, new IllegalArgumentException("app"));

        assertEquals(last, scrape.value(LAST_SUCCESS, TASK), 0);
    }

    @Test
    public void anExitCodeWithoutAnExceptionIsAnotherError() {
        start();
        Object task = task(2, GOOD);

        call("start", task);
        call("ready", task);

        TraceRecord span = onlySpan("job");
        assertTrue(error(span));
        assertEquals(2, attr(span, "job.exit_code"));
        assertEquals(1, errors("_OTHER"), 0);
        assertTrue(samples(LAST_SUCCESS).isEmpty());
    }

    @Test
    public void aStartWithoutAnExecutionEndsTheSpanWithItsException() {
        start();
        RuntimeException e = new IllegalStateException("no database");
        Object task = task(0, failingOnceAt("create", e));

        assertThrows(e, "start", task);

        TraceRecord span = onlySpan("job");
        assertTrue(error(span));
        assertEquals("java.lang.IllegalStateException", exception(span));
        assertEquals("spring.cloud.task", attr(span, "job.system"));
        assertNoMetrics();
    }

    /** Spring Cloud Task ends such an execution inside {@code start()}. */
    @Test
    public void aStartupListenerThatFailsEndsTheExecution() {
        start();
        RuntimeException e = new IllegalStateException("listener");
        Object task = task(1, failingOnceAt("startup", e));

        assertThrows(e, "start", task);

        TraceRecord span = onlySpan("job");
        assertEquals("java.lang.IllegalStateException", exception(span));
        assertEquals("nightly", attr(span, "job.name"));
        assertEquals(1, attr(span, "job.exit_code"));
        assertEquals(1, errors("java.lang.IllegalStateException"), 0);
    }

    /** The repository fails to store the end; the context close then tries again. */
    @Test
    public void anEndThatThrowsIsTheOnlyEnd() {
        start();
        RuntimeException e = new IllegalStateException("database gone");
        Object task = task(0, failingOnceAt("complete", e));

        call("start", task);
        assertThrows(e, "ready", task);
        call("stop", task);

        assertEquals("java.lang.IllegalStateException", exception(onlySpan("job")));
        assertEquals(1, errors("java.lang.IllegalStateException"), 0);
        assertEquals(1, samples(DURATION).size());
        assertTrue(samples(LAST_SUCCESS).isEmpty());
    }

    @Test
    public void aTaskThatBeginsInsideASpanIsAChildOfIt() {
        start("tracer.distributed", "yes");
        Object task = task(0, GOOD);

        traced(() -> call("start", task));
        call("ready", task);

        SpanContexts.assertChild(onlySpan("outer"), onlySpan("job"));
    }

    /** Tasks run for hours; other Async Spans are given up after {@code tracer.async.timeout}. */
    @Test
    public void aLongTaskKeepsItsSpan() throws Exception {
        start("tracer.async.timeout", "1");
        Object task = task(0, GOOD);

        call("start", task);
        Thread.sleep(50);
        call("ready", task);

        assertEquals("nightly", attr(onlySpan("job"), "job.name"));
    }

    @Test
    public void aTaskWithoutAnExecutionHasNoAttributesAndNoMetrics() {
        start();
        Object task = call("taskOf", null, GOOD);

        call("start", task);
        call("ready", task);

        TraceRecord span = onlySpan("job");
        for (String name : new String[] {"job.name", "job.execution.id", "job.exit_code"}) {
            assertNull(name, attr(span, name));
        }
        assertFalse(error(span));
        assertNoMetrics();
    }

    @Test
    public void withoutTimesOrANameTheExecutionIsNotCounted() {
        start();
        for (Object task : new Object[] {
            call("task", 7L, 0, null, BEGIN, BEGIN, GOOD),
            call("task", 7L, 0, "nightly", null, BEGIN, GOOD),
            call("task", 7L, 0, "nightly", BEGIN, null, GOOD)}) {
            call("start", task);
            call("ready", task);
        }

        assertEquals(3, spans("job").size());
        assertNoMetrics();
    }

    @Test
    public void aClockSetBackDuringTheTaskCountsAsNoTime() {
        start();
        Object task = call("task", 7L, 0, "nightly", BEGIN, BEGIN.minusHours(1), GOOD);

        call("start", task);
        call("ready", task);

        assertEquals(1, count(), 0);
        assertEquals(0, scrape.value("job_duration_seconds_sum", TASK), 0);
    }

    @Test
    public void withoutTheTracerTheExecutionIsOnlyCounted() {
        start("tracer", "no");
        Object task = task(0, GOOD);

        call("start", task);
        call("ready", task);
        call("stop", task);

        assertTrue(spans("job").isEmpty());
        assertEquals(1, count(), 0);
        assertFalse(samples(LAST_SUCCESS).isEmpty());
    }

    @Test
    public void whileTheGroupIsOffNothingIsRegistered() {
        start("jobs.instrument", "no");
        Object task = task(0, GOOD);

        call("start", task);
        call("ready", task);

        assertNull(f.sdefs().get("TASK_START"));
        assertNull(f.sdefs().get("TASK_END"));
        assertTrue(spans("job").isEmpty());
        assertNoMetrics();
    }
}
