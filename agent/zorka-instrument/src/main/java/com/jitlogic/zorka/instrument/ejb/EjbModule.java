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
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * Shared EJB setup (Module {@code ejb}): reads the {@code ejb.*} keys once and exposes what the EJB container
 * Modules ({@code servers/jbossejb}, {@code servers/wls}, {@code servers/glassfish}) build their definitions from:
 * switches, the statistics MBean, the argument processor and the tags chain. Answers the {@code ejb.*} Zabbix keys.
 */
public class EjbModule extends AgentModule {

    private static final String MBS = "java";

    private final boolean enabled;
    private final boolean stats;
    private final String mbean;
    private final boolean trace;
    private final long traceTime;
    private final boolean params;
    private final String paramsPrefix;
    private final Predicate<String> paramsMatcher;
    private final Predicate<String> beanParamsMatcher;
    private final SpyProcessor tagsChain;
    private final SpyProcessor argProcessor;
    private final AtomicBoolean argProcessorLogged = new AtomicBoolean();

    public EjbModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        TracerModule tm = ctx.require(TracerModule.class);
        Spy spy = ctx.spy();

        enabled = cfg.bool("ejb", true);
        stats = cfg.bool("ejb.stats", true);
        mbean = cfg.string("ejb.stats.mbean", "zorka:type=ZorkaStats,name=EjbStats");

        trace = cfg.bool("ejb.trace", tm.traceEnabled());
        traceTime = cfg.longValue("ejb.trace.time", tm.minTraceTime());

        params = cfg.bool("ejb.params", trace);
        paramsPrefix = cfg.string("ejb.params.prefix", "ejb.call.arg.");
        paramsMatcher = cfg.matcher("ejb.params.include", "ejb.params.exclude");
        beanParamsMatcher = cfg.matcher("ejb.params.include.beans", "ejb.params.exclude.beans");

        argProcessor = argProcessor0(ctx.tracer());

        tagsChain = stats && cfg.bool("ejb.tags", false) ? tagsChain(cfg, spy) : null;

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
        chain.add(spy.zorkaStats(MBS, mbean, "byTag", "${TAG}"));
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

    /** @return {@code ejb}: EJB monitoring switch (default yes) */
    public boolean enabled() {
        return enabled;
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

    /** @return {@code ejb.stats.mbean}: MBean of the EJB statistics */
    public String mbean() {
        return mbean;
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

    /** @return tags the call by {@code ejb.tags.N.class/.method} and counts it by tag; null when {@code ejb.tags} is off */
    public SpyProcessor tagsChain() {
        return tagsChain;
    }

    // Zabbix Keys; attr is the statistics attribute of the MBean (stats, byMethod, byTag), tag the statistic in it.

    /** @return discovery of the statistics in attribute {@code attr}, the names under {@code tag} */
    @ZabbixKey("ejb.discovery")
    public String discovery(String attr, String tag) {
        return ctx.jmx().discovery(ctx.jmx().query(MBS, mbean, "name", "type").get(attr).listAs("**", tag));
    }

    /** @return number of calls; 0 when there is no such statistic */
    @ZabbixKey("ejb.calls")
    public Object calls(String attr, String tag) {
        return stat(attr, tag, "calls");
    }

    /** @return number of errors; 0 when there is no such statistic */
    @ZabbixKey("ejb.errors")
    public Object errors(String attr, String tag) {
        return stat(attr, tag, "errors");
    }

    /** @return peak execution time since the last read; 0 when there is no such statistic */
    @ZabbixKey("ejb.peak")
    public Object peak(String attr, String tag) {
        return stat(attr, tag, "maxTimeCLR");
    }

    /** @return peak number of threads since the last read; 0 when there is no such statistic */
    @ZabbixKey("ejb.threads")
    public Object threads(String attr, String tag) {
        return stat(attr, tag, "maxThreadsCLR");
    }

    /** @return average execution time over 5 minutes */
    @ZabbixKey("ejb.avg5")
    public Double avg5(String attr, String tag) {
        return ctx.jmx().rate(MBS, mbean, attr, tag, "time", "calls", "AVG5");
    }

    /** @return average execution time over 15 minutes */
    @ZabbixKey("ejb.avg15")
    public Double avg15(String attr, String tag) {
        return ctx.jmx().rate(MBS, mbean, attr, tag, "time", "calls", "AVG15");
    }

    private Object stat(String attr, String tag, String field) {
        Object v = ctx.jmx().get(MBS, mbean, attr, tag, field);
        return v != null ? v : 0;
    }
}
