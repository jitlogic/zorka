package com.jitlogic.zorka.instrument.spring.batch;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.ChainRunner;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.FakeExecution;
import org.springframework.batch.core.JobInstance;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Runs of jobs and steps of Batch 5 and 6: over the chains, and through the transformed fakes. */
public class BatchModuleUnitTest extends BatchTestBase {

    private static final int[] MAJORS = {5, 6};
    private static final Runnable NOTHING = () -> { };

    private static final String[] JOB = {"job_system=\"spring.batch\"", "job_name=\"nightly\""};
    private static final String[] STEP = {"job_name=\"nightly\"", "job_step_name=\"load\""};

    private static FakeExecution jobExecution(int major, String name) {
        JobInstance instance = name != null ? new JobInstance(name) : null;
        return major == 5 ? new org.springframework.batch.core.JobExecution(7, instance)
            : new org.springframework.batch.core.job.JobExecution(7, instance);
    }

    private ChainRunner.Result run(String sdef, FakeExecution execution) {
        return ChainRunner.runWithReturn(f, sdef, Collections.<String, Object>singletonMap("EXECUTION", execution));
    }

    private ChainRunner.Result runJob(int major, BatchStatus status, Throwable... failures) {
        FakeExecution e = jobExecution(major, "nightly");
        e.end(status, status.name(), Arrays.asList(failures));
        return run("BATCH_JOB", e);
    }

    private ChainRunner.Result runStep(int major, BatchStatus status, Throwable... failures) {
        FakeExecution e;
        if (major == 5) {
            org.springframework.batch.core.StepExecution e5 = new org.springframework.batch.core.StepExecution("load",
                (org.springframework.batch.core.JobExecution) jobExecution(5, "nightly"));
            e5.count(100, 97, 0, 3, 11, 3);
            e = e5;
        } else {
            org.springframework.batch.core.step.StepExecution e6 =
                new org.springframework.batch.core.step.StepExecution("load",
                    (org.springframework.batch.core.job.JobExecution) jobExecution(6, "nightly"));
            e6.count(100, 97, 0, 3, 11, 3);
            e = e6;
        }
        e.end(status, status.name(), Arrays.asList(failures));
        return run("BATCH_STEP", e);
    }

    private double count(String metric, String... labels) {
        return scrape.value(metric, labels);
    }

    private double errors(String metric, String type) {
        return count(metric, "job_name=\"nightly\"", "error_type=\"" + type + "\"");
    }

    private double items(String outcome) {
        String label = "job_step_item_outcome=\"" + outcome + "\"";
        assertEquals(outcome, 1, GaugeScrape.containing(samples(STEP_ITEMS), label).size());
        return count(STEP_ITEMS, STEP[0], STEP[1], label);
    }

    // ---- BATCH_JOB ----

    @Test
    public void aCompletedJobHasItsAttributesAndMetrics() throws Exception {
        for (int major : MAJORS) {
            start();
            double before = System.currentTimeMillis() / 1000.0;

            ChainRunner.Result r = runJob(major, BatchStatus.COMPLETED);

            Map<String, Object> attrs = r.traceAttrs();
            assertEquals("spring.batch", attrs.get("job.system"));
            assertEquals("nightly", attrs.get("job.name"));
            assertEquals(7L, attrs.get("job.execution.id"));
            assertEquals("COMPLETED", attrs.get("job.status"));
            assertEquals("COMPLETED", attrs.get("job.exit_status"));
            assertFalse(r.error());
            assertEquals(1, count(DURATION, JOB), 0);
            assertTrue(GaugeScrape.containing(samples(DURATION), "error_type").isEmpty());
            assertEquals(before, count(LAST_SUCCESS, JOB), 1);
            stopAgent();
        }
    }

    @Test
    public void aFailedJobIsAnErrorOfItsFirstFailureAndNoSuccess() throws Exception {
        for (int major : MAJORS) {
            start();

            ChainRunner.Result r = runJob(major, BatchStatus.FAILED, new IllegalStateException("a"), new Exception("b"));

            assertTrue(r.error());
            assertEquals("FAILED", r.traceAttrs().get("job.status"));
            assertEquals(1, errors(DURATION, "java.lang.IllegalStateException"), 0);
            assertTrue(samples(LAST_SUCCESS).isEmpty());
            stopAgent();
        }
    }

