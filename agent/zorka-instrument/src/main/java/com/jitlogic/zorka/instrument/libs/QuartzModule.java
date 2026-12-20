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
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

/** Quartz job tracing (Module {@code libs/quartz}): {@code QUARTZ_JOB_EXECUTE} and the metric {@code job.duration}. */
public class QuartzModule extends AgentModule {

    public QuartzModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();
        boolean trace = cfg.bool("quartz.trace", tm.traceEnabled());
        long traceTime = cfg.longValue("quartz.trace.time", tm.minTraceTime());
        boolean stats = cfg.bool("quartz.stats", true);
        cfg.obsolete("quartz.stats.mbean", "statistics are the metric job.duration (Zabbix family job)");
        CallMetric jobMetric = stats ? ctx.metrics().call("job.duration", "s", "job", "job.system", "job.name") : null;
        boolean dtrace = tm.dtraceEnabled();
        int dtraceFlags = tm.dtraceInputFlags();
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        ZabbixModule.tagMetadata(ctx, "QUARTZ");

        spy.add(spy.instrument("QUARTZ_JOB_EXECUTE")
            .onEnter(spy.fetchArg("CTX", 1),
                spy.get("DETAIL", "CTX", "jobDetail"),
                spy.get("KEY", "DETAIL", "key"),
                spy.format("JOB", "${KEY.name|DETAIL.name}"),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.JOB, traceTime),
                    tracer.formatAttrs(ctx.agentAttrs(), "job.system", "quartz", "job.name", "${JOB}",
                        "job.group", "${KEY.group|DETAIL.group}", "job.refire_count", "${CTX.refireCount}",
                        "job.fire_time", "${CTX.fireTime}", "job.scheduled_time", "${CTX.scheduledFireTime}",
                        "job.next_fire_time", "${CTX.nextFireTime}", "job.description", "${DETAIL.description}",
                        "job.instance.id", "${CTX.fireInstanceId}", "job.quartz.durable", "${DETAIL.durable}",
                        "job.quartz.persist_data", "${DETAIL.persistJobDataAfterExecution}",
                        "job.quartz.volatile", "${DETAIL.volatile}",
                        "job.quartz.concurrency_disallowed", "${DETAIL.concurrentExecutionDisabled}",
                        "job.quartz.stateful", "${DETAIL.stateful}", "job.recovering", "${CTX.recovering}"),
                    dtrace ? tracer.dtraceInput(dtraceFlags, Tracer.DFK_JOB) : null
                ) : null)
            .onError(spy.fetchError("ERR"), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"), tracer.markError())
            .onSubmit(stats ? spy.subchain(spy.put("JOB_SYSTEM", "quartz"),
                spy.callStats(jobMetric, "T", "JOB_SYSTEM", "JOB")) : null)
            .include(spy.byInterfaceAndMethod(0, "org.quartz.Job", "execute", "void",
                "org.quartz.JobExecutionContext")));
    }
}
