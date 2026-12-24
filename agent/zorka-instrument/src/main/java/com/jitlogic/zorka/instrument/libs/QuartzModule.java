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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.spring.jobs.JobMetrics;

import java.util.Date;
import java.util.concurrent.TimeUnit;

/**
 * Quartz jobs, 2.3 and 2.5 (Module {@code libs/quartz}, group {@code jobs}).
 *
 * <ul>
 *   <li>{@code QUARTZ_JOB_EXECUTE}: one run of a job: a {@code job} Span, a record of {@code job.duration} and, at its
 *       start, one of {@code job.schedule.delay}.</li>
 *   <li>{@code QUARTZ_MISFIRE}: the scheduler tells its listeners about a misfire: one count of {@code job.misfires}.
 *       No listener is registered.</li>
 * </ul>
 *
 * <p>Record fields: {@code CTX} (the {@code JobExecutionContext}), {@code DETAIL}, {@code KEY}, {@code FIRED} and
 * {@code PLANNED} (actual and planned start), {@code DELAY} (between them, in ms), {@code TEXT} (of the
 * attribute being set), {@code ERR}, {@code TRIGGER} (the misfired one), {@code JOB_SYSTEM} and
 * {@code JOB_NAME} (the values of the attributes and labels).</p>
 */
public class QuartzModule extends AgentModule {

    private static final String SYSTEM = "JOB_SYSTEM";
    private static final String NAME = "JOB_NAME";
    private static final String FIRED = "FIRED";
    private static final String PLANNED = "PLANNED";
    private static final String DELAY = "DELAY";
    private static final String TEXT = "TEXT";

    private final ModuleContext ctx;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final TracerModule tracing;
    private final JobMetrics jobs;

    public QuartzModule(ModuleContext ctx) {
        super(ctx);
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.tracing = ctx.require(TracerModule.class);
        this.jobs = new JobMetrics(ctx);

        ModuleConfig cfg = ctx.config();
        for (String key : new String[] {"quartz.trace", "quartz.trace.time", "quartz.stats"}) {
            cfg.obsolete(key, "use jobs.instrument (Probe Group jobs) and tracer.min.trace.time");
        }
        cfg.obsolete("quartz.stats.mbean", "statistics are the metric job.duration (Zabbix family job)");

        ZabbixModule.tagMetadata(ctx, "QUARTZ");

        jobs.group().add(execute(), misfire());
    }

    private SpyDefinition execute() {
        return spy.instrument("QUARTZ_JOB_EXECUTE")
            .include(spy.byAnyInterfaceAndMethod(0, "org.quartz.Job", "execute", "void",
                "org.quartz.JobExecutionContext"))
            .guard("jobs.quartz")
            .onEnter(spy.fetchArg("CTX", 1),
                spy.get("DETAIL", "CTX", "jobDetail"),
                spy.get("KEY", "DETAIL", "key"),
                spy.put(SYSTEM, JobMetrics.QUARTZ),
                spy.format(NAME, "${KEY.name|DETAIL.name}"),
                spy.get(FIRED, "CTX", "fireTime"),
                spy.get(PLANNED, "CTX", "scheduledFireTime"),
                scheduleDelay(),
                tracing.traceEnabled() ? beginSpan() : null)
            .onError(spy.fetchError("ERR"), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"),
                tracer.markError(), spy.markError())
            .onReturn(jobs.successStats(SYSTEM, NAME))
            .onSubmit(spy.callStats(jobs.duration(), "T", SYSTEM, NAME));
    }

    /** Has no guard: a job that resumes a trigger can cause a misfire on its own thread. */
    private SpyDefinition misfire() {
        return spy.instrument("QUARTZ_MISFIRE")
            .include(spy.byInterfaceAndMethod(0, "org.quartz.spi.SchedulerSignaler", "notifyTriggerListenersMisfired",
                "void", "org.quartz.Trigger"))
            .onEnter(spy.fetchArg("TRIGGER", 1),
                spy.put(SYSTEM, JobMetrics.QUARTZ),
                spy.get(NAME, "TRIGGER", "jobKey", "name"),
                spy.count(jobs.misfires(), SYSTEM, NAME));
    }

    private SpyProcessor beginSpan() {
        return spy.subchain(
            tracer.begin(TraceTypes.JOB, tracing.minTraceTime()),
            tracer.formatAttrs(ctx.agentAttrs(), JobMetrics.JOB_SYSTEM, JobMetrics.QUARTZ,
                JobMetrics.JOB_NAME, "${" + NAME + "}",
                "job.group", "${KEY.group|DETAIL.group}", "job.refire_count", "${CTX.refireCount}",
                "job.fire_time", "${CTX.fireTime}", "job.instance.id", "${CTX.fireInstanceId}",
                "job.quartz.durable", "${DETAIL.durable}",
                "job.quartz.persist_data", "${DETAIL.persistJobDataAfterExecution}",
                "job.recovering", "${CTX.recovering}"),
            optionalAttr("job.scheduled_time", PLANNED),
            optionalAttr("job.next_fire_time", "CTX", "nextFireTime"),
            optionalAttr("job.description", "DETAIL", "description"),
            // 2.5, and 2.3 with its typo
            optionalAttr("job.quartz.concurrency_disallowed", "DETAIL",
                "concurrentExecutionDisallowed", "concurrentExectionDisallowed"),
            // 1.x only
            optionalAttr("job.quartz.volatile", "DETAIL", "volatile"),
            optionalAttr("job.quartz.stateful", "DETAIL", "stateful"),
            tracer.attr("job.schedule.delay", DELAY),
            tracing.dtraceEnabled() ? tracer.dtraceInput(tracing.dtraceInputFlags(), Tracer.DFK_JOB) : null);
    }

    /**
     * Sets an attribute to the text of a value the run may lack; without the value there is no attribute.
     *
     * @param src     record field with the value, or with the object that has it
     * @param getters properties of that object with the value, of different versions: the first one present counts
     */
    private SpyProcessor optionalAttr(String attr, String src, String... getters) {
        return spy.subchain(rec -> {
            Object value = getters.length == 0 ? rec.get(src) : null;
            for (int i = 0; value == null && i < getters.length; i++) {
                value = dyn.get(rec.get(src), getters[i]);
            }
            rec.put(TEXT, value != null ? value.toString() : null);
            return rec;
        }, tracer.attr(attr, TEXT));
    }

    /**
     * Records the time from the planned to the actual start, for the Span in {@code DELAY}. Not through
     * {@code callStats}, which would count a failed run as an error of the delay. The scheduler may fire a little
     * early: that is no delay.
     */
    private SpyProcessor scheduleDelay() {
        final CallMetric metric = jobs.scheduleDelay();
        return rec -> {
            Object fired = rec.get(FIRED);
            Object planned = rec.get(PLANNED);
            if (fired instanceof Date && planned instanceof Date) {
                long ms = Math.max(0, ((Date) fired).getTime() - ((Date) planned).getTime());
                rec.put(DELAY, ms);
                metric.record(TimeUnit.MILLISECONDS.toNanos(ms), null, JobMetrics.QUARTZ, (String) rec.get(NAME));
            }
            return rec;
        };
    }
}