    @Test
    public void aFailedJobWithoutAFailureIsAnotherError() {
        start();

        assertTrue(runJob(5, BatchStatus.FAILED).error());

        assertEquals(1, errors(DURATION, "_OTHER"), 0);
    }

    @Test
    public void aFailedJobLeavesTheLastSuccessAsItWas() throws Exception {
        start();
        runJob(6, BatchStatus.COMPLETED);
        double last = count(LAST_SUCCESS, JOB);
        Thread.sleep(20);

        runJob(6, BatchStatus.FAILED);

        assertEquals(last, count(LAST_SUCCESS, JOB), 0);
    }

    @Test
    public void aStoppedJobIsNeitherAnErrorNorASuccess() {
        start();

        assertFalse(runJob(6, BatchStatus.STOPPED).error());

        assertEquals(1, count(DURATION, JOB), 0);
        assertTrue(samples(LAST_SUCCESS).isEmpty());
    }

    @Test
    public void whatAJobExecutionDoesNotHaveIsAbsent() throws Exception {
        for (int major : MAJORS) {
            start();
            FakeExecution e = jobExecution(major, null);
            e.end(BatchStatus.COMPLETED, null, NONE);

            Map<String, Object> attrs = run("BATCH_JOB", e).traceAttrs();

            assertFalse(attrs.toString(), attrs.containsKey("job.name"));
            assertFalse(attrs.toString(), attrs.containsKey("job.exit_status"));
            assertEquals("COMPLETED", attrs.get("job.status"));
            stopAgent();
        }
    }

    @Test
    public void aRunOfAJobIsARootSpan() throws Exception {
        for (int major : MAJORS) {
            start();

            job(major, "COMPLETED", NONE, NOTHING);

            TraceRecord span = onlySpan("job");
            assertEquals("nightly", attr(span, "job.name"));
            assertEquals("COMPLETED", attr(span, "job.status"));
            assertNull("a Root Span", enclosing(span));
            assertEquals(1, count(DURATION, JOB), 0);
            stopAgent();
        }
    }

    @Test
    public void aRunOfAJobInsideASpanIsAChildOfIt() {
        start();

        traced(() -> job(6, "FAILED", Collections.<Throwable>singletonList(new IllegalStateException("app")), NOTHING));

        TraceRecord span = onlySpan("job");
        assertSame(onlySpan("outer"), enclosing(span));
        assertTrue(error(span));
    }

    @Test
    public void anErrorThatEscapesTheJobIsItsError() {
        start();
        Error e = new AssertionError("app");

        try {
            job(6, "COMPLETED", NONE, () -> {
                throw e;
            });
            fail("no error");
        } catch (AssertionError caught) {
            assertSame(e, caught);
        }

        TraceRecord span = onlySpan("job");
        assertTrue(error(span));
        assertNull(attr(span, "job.status"));
        assertEquals(1, errors(DURATION, "java.lang.AssertionError"), 0);
        assertTrue(samples(LAST_SUCCESS).isEmpty());
    }

    @Test
    public void withoutTheTracerAJobIsOnlyCounted() {
        start("tracer", "no");

        job(6, "COMPLETED", NONE, NOTHING);

        assertTrue(spans("job").isEmpty());
        assertEquals(1, count(DURATION, JOB), 0);
        assertFalse(samples(LAST_SUCCESS).isEmpty());
    }

    // ---- BATCH_STEP ----

    @Test
    public void aCompletedStepHasItsCountsAndMetrics() throws Exception {
        for (int major : MAJORS) {
            start();

            ChainRunner.Result r = runStep(major, BatchStatus.COMPLETED);

            Map<String, Object> attrs = r.traceAttrs();
            assertEquals("spring.batch", attrs.get("job.system"));
            assertEquals("nightly", attrs.get("job.name"));
            assertEquals("load", attrs.get("job.step.name"));
            assertEquals("COMPLETED", attrs.get("job.status"));
            assertEquals("COMPLETED", attrs.get("job.exit_status"));
            assertEquals(100L, attrs.get("job.step.read_count"));
            assertEquals(97L, attrs.get("job.step.write_count"));
            assertEquals(0L, attrs.get("job.step.filter_count"));
            assertEquals(3L, attrs.get("job.step.skip_count"));
            assertEquals(11L, attrs.get("job.step.commit_count"));
            assertEquals(3L, attrs.get("job.step.rollback_count"));
            assertFalse(r.error());
            assertEquals(1, count(STEP_DURATION, STEP), 0);
            assertEquals(100, items("read"), 0);
            assertEquals(97, items("written"), 0);
            assertEquals(0, items("filtered"), 0);
            assertEquals(3, items("skipped"), 0);
            stopAgent();
        }
    }

