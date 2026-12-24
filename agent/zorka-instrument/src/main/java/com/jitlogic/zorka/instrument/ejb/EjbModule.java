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
package com.jitlogic.zorka.instrument.ejb;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * Shared EJB setup (Module {@code ejb}): reads the {@code ejb.*} keys once and exposes what the EJB container
 * Modules ({@code servers/jbossejb}, {@code servers/wls}, {@code servers/glassfish}) build their definitions from:
 * switches, the argument processor and the begin, error and submit chains, so that the Probes of all containers
 * are alike.
 *
 * <p>The container Modules register their Probes through {@link #group()}, the Probe Group {@code ejb}: with
 * {@code ejb.instrument = no} none of them is registered. The group also declares the metrics
 * {@code rpc.server.duration} (Zabbix family {@code rpc.server}) and, with {@code ejb.tags},
 * {@code zorka.tag.duration} (family {@code zorka.tag}), which are then not exported. The former switch
 * {@code ejb} is obsolete and ignored.</p>
 */
public class EjbModule extends AgentModule {

    /** Name of the Probe Group of the EJB container Probes. */
    public static final String GROUP = "ejb";

    private static final String SYSTEM = "ejb";

    private final ProbeGroup group;
    private final boolean stats;
    private final CallMetric rpcMetric;
    private final CallMetric tagMetric;
    private final boolean trace;
    private final long traceTime;
    private final boolean params;
    private final String paramsPrefix;
    private final Predicate<String> paramsMatcher;
    private final Predicate<String> beanParamsMatcher;
    private final SpyProcessor tagsChain;
    private final SpyProcessor statsChain;
    private final SpyProcessor argProcessor;
    private final AtomicBoolean argProcessorLogged = new AtomicBoolean();

    public EjbModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        TracerModule tm = ctx.require(TracerModule.class);
        Spy spy = ctx.spy();

        group = ctx.group(GROUP);
        cfg.obsolete("ejb", "use ejb.instrument");
        stats = cfg.bool("ejb.stats", true);
        cfg.obsolete("ejb.stats.mbean", "statistics are the metrics rpc.server.duration and zorka.tag.duration "
            + "(Zabbix families rpc.server and zorka.tag)");

        trace = cfg.bool("ejb.trace", tm.traceEnabled());
        traceTime = cfg.longValue("ejb.trace.time", tm.minTraceTime());

        params = cfg.bool("ejb.params", trace);
        paramsPrefix = cfg.string("ejb.params.prefix", "zorka.call.arg.");
        paramsMatcher = cfg.matcher("ejb.params.include", "ejb.params.exclude");
        beanParamsMatcher = cfg.matcher("ejb.params.include.beans", "ejb.params.exclude.beans");

        argProcessor = argProcessor0(ctx.tracer());

        rpcMetric = stats ? group.metrics().call("rpc.server.duration", "s", "rpc.server",
            "rpc.system", "rpc.service", "rpc.method") : null;
        statsChain = stats ? spy.subchain(spy.put("RPC_SYSTEM", SYSTEM),
            spy.callStats(rpcMetric, "T", "RPC_SYSTEM", "CLASS", "METHOD")) : null;
        if (stats && cfg.bool("ejb.tags", false)) {
            tagMetric = group.metrics().call("zorka.tag.duration", "s", "zorka.tag", "zorka.tag.group", "zorka.tag");
            tagsChain = tagsChain(cfg, spy);
        } else {
            tagMetric = null;
            tagsChain = null;
        }

        ZabbixModule.tagMetadata(ctx, "HTTP");
    }

    /** One flat chain, as the {@code ejb} script built with {@code subchain(...).with(...)}. */
    private SpyProcessor tagsChain(ModuleConfig cfg, Spy spy) {
        ctx.log().info("Enabling EJB tagging ...");
        List<SpyProcessor> chain = new ArrayList<SpyProcessor>();
        chain.add(spy.put("TAG", cfg.string("ejb.tags.0", "OTHER")));
        for (int i = 1; ; i++) {
            String tag = "ejb.tags." + i;
            if (cfg.has(tag + ".class")) {
                ctx.log().info("EJB_TAG_CLASS: " + cfg.string(tag + ".class", null) + " -> " + cfg.string(tag, null));
                chain.add(spy.transform("TAG", "CLASS", cfg.string(tag + ".class", null), cfg.string(tag, null)));
            } else if (cfg.has(tag + ".method")) {
                ctx.log().info("EJB_TAG_METHOD: " + cfg.string(tag + ".method", null) + " -> "
                    + cfg.string(tag, null));
                chain.add(spy.transform("TAG", "METHOD", cfg.string(tag + ".method", null), cfg.string(tag, null)));
            } else {
                break;
            }
        }
        chain.add(spy.put("TAG_GROUP", SYSTEM));
        chain.add(spy.callStats(tagMetric, "T", "TAG_GROUP", "TAG"));
        return spy.subchain(chain.toArray(new SpyProcessor[0]));
    }

    private SpyProcessor argProcessor0(final Tracer tracer) {
        return rec -> {
            if (beanParamsMatcher.test((String) rec.get("CLASS"))) {
                rec.put("RET", str(rec.get("RET")));
                Object args = rec.get("ARGS");
                StringBuilder sb = new StringBuilder();
                if (args instanceof Object[]) {
                    Object[] a = (Object[]) args;
                    for (int i = 0; i < a.length; i++) {
                        String s = str(a[i]);
                        sb.append(sb.length() > 0 ? ", " : "").append(s);
                        if (trace) {
                            tracer.newAttr(paramsPrefix + i, s);
                        }
                    }
                }
                rec.put("PARAMS", sb.toString());
            }
            return rec;
        };
    }

    /** Only classes accepted by {@code ejb.params.include/exclude} get {@code toString()} called (safety). */
    private String str(Object obj) {
        if (obj == null) {
            return "null";
        }
        String cn = obj.getClass().getName();
        if (paramsMatcher.test(cn)) {
            try {
                return String.valueOf(obj.toString());
            } catch (RuntimeException e) {
                // falls back to the form of a class that is not accepted
            }
        }
        return "<" + cn + "@" + System.identityHashCode(obj) + ">";
    }

    // Accessors

    /** @return the Probe Group {@code ejb}, which every EJB container Module registers its Probes through */
    public ProbeGroup group() {
        return group;
    }

    /** @return {@code ejb.trace}: trace EJB calls (default: {@code tracer}) */
    public boolean trace() {
        return trace;
    }

    /** @return {@code ejb.trace.time} in ms (default: {@code tracer.min.trace.time}) */
    public long traceTime() {
        return traceTime;
    }

    /** @return {@code ejb.params}: format call arguments and result (default: {@link #trace()}) */
    public boolean params() {
        return params;
    }

    /** @return {@code ejb.stats}: collect EJB statistics (default yes) */
    public boolean stats() {
        return stats;
    }

    /**
     * @return the processor that formats {@code RET}, {@code ARGS} into {@code PARAMS} (and attributes when
     *         tracing) for beans accepted by {@code ejb.params.include.beans/exclude.beans}; the same instance for
     *         every caller
     */
    public SpyProcessor argProcessor() {
        if (argProcessorLogged.compareAndSet(false, true)) {
            ctx.log().info("EJB argument processing enabled.");
        }
        return argProcessor;
    }

    /**
     * @param dtrace           whether the Span takes its trace context from the call ({@code DFK_COMPONENT})
     * @param dtraceInputFlags flags of the trace context input
     * @return the chain that begins the Span of an EJB call, Trace Type {@code rpc}, once {@code CLASS} and
     *         {@code METHOD} are formatted; null when {@code ejb.trace} is off
     */
    public SpyProcessor rpcBegin(boolean dtrace, int dtraceInputFlags) {
        return rpcBegin(dtrace ? ctx.tracer().dtraceInput(dtraceInputFlags, Tracer.DFK_COMPONENT) : null);
    }

    /**
     * As {@link #rpcBegin(boolean, int)}, for a container whose Probe reads no trace context from the call: the Span
     * gets a context of its own, so that it stays in the Trace of the Span around it.
     *
     * @param dtrace whether the Span gets a trace context ({@code DFK_COMPONENT})
     * @return the chain; null when {@code ejb.trace} is off
     */
    public SpyProcessor rpcBeginOwnContext(boolean dtrace) {
        return rpcBegin(dtrace ? ctx.tracer().injectContext(Tracer.DFK_COMPONENT, null, null) : null);
    }

    /** @param context gives the Span its trace context, right after it is begun; null for none */
    private SpyProcessor rpcBegin(SpyProcessor context) {
        if (!trace) {
            return null;
        }
        Tracer tracer = ctx.tracer();
        return ctx.spy().subchain(
            tracer.begin(TraceTypes.RPC, traceTime),
            context,
            tracer.formatAttrs(ctx.agentAttrs(),
                "rpc.system", SYSTEM, "rpc.service", "${CLASS}", "rpc.method", "${METHOD}"));
    }

    /**
     * @return the processors of the {@code onError} stage that follow {@code fetchError("ERR")}: the trace is
     *         submitted (when tracing), the error message and the {@code error.type} of the metric are set
     */
    public SpyProcessor errorChain() {
        Spy spy = ctx.spy();
        return spy.subchain(
            trace ? ctx.tracer().flags(Tracer.SUBMIT_TRACE) : null,
            spy.format("MSG", "${ERR.message}"),
            spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"));
    }

    /**
     * @return the processors of the {@code onSubmit} stage that follow the argument processing: the result of the
     *         call as an attribute (when tracing), the call in {@code rpc.server.duration} (with {@code ejb.stats})
     *         and the call in {@code zorka.tag.duration} (with {@code ejb.tags})
     */
    public SpyProcessor submitChain() {
        return ctx.spy().subchain(
            trace ? ctx.tracer().attr("zorka.call.result", "RET") : null,
            statsChain,
            tagsChain);
    }
}
