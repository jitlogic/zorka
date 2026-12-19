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

package com.jitlogic.zorka.instrument.sql;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.Jmx;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

import java.util.ArrayList;
import java.util.List;

/**
 * SQL instrumentation shared by the JDBC driver Modules (was {@code sql.bsh}): statistics (optionally tagged by
 * statement), trace attributes, distributed tracing and the {@code sql.*} Zabbix keys. A driver Module builds its
 * spy definitions with {@link #instrumentStmt} and {@link #instrumentPStmt} and adds a matcher to each.
 */
public class SqlModule extends AgentModule {

    private static final String MBS = "java";

    private final Spy spy;
    private final Tracer tracer;
    private final Jmx jmx;
    private final TracerModule tracerModule;
    private final boolean trace;
    private final long traceTime;
    private final boolean params;
    private final String mbean;
    private final SpyProcessor statsChain;

    public SqlModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        spy = ctx.spy();
        tracer = ctx.tracer();
        jmx = ctx.jmx();
        tracerModule = ctx.require(TracerModule.class);

        boolean stats = cfg.bool("sql.stats", true);
        mbean = cfg.string("sql.stats.mbean", "zorka:type=ZorkaStats,name=SqlStats");
        params = cfg.bool("sql.params", false);
        trace = cfg.bool("sql.trace", tracerModule.traceEnabled());
        traceTime = cfg.longValue("sql.trace.time", tracerModule.minTraceTime());

        ZabbixModule.tagMetadata(ctx, "SQL");

        SpyProcessor tagsChain = null;
        if (stats && cfg.bool("sql.tags", false)) {
            tagsChain = tagsChain(cfg);
        }

