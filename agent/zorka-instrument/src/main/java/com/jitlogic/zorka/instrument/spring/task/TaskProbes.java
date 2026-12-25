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
package com.jitlogic.zorka.instrument.spring.task;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;
import com.jitlogic.zorka.instrument.spring.jobs.JobMetrics;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

/**
 * The Probes of Spring Cloud Task 3.0 to 5.1 (group {@code jobs}), on its own {@code TaskLifecycleListener}: one object
 * per application, and the key of the Async Span of the execution.
 *
 * <ul>
 *   <li>{@code TASK_START}: the start of the execution, during the refresh of the application context. A start that
 *       fails before there is an execution ends the Span and is not counted.</li>
 *   <li>{@code TASK_END}: {@code doTaskEnd} is called for every event that may end the execution. The call that ended
 *       it, or the first that throws, ends the Span and records the metrics.</li>
 * </ul>
 *
 * <p>What an execution does not have leaves its attribute absent; without a name or its times it is not counted.
 * Arguments and messages are never read.</p>
 *
 * <p>Record fields: {@code THIS} (the listener), {@code FIN0} (whether the execution had ended before the call),
 * {@code ERR}, {@code JOB_SYSTEM}.</p>
 */
final class TaskProbes {

    private static final String LISTENER = "org.springframework.cloud.task.listener.TaskLifecycleListener";

    /** Most open executions kept, as {@code tracer.async.max}. */
    private static final int MAX_KEPT = 10000;

    /** Longest execution with a Span, in place of {@code tracer.async.timeout}: tasks may run for days. */
    private static final long MAX_SPAN_MS = TimeUnit.DAYS.toMillis(30);

    private static final String THIS = "THIS";
    private static final String FIN0 = "FIN0";
    private static final String ERR = "ERR";
    private static final String SYSTEM = "JOB_SYSTEM";

    private final ModuleContext ctx;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final JobMetrics metrics;
    private final TracerModule tracing;

    /** Listeners of the open executions; who takes one out ends it. */
    private final WeakIdentityMap<Boolean> open = new WeakIdentityMap<Boolean>(MAX_KEPT);

    TaskProbes(ModuleContext ctx, JobMetrics metrics, TracerModule tracing) {
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.metrics = metrics;
        this.tracing = tracing;
    }

    void register() {
        metrics.group().add(start(), end());
    }

    private SpyDefinition start() {
        return spy.instance("TASK_START")
            .include(spy.byMethod(Spy.AC_PUBLIC, LISTENER, "start", "void", Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(THIS, 0),
                (SpyProcessor) rec -> {
                    open.put(rec.get(THIS), Boolean.TRUE);
                    return rec;
                },
                tracing.traceEnabled() ? spy.subchain(
                    spy.put(SYSTEM, JobMetrics.SPRING_CLOUD_TASK),
                    tracer.asyncBegin(TraceTypes.JOB, THIS),
                    new AgentAttrs(spy, tracer, THIS, ctx.agentAttrs()),
                    tracer.asyncAttr(THIS, JobMetrics.JOB_SYSTEM, SYSTEM),
                    (SpyProcessor) rec -> {
                        tracer.asyncSpanTimeout(rec.get(THIS), MAX_SPAN_MS);
                        return rec;
                    }) : null)
            .onError(spy.fetchError(ERR), (SpyProcessor) rec -> {
                if (open.remove(rec.get(THIS)) != null) {
                    tracer.asyncSpanEnd(rec.get(THIS), rec.get(ERR));
                }
                return rec;
            });
    }

    private SpyDefinition end() {
        final CallMetric duration = metrics.duration();
        metrics.lastSuccess();
        SpyProcessor end = rec -> {
            Object task = rec.get(THIS);
            Object thrown = rec.get(ERR);
            boolean ended = Boolean.FALSE.equals(rec.get(FIN0)) && Boolean.TRUE.equals(dyn.get(task, "finished"));
            if ((ended || thrown != null) && open.remove(task) != null) {
                end(duration, task, thrown);
            }
            return rec;
        };
        return spy.instance("TASK_END")
            .include(spy.byMethod(0, LISTENER, "doTaskEnd", "void", Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(THIS, 0), spy.get(FIN0, THIS, "finished"))
            .onReturn(end)
            .onError(spy.fetchError(ERR), end);
    }

    private void end(CallMetric duration, Object task, Object thrown) {
        Object execution = dyn.get(task, "taskExecution");
        Object name = dyn.get(execution, "taskName");
        Object exitCode = dyn.get(execution, "exitCode");
        if (name instanceof String) {
            tracer.asyncSpanAttr(task, JobMetrics.JOB_NAME, name);
        }
        number(task, "job.execution.id", dyn.get(execution, "executionId"));
        number(task, "job.exit_code", exitCode);

        Object error = dyn.get(task, "applicationFailedException");
        if (error == null) {
            error = dyn.get(task, "listenerException");
        }
        if (error == null) {
            error = thrown;
        }
        if (error == null && exitCode instanceof Integer && (Integer) exitCode != 0) {
            error = Boolean.TRUE;
        }
        tracer.asyncSpanEnd(task, error);

        Object from = dyn.get(execution, "startTime");
        Object to = dyn.get(execution, "endTime");
        if (name instanceof String && from instanceof LocalDateTime && to instanceof LocalDateTime) {
            // negative when the clock was set back meanwhile
            long nanos = Math.max(0, Duration.between((LocalDateTime) from, (LocalDateTime) to).toNanos());
            duration.record(nanos, error == null ? null : error instanceof Throwable ? error.getClass().getName()
                : "_OTHER", JobMetrics.SPRING_CLOUD_TASK, (String) name);
            if (error == null && exitCode instanceof Integer) {
                metrics.recordSuccess(JobMetrics.SPRING_CLOUD_TASK, (String) name);
            }
        }
    }

    private void number(Object task, String attr, Object value) {
        if (value instanceof Number) {
            tracer.asyncSpanAttr(task, attr, value);
        }
    }
}
