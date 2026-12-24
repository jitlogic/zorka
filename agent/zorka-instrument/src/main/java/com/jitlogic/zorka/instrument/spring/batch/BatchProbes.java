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
package com.jitlogic.zorka.instrument.spring.batch;

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.spring.jobs.JobMetrics;

/**
 * The Probes of Spring Batch 5.0 to 6.1 (group {@code jobs}).
 *
 * <ul>
 *   <li>{@code BATCH_JOB}: one run of a job: a {@code job} Span and a record of {@code job.duration}.</li>
 *   <li>{@code BATCH_STEP}: one run of a step: a {@code job} Span inside that of its job, with the counts of the step,
 *       a record of {@code job.step.duration} and the counts in {@code job.step.items}. A step that throws has no
 *       counts.</li>
 * </ul>
 *
 * <p>The hooked methods have the same names in both major versions, only their argument has moved to another package:
 * each Probe has a matcher for either. They return normally whatever became of the run, so the outcome is read from the
 * finished execution. What an execution does not have leaves its attribute absent.</p>
 *
 * <p>Record fields: {@code EXECUTION}, {@code ERR}, and the values of attributes and labels, which are Strings and
 * Longs, never objects of the application.</p>
 */
final class BatchProbes {

    private static final String CORE = "org.springframework.batch.core.";

    private static final String EXECUTION = "EXECUTION";
    private static final String ERR = "ERR";
    private static final String SYSTEM = "JOB_SYSTEM";
    private static final String NAME = "JOB_NAME";
    private static final String ID = "JOB_ID";
    private static final String STATUS = "JOB_STATUS";
    private static final String EXIT_STATUS = "JOB_EXIT_STATUS";

    private static final String STEP = "STEP_NAME";
    private static final String READ = "READ_COUNT";
    private static final String WRITE = "WRITE_COUNT";
    private static final String FILTER = "FILTER_COUNT";
    private static final String SKIP = "SKIP_COUNT";
    private static final String COMMIT = "COMMIT_COUNT";
    private static final String ROLLBACK = "ROLLBACK_COUNT";

    private final ModuleContext ctx;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final JobMetrics metrics;
    private final TracerModule tracing;

    BatchProbes(ModuleContext ctx, JobMetrics metrics, TracerModule tracing) {
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.metrics = metrics;
        this.tracing = tracing;
    }

    void register() {
        metrics.group().add(job(), step());
    }

    private SpyDefinition job() {
        return probe("BATCH_JOB", "job.AbstractJob", "JobExecution", "job.JobExecution")
            .onEnter(spy.fetchArg(EXECUTION, 1), spy.put(SYSTEM, JobMetrics.SPRING_BATCH),
                text(NAME, "jobInstance", "jobName"), number(ID, "id"),
                begin(tracer.attr("job.execution.id", ID)))
            .onReturn(outcome("allFailureExceptions"),
                spy.subchain(rec -> "COMPLETED".equals(rec.get(STATUS)) ? rec : null,
                    metrics.successStats(SYSTEM, NAME)))
            .onSubmit(spy.callStats(metrics.duration(), "T", SYSTEM, NAME));
    }

    private SpyDefinition step() {
        return probe("BATCH_STEP", "step.AbstractStep", "StepExecution", "step.StepExecution")
            .onEnter(spy.fetchArg(EXECUTION, 1), spy.put(SYSTEM, JobMetrics.SPRING_BATCH),
                text(NAME, "jobExecution", "jobInstance", "jobName"), text(STEP, "stepName"),
                begin(tracer.attr(JobMetrics.STEP_NAME, STEP)))
            .onReturn(outcome("failureExceptions"),
                number(READ, "readCount"), number(WRITE, "writeCount"), number(FILTER, "filterCount"),
                number(SKIP, "skipCount"), number(COMMIT, "commitCount"), number(ROLLBACK, "rollbackCount"),
                tracer.attr("job.step.read_count", READ), tracer.attr("job.step.write_count", WRITE),
                tracer.attr("job.step.filter_count", FILTER), tracer.attr("job.step.skip_count", SKIP),
                tracer.attr("job.step.commit_count", COMMIT), tracer.attr("job.step.rollback_count", ROLLBACK))
            .onSubmit(spy.callStats(metrics.stepDuration(), "T", NAME, STEP),
                items(READ, "read"), items(WRITE, "written"), items(FILTER, "filtered"), items(SKIP, "skipped"));
    }

