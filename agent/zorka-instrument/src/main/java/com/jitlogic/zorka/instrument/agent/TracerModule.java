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

package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.http.HttpTextOutput;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.TraceOutputs;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.ltracer.LTracerLib;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.tuner.ZtxMatcherSet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Tracer setup (Module {@code tracer}): matchers, outputs and settings when {@code tracer} is on, the Zipkin output
 * when {@code tracer.output.zipkin} is on. Other Modules read the tracer flags through its accessors.
 */
public class TracerModule extends AgentModule {

    /**
     * Default of {@code tracer.exception.message.exclude}: exceptions whose messages quote the prompts sent to a
     * model, and the CAS client's validation errors, which quote the service ticket (those the {@code security}
     * Probe does not see).
     */
    private static final String[] EXCLUDED_MESSAGES = {
        "org.springframework.ai.", "com.openai.errors.", "com.anthropic.errors.", "com.google.genai.errors.",
        "org.apereo.cas.client.validation."};

    private final boolean traceEnabled;
    private final boolean dtraceEnabled;
    private final int dtraceInputFlags;
    private final long minTraceTime;
    private final List<String> outputNames = new ArrayList<String>();

    public TracerModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        AgentInstance agent = AgentModules.agent(ctx);
        TracerLib tracer = agent.getTracerLib();

        traceEnabled = cfg.bool("tracer", false);
        dtraceEnabled = traceEnabled && cfg.bool("tracer.distributed", false);
        dtraceInputFlags = TracerLib.propagation(cfg.string("tracer.propagation", "zipkin"));
        minTraceTime = cfg.longValue("tracer.min.trace.time", 1000);
        // a static setting of the tracer: set on every start, before any output, also with the tracer off
        tracer.setTracerExceptionMessageExclude(cfg.list("tracer.exception.message.exclude", EXCLUDED_MESSAGES));

        if (traceEnabled) {
            ctx.log().info("Enabling and configuring Zorka tracer ...");

            for (String pkg : cfg.list("tracer.include")) {
                tracer.include(pkg);
            }
            for (String pkg : cfg.list("tracer.exclude")) {
                tracer.exclude(pkg);
            }

            tracer.exclude(ZtxMatcherSet.INITIAL_EXCLUSIONS.toArray(new String[0]));
            tracer.exclude(agent.getConfig().getTracerExclusions().toArray(new String[0]));
            // With "spans" as the only expected output the tracer is the full one too, until TRACING adds the case that
            // instruments trace points only.
            tracer.include(agent.getSpyLib().byClass("**").forTrace().priority(1000));

            if (TraceOutputs.zico(agent.getConfig())) {
                ctx.log().info("Configuring CBOR output for tracer ...");
                Map<String, String> net = new HashMap<String, String>();
                net.put("http.url", "http://127.0.0.1:8640");
                net.put("http.retries", "10");
                net.put("http.retry.time", "125");
                net.put("http.retry.exp", "2");
                net.put("http.timeout", "60000");
                net.put("qlen", "64");
                net.putAll(cfg.map("tracer.net"));
                ZorkaAsyncThread<SymbolicRecord> output = tracer.toCbor(net);
                output.start();
                AgentModules.output(ctx, output, output);
                outputNames.add("zico " + AgentModules.shown(net.get("http.url")));
            }

            if (TraceOutputs.zabbix(agent.getConfig())) {
                zabbixOutput(ctx, cfg, agent, tracer);
            }

            long mmt = cfg.longValue("tracer.min.method.time", 250000);
            ctx.log().info("Setting tracer minimum method time to " + mmt + " ns");
            tracer.setTracerMinMethodTime(mmt);

            ctx.log().info("Setting tracer minimum trace time to " + minTraceTime + " ms");
            tracer.setTracerMinTraceTime(minTraceTime);

            int mtr = cfg.intValue("tracer.max.trace.records", 4096);
            ctx.log().info("Setting maximum records per trace to " + mtr + ".");
            tracer.setTracerMaxTraceRecords(mtr);

            int mtc = cfg.intValue("tracer.min.trace.calls", 262144);
            ctx.log().info("Setting minimum calls to force trace submission to " + mtc + ".");
            tracer.setTracerMinTraceCalls(mtc);

            if (cfg.has("tracer.flags")) {
                int zfl = cfg.intValue("tracer.flags", Integer.MIN_VALUE);
                if (zfl != Integer.MIN_VALUE) {
                    ctx.log().info("Setting tracer flags: " + zfl);
                    tracer.setDefaultTraceFlags(zfl);
                }
            }

            if (cfg.bool("tracer.tuner", true)) {
                ctx.log().info("Enabling tracer tuner ...");
                tracer.setTuningEnabled(true);
            }

            tracer.setTraceSpyMethods(true);
        } else {
            tracer.setTraceSpyMethods(false);
        }