    @Test
    public void aFailedOrUnknownStepIsAnErrorOfItsFirstFailure() throws Exception {
        for (int major : MAJORS) {
            for (BatchStatus status : new BatchStatus[] {BatchStatus.FAILED, BatchStatus.UNKNOWN}) {
                start();

                assertTrue(runStep(major, status, new IllegalStateException("a"), new Exception("b")).error());
                assertTrue(runStep(major, status).error());

                assertEquals(1, errors(STEP_DURATION, "java.lang.IllegalStateException"), 0);
                assertEquals(1, errors(STEP_DURATION, "_OTHER"), 0);
                assertEquals("the items of failed runs count", 200, items("read"), 0);
                assertTrue(samples(LAST_SUCCESS).isEmpty());
                stopAgent();
            }
        }
    }

    @Test
    public void whatAStepExecutionDoesNotHaveIsAbsent() {
        start();
        FakeExecution e = new org.springframework.batch.core.StepExecution("load",
            (org.springframework.batch.core.JobExecution) jobExecution(5, null));
        e.end(BatchStatus.COMPLETED, null, NONE);

        Map<String, Object> attrs = run("BATCH_STEP", e).traceAttrs();

        assertFalse(attrs.toString(), attrs.containsKey("job.name"));
        assertFalse(attrs.toString(), attrs.containsKey("job.exit_status"));
        assertEquals("load", attrs.get("job.step.name"));
    }

    @Test
    public void anExecutionWithoutCountsAddsNoItems() {
        start();
        FakeExecution e = jobExecution(6, "nightly");
        e.end(BatchStatus.COMPLETED, "COMPLETED", NONE);

        Map<String, Object> attrs = run("BATCH_STEP", e).traceAttrs();

        assertFalse(attrs.toString(), attrs.containsKey("job.step.read_count"));
        assertTrue(samples(STEP_ITEMS).isEmpty());
    }

    @Test
    public void aStepIsAChildOfTheSpanOfItsJob() throws Exception {
        for (int major : MAJORS) {
            start();

            job(major, "COMPLETED", NONE, () -> step(major, "FAILED", NONE, NOTHING));

            TraceRecord job = null;
            TraceRecord step = null;
            for (TraceRecord span : spans("job")) {
                if (attr(span, "job.step.name") != null) {
                    step = span;
                } else {
                    job = span;
                }
            }
            assertEquals(2, spans("job").size());
            assertSame(job, enclosing(step));
            assertEquals(100L, attr(step, "job.step.read_count"));
            assertTrue(error(step));
            assertFalse(error(job));
            stopAgent();
        }
    }

    @Test
    public void anErrorThatEscapesTheStepIsItsError() {
        start();
        Error e = new AssertionError("app");

        try {
            step(6, "COMPLETED", NONE, () -> {
                throw e;
            });
            fail("no error");
        } catch (AssertionError caught) {
            assertSame(e, caught);
        }

        assertTrue(error(onlySpan("job")));
        assertEquals(1, errors(STEP_DURATION, "java.lang.AssertionError"), 0);
        assertTrue(samples(STEP_ITEMS).isEmpty());
    }

    // ---- both ----

    @Test
    public void whileTheGroupIsOffNothingIsRegisteredOrDeclared() {
        start("jobs.instrument", "no");

        job(6, "COMPLETED", NONE, () -> step(6, "COMPLETED", NONE, NOTHING));

        for (String sdef : f.sdefs().keySet()) {
            assertFalse(sdef, sdef.startsWith("BATCH_"));
        }
        assertTrue(spans("job").isEmpty());
        assertTrue(GaugeScrape.containing(scrape.collected(), "job_").isEmpty());
    }
}