    /** Adds a count, also 0, so that the series exists; a missing one adds nothing. */
    private SpyProcessor items(String field, String outcome) {
        final CounterMetric items = metrics.stepItems();
        return rec -> {
            Object count = rec.get(field);
            if (count instanceof Long) {
                items.add((Long) count, (String) rec.get(NAME), (String) rec.get(STEP), outcome);
            }
            return rec;
        };
    }

    /** A Probe on {@code execute} with the argument of Batch 5 or 6, and with its error stage. */
    private SpyDefinition probe(String name, String type, String batch5Arg, String batch6Arg) {
        return spy.instrument(name)
            .include(execute(type, batch5Arg), execute(type, batch6Arg))
            .onError(spy.fetchError(ERR), spy.format(Spy.ERROR_TYPE, "${" + ERR + ".class.name}"),
                tracer.markError(), spy.markError());
    }

    private SpyMatcher execute(String type, String arg) {
        return spy.byMethod(Spy.AC_PUBLIC, CORE + type, "execute", "void", CORE + arg, Spy.SM_NOARGS);
    }

    /** Begins the Span; null while the tracer is off. */
    private SpyProcessor begin(SpyProcessor ownAttr) {
        return tracing.traceEnabled() ? spy.subchain(
            tracer.begin(TraceTypes.JOB, tracing.minTraceTime()),
            tracer.formatAttrs(ctx.agentAttrs()),
            tracer.attr(JobMetrics.JOB_SYSTEM, SYSTEM),
            tracer.attr(JobMetrics.JOB_NAME, NAME),
            ownAttr,
            tracing.dtraceEnabled() ? tracer.dtraceInput(tracing.dtraceInputFlags(), Tracer.DFK_JOB) : null) : null;
    }

    /** Reads the final state of the execution and marks the run as failed for {@code FAILED} and {@code UNKNOWN}. */
    private SpyProcessor outcome(String failures) {
        return spy.subchain(
            text(STATUS, "status"), text(EXIT_STATUS, "exitStatus", "exitCode"),
            tracer.attr("job.status", STATUS), tracer.attr("job.exit_status", EXIT_STATUS),
            // a subchain whose first member returns null leaves the record as it was
            spy.subchain(rec -> {
                Object status = rec.get(STATUS);
                if (!"FAILED".equals(status) && !"UNKNOWN".equals(status)) {
                    return null;
                }
                rec.put(Spy.ERROR_TYPE, firstType(dyn.get(rec.get(EXECUTION), failures)));
                return rec;
            }, tracer.markError(), spy.markError()));
    }

    /** @return the class name of the first exception, null without one */
    private String firstType(Object failures) {
        try {
            for (Object failure : dyn.each(failures)) {
                return failure instanceof Throwable ? failure.getClass().getName() : null;
            }
        } catch (RuntimeException | LinkageError e) {
            // a list that cannot be read has no first exception
        }
        return null;
    }

    private SpyProcessor text(String field, String... path) {
        return rec -> {
            rec.put(field, text(dyn.get(rec.get(EXECUTION), path)));
            return rec;
        };
    }

    private static String text(Object value) {
        try {
            return value != null ? value.toString() : null;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private SpyProcessor number(String field, String... path) {
        return rec -> {
            Object value = dyn.get(rec.get(EXECUTION), path);
            rec.put(field, value instanceof Number ? (Object) ((Number) value).longValue() : null);
            return rec;
        };
    }
}
