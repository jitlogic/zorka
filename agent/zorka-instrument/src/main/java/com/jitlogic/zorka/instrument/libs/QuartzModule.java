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
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

/** Quartz job tracing (was {@code libs/quartz.bsh}): {@code QUARTZ_JOB_EXECUTE} and the {@code quartz.discovery} key. */
public class QuartzModule extends AgentModule {

    private final String mbean;

    public QuartzModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();
        boolean trace = cfg.bool("quartz.trace", tm.traceEnabled());
        long traceTime = cfg.longValue("quartz.trace.time", tm.minTraceTime());
        boolean stats = cfg.bool("quartz.stats", true);
        mbean = cfg.string("quartz.stats.mbean", "zorka:type=ZorkaStats,name=Quartz");
        boolean dtrace = tm.dtraceEnabled();
        int dtraceFlags = tm.dtraceInputFlags();
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        ZabbixModule.tagMetadata(ctx, "QUARTZ");

        spy.add(spy.instrument("QUARTZ_JOB_EXECUTE")
            .onEnter(spy.fetchArg("CTX", 1),
                spy.get("DETAIL", "CTX", "jobDetail"),
                spy.get("KEY", "DETAIL", "key"),
                trace ? spy.subchain(
                    tracer.begin("job", traceTime),
                    tracer.formatAttrs(ctx.agentAttrs(), "job.name", "${KEY.name|DETAIL.name}",
                        "job.group", "${KEY.group|DETAIL.group}", "job.refire.count", "${CTX.refireCount}",
                        "job.fire.time", "${CTX.fireTime}", "job.scheduled.time", "${CTX.scheduledFireTime}",
                        "job.next.time", "${CTX.nextFireTime}", "job.description", "${DETAIL.description}",
                        "job.instance.id", "${CTX.fireInstanceId}", "job.durable", "${DETAIL.durable}",
                        "job.persist", "${DETAIL.persistJobDataAfterExecution}", "job.volatile", "${DETAIL.volatile}",
                        "job.synchronized", "${DETAIL.concurrentExecutionDisabled}", "job.stateful", "${DETAIL.stateful}",
                        "job.recovering", "${CTX.recovering}", "job.type", "quartz"),
                    dtrace ? tracer.dtraceInput(dtraceFlags, Tracer.DFK_JOB) : null
                ) : null)
            .onError(tracer.markError())
            .onSubmit(
                stats ? spy.zorkaStats("java", mbean, "stats", "ALL") : null,
                stats ? spy.zorkaStats("java", mbean, "jobs", "${KEY.name|DETAIL.name}") : null)
            .include(spy.byInterfaceAndMethod(0, "org.quartz.Job", "execute", "void",
                "org.quartz.JobExecutionContext")));
    }

    /** @return Zabbix low-level discovery of the jobs recorded in the statistics MBean ({@code {#JOB}}) */
    @ZabbixKey("quartz.discovery")
    public String discovery() {
        return ctx.jmx().discovery(ctx.jmx().query("java", mbean, "name", "type").get("jobs").listAs("**", "JOB"));
    }
}