        if (TraceOutputs.zipkin(agent.getConfig())) {
            Map<String, String> headers = Collections.singletonMap("Content-Type", "application/json");
            Map<String, String> c = cfg.map("tracer.output.zipkin");
            HttpTextOutput http = agent.getPerfMonLib().httpTextOutput("ZIPKIN-HTTP", c, null, headers);
            ZorkaSubmitter<SymbolicRecord> zipkin = tracer.toDtraceOutput(
                tracer.zipkinJsonFormatter(TracerLib.OPENTRACING_TAGS), http);
            AgentModules.output(ctx, zipkin, http);
            outputNames.add("Zipkin " + AgentModules.shown(c.get("url")));
        }
    }

    private void zabbixOutput(ModuleContext ctx, ModuleConfig cfg, AgentInstance agent, TracerLib tracer) {
        if (!(tracer instanceof LTracerLib)) {
            ctx.log().warn("tracer.zabbix needs the local tracer (tracer.type = local): Zabbix trace output skipped.");
            return;
        }
        int interval = cfg.intValue("tracer.zabbix.send.interval", 15);
        String addr = cfg.string("tracer.zabbix.addr", "127.0.0.1");
        int port = cfg.intValue("tracer.zabbix.port", 10050);
        try {
            ZorkaAsyncThread<SymbolicRecord> output = ((LTracerLib) tracer).toZabbix(
                addr,
                port,
                cfg.string("tracer.net.host", agent.getZorkaLib().getHostname()),
                cfg.intValue("tracer.net.qlen", 64),
                cfg.intValue("tracer.zabbix.batch.size", 100),
                cfg.intValue("tracer.net.retries", 10),
                cfg.longValue("tracer.net.retry.time", 125L),
                cfg.longValue("tracer.net.retry.exp", 2L),
                cfg.intValue("tracer.net.timeout", 60000),
                interval);
            AgentModules.output(ctx, output, output);
            outputNames.add("Zabbix " + AgentModules.shown(addr) + ":" + port);
            ctx.log().debug("Setting tracer.zabbix.send.interval to " + interval);
        } catch (Exception e) {
            ctx.log().error("Cannot create Zabbix trace output: " + e);
        }
    }

    /**
     * @return URI patterns of the application's own pages, in the form of {@code http.trace.exclude}, for instrumentation
     *         packages that may not reach the configuration of the agent themselves; empty in the Standalone Agent
     */
    public static List<String> ownPaths(ModuleContext ctx) {
        return AgentModules.agent(ctx).getConfig().getOwnPaths();
    }

    /** @return short names of the outputs of traces that this Module has created, in their order, without credentials */
    public List<String> outputNames() {
        return Collections.unmodifiableList(outputNames);
    }

    /** @return true when the tracer is on ({@code tracer}, default no) */
    public boolean traceEnabled() {
        return traceEnabled;
    }

    /** @return true when the tracer and distributed tracing ({@code tracer.distributed}, default no) are on */
    public boolean dtraceEnabled() {
        return dtraceEnabled;
    }

    /**
     * @return context propagation flags of {@code tracer.propagation}: zipkin (default, also for unknown values),
     *         jaeger or w3c
     */
    public int dtraceInputFlags() {
        return dtraceInputFlags;
    }

    /** @return {@code tracer.min.trace.time} in ms (default 1000) */
    public long minTraceTime() {
        return minTraceTime;
    }

    /**
     * Has the tracer also leave out the message of every exception object {@code marked} says, and of its wrappers,
     * until the next start. It is asked when a record is submitted, on any thread; it must not throw.
     */
    public void hideMessagesIf(Predicate<Throwable> marked) {
        TraceHandler.setExceptionMessageRule(TraceHandler.getExceptionMessageRule().orIf(marked));
    }

    /**
     * @return true when the message of {@code t} must not be recorded
     *         ({@code tracer.exception.message.exclude}, {@link #hideMessagesIf}); never throws
     */
    public boolean hidesMessage(Throwable t) {
        return TraceHandler.getExceptionMessageRule().hides(t);
    }

    /** Counts one async key refused by a full table in {@code AsyncOverflow} (any thread: one atomic add). */
    public static void countAsyncOverflow() {
        AgentDiagnostics.inc(AgentDiagnostics.ASYNC_OVERFLOW);
    }
}