        SpyProcessor chain = null;
        if (stats) {
            List<SpyProcessor> items = new ArrayList<SpyProcessor>();
            items.add(spy.zorkaStats(MBS, mbean, "stats", "ALL"));
            items.add(spy.zorkaStats(MBS, mbean, "stats", "${DB}"));
            if (tagsChain != null) {
                items.add(tagsChain);
            }
            chain = spy.subchain(items.toArray(new SpyProcessor[0]));
        }
        statsChain = chain;
    }

    private SpyProcessor tagsChain(ModuleConfig cfg) {
        ctx.log().info("Enabling SQL tagging ...");
        List<SpyProcessor> items = new ArrayList<SpyProcessor>();
        items.add(spy.put("TAG", cfg.string("sql.tags.0", "OTHER")));
        for (int i = 1; cfg.has("sql.tags." + i + ".sql"); i++) {
            String regex = cfg.string("sql.tags." + i + ".sql", null);
            String tag = cfg.string("sql.tags." + i, null);
            ctx.log().info("SQL_TAG: " + regex + " -> " + tag);
            items.add(spy.transform("TAG", "SQL", regex, tag));
        }
        items.add(spy.zorkaStats(MBS, mbean, "byTag", "${TAG}"));
        return spy.subchain(items.toArray(new SpyProcessor[0]));
    }

    /**
     * Spy definition of a JDBC statement execution method taking the SQL as its first argument: {@code THIS} is
     * argument 0 and {@code SQL} argument 1. The caller adds the matchers.
     *
     * @param name     spy definition name
     * @param dbFormat format of the database name or URL, for example {@code ${THIS.connection.url}}
     */
    public SpyDefinition instrumentStmt(String name, String dbFormat) {
        return definition(name, spy.fetchArg("SQL", 1), dbFormat, tracerModule.dtraceInputFlags());
    }

    /**
     * Spy definition of a prepared or callable statement execution method without arguments: {@code THIS} is
     * argument 0 and {@code SQL} is formatted from {@code sqlFormat}. The caller adds the matchers.
     *
     * @param name      spy definition name
     * @param dbFormat  format of the database name or URL
     * @param sqlFormat format of the SQL text, for example {@code ${THIS.sql}}
     */
    public SpyDefinition instrumentPStmt(String name, String dbFormat, String sqlFormat) {
        return definition(name, spy.format("SQL", sqlFormat), dbFormat, 0);
    }

    private SpyDefinition definition(String name, SpyDefArg sqlArg, String dbFormat, int dtraceDelFlags) {
        List<SpyDefArg> enter = new ArrayList<SpyDefArg>();
        enter.add(spy.fetchArg("THIS", 0));
        enter.add(sqlArg);
        enter.add(spy.format("DB", dbFormat));
        if (trace) {
            List<SpyProcessor> tr = new ArrayList<SpyProcessor>();
            tr.add(tracer.begin("db", traceTime));
            tr.add(tracer.formatAttrs(ctx.agentAttrs(), "db.statement", "${SQL}", "db.url", "${DB}", "db.type", "sql"));
            if (tracerModule.dtraceEnabled()) {
                tr.add(tracer.dtraceOutput(dtraceDelFlags, Tracer.DFK_CLIENT));
            }
            enter.add(spy.subchain(tr.toArray(new SpyProcessor[0])));
        }

        List<SpyDefArg> error = new ArrayList<SpyDefArg>();
        error.add(spy.fetchError("ERR"));
        if (trace) {
            error.add(tracer.flags(Tracer.SUBMIT_TRACE));
        }

        List<SpyDefArg> submit = new ArrayList<SpyDefArg>();
        submit.add(spy.strTime("TIME"));
        if (statsChain != null) {
            submit.add(statsChain);
        }

        return spy.instrument(name)
            .onEnter(enter.toArray(new SpyDefArg[0]))
            .onError(error.toArray(new SpyDefArg[0]))
            .onSubmit(submit.toArray(new SpyDefArg[0]));
    }

    /** @return true when statement parameters are attached to traces ({@code sql.params}, default no) */
    public boolean params() {
        return params;
    }

    /** @return the discovery document of the stats of attribute {@code attr}, one entry per {@code tag} */
    @ZabbixKey("sql.discovery")
    public String discovery(String attr, String tag) {
        return jmx.discovery(jmx.query(MBS, mbean, "name", "type").get(attr).listAs("**", tag));
    }

    /** @return number of calls of stats {@code attr}/{@code tag}; 0 when absent */
    @ZabbixKey("sql.calls")
    public Object calls(String attr, String tag) {
        return orZero(jmx.get(MBS, mbean, attr, tag, "calls"));
    }

    /** @return number of errors of stats {@code attr}/{@code tag}; 0 when absent */
    @ZabbixKey("sql.errors")
    public Object errors(String attr, String tag) {
        return orZero(jmx.get(MBS, mbean, attr, tag, "errors"));
    }

    /** @return longest time of stats {@code attr}/{@code tag} (collected since last read); 0 when absent */
    @ZabbixKey("sql.peak")
    public Object peak(String attr, String tag) {
        return orZero(jmx.get(MBS, mbean, attr, tag, "maxTimeCLR"));
    }

    /** @return peak number of threads of stats {@code attr}/{@code tag} (since last read); 0 when absent */
    @ZabbixKey("sql.threads")
    public Object threads(String attr, String tag) {
        return orZero(jmx.get(MBS, mbean, attr, tag, "maxThreadsCLR"));
    }

    /** @return 5 minutes average time per call of stats {@code attr}/{@code tag}; null when not known yet */
    @ZabbixKey("sql.avg5")
    public Double avg5(String attr, String tag) {
        return jmx.rate(MBS, mbean, attr, tag, "time", "calls", "AVG5");
    }

    /** @return 15 minutes average time per call of stats {@code attr}/{@code tag}; null when not known yet */
    @ZabbixKey("sql.avg15")
    public Double avg15(String attr, String tag) {
        return jmx.rate(MBS, mbean, attr, tag, "time", "calls", "AVG15");
    }

    private static Object orZero(Object value) {
        return value != null ? value : Integer.valueOf(0);
    }
}
