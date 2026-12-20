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
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SQL instrumentation shared by the JDBC driver Modules (Module {@code sql}): statistics in the metric
 * {@code db.client.operation.duration} (optionally tagged by statement, in {@code zorka.tag.duration}), trace
 * attributes and distributed tracing. A driver Module builds its spy definitions with {@link #instrumentStmt} and
 * {@link #instrumentPStmt} and adds a matcher to each.
 * <p>
 * A driver gives the {@code DB} value (what its connection tells about the database) and its kind
 * ({@link DbValue}); the Module turns it into connection fields of the record once per call, outside the trace
 * subchain, so the metric works with tracing off. The raw value is never an attribute or a label.
 */
public class SqlModule extends AgentModule {

    /** What the {@code DB} value of a driver is. */
    public enum DbValue {
        /** A JDBC URL: server address, port and database name are taken from it ({@link JdbcUrl}). */
        URL,
        /** A database name: {@code db.namespace}. */
        NAME,
        /** A JNDI (data source) name: {@code db.client.connection.pool.name}. */
        POOL,
        /** Nothing worth recording. */
        NONE
    }

    /** Longest database name used as the {@code db.namespace} label of the metric. */
    static final int MAX_NS_LABEL = 64;

    /** Most distinct {@code DB} values a definition remembers the parsed form of. */
    private static final int MAX_CACHED = 256;

    private final Spy spy;
    private final Tracer tracer;
    private final TracerModule tracerModule;
    private final boolean trace;
    private final long traceTime;
    private final boolean params;
    private final SpyProcessor statsChain;

    public SqlModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        spy = ctx.spy();
        tracer = ctx.tracer();
        tracerModule = ctx.require(TracerModule.class);

        boolean stats = cfg.bool("sql.stats", true);
        cfg.obsolete("sql.stats.mbean", "SQL statistics are the metric " + DbClientMetric.NAME
            + ", read with the Zabbix keys " + DbClientMetric.FAMILY + ".*");
        params = cfg.bool("sql.params", false);
        trace = cfg.bool("sql.trace", tracerModule.traceEnabled());
        traceTime = cfg.longValue("sql.trace.time", tracerModule.minTraceTime());

        ZabbixModule.tagMetadata(ctx, "SQL");

        SpyProcessor chain = null;
        if (stats) {
            List<SpyProcessor> items = new ArrayList<SpyProcessor>();
            items.add(DbClientMetric.callStats(spy, DbClientMetric.declare(ctx.metrics())));
            if (cfg.bool("sql.tags", false)) {
                items.add(tagsChain(cfg));
            }
            chain = spy.subchain(items.toArray(new SpyProcessor[0]));
        }
        statsChain = chain;
    }

    private SpyProcessor tagsChain(ModuleConfig cfg) {
        ctx.log().info("Enabling SQL tagging ...");
        CallMetric tagMetric = ctx.metrics().call("zorka.tag.duration", "s", "zorka.tag", "zorka.tag.group",
            "zorka.tag");
        List<SpyProcessor> items = new ArrayList<SpyProcessor>();
        items.add(spy.put("TAG_GROUP", "sql"));
        items.add(spy.put("TAG", cfg.string("sql.tags.0", "OTHER")));
        for (int i = 1; cfg.has("sql.tags." + i + ".sql"); i++) {
            String regex = cfg.string("sql.tags." + i + ".sql", null);
            String tag = cfg.string("sql.tags." + i, null);
            ctx.log().info("SQL_TAG: " + regex + " -> " + tag);
            items.add(spy.transform("TAG", "SQL", regex, tag));
        }
        items.add(spy.callStats(tagMetric, "T", "TAG_GROUP", "TAG"));
        return spy.subchain(items.toArray(new SpyProcessor[0]));
    }

    /**
     * Spy definition of a JDBC statement execution method taking the SQL as its first argument: {@code THIS} is
     * argument 0 and {@code SQL} argument 1. The caller adds the matchers.
     *
     * @param name     spy definition name
     * @param dbSystem {@code db.system.name} of the driver; null when the URL tells (jTDS)
     * @param kind     what the {@code DB} value is
     * @param dbFormat format of the {@code DB} value, for example {@code ${THIS.connection.url}}; null for
     *                 {@link DbValue#NONE}
     */
    public SpyDefinition instrumentStmt(String name, String dbSystem, DbValue kind, String dbFormat) {
        return definition(name, spy.fetchArg("SQL", 1), dbSystem, kind, dbFormat);
    }

    /**
     * Spy definition of a prepared or callable statement execution method without arguments: {@code THIS} is
     * argument 0 and {@code SQL} is formatted from {@code sqlFormat}. The caller adds the matchers.
     *
     * @param name      spy definition name
     * @param dbSystem  {@code db.system.name} of the driver; null when the URL tells (jTDS)
     * @param kind      what the {@code DB} value is
     * @param dbFormat  format of the {@code DB} value; null for {@link DbValue#NONE}
     * @param sqlFormat format of the SQL text, for example {@code ${THIS.sql}}
     */
    public SpyDefinition instrumentPStmt(String name, String dbSystem, DbValue kind, String dbFormat,
                                         String sqlFormat) {
        return definition(name, spy.format("SQL", sqlFormat), dbSystem, kind, dbFormat);
    }

    private SpyDefinition definition(String name, SpyDefArg sqlArg, String dbSystem, DbValue kind, String dbFormat) {
        List<SpyDefArg> enter = new ArrayList<SpyDefArg>();
        enter.add(spy.fetchArg("THIS", 0));
        enter.add(sqlArg);
        if (dbFormat != null) {
            enter.add(spy.format("DB", dbFormat));
        }
        if (trace || statsChain != null) {
            enter.add(connection(dbSystem, kind));
        }
        if (trace) {
            enter.add(spy.subchain(traceChain(dbSystem, kind)));
        }

        List<SpyDefArg> error = new ArrayList<SpyDefArg>();
        error.add(spy.fetchError("ERR"));
        error.add(spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"));
        if (trace) {
            error.add(tracer.flags(Tracer.SUBMIT_TRACE));
        }

        List<SpyDefArg> submit = new ArrayList<SpyDefArg>();
        if (statsChain != null) {
            submit.add(statsChain);
        }

        return spy.instrument(name)
            .onEnter(enter.toArray(new SpyDefArg[0]))
            .onError(error.toArray(new SpyDefArg[0]))
            .onSubmit(submit.toArray(new SpyDefArg[0]));
    }

    private SpyProcessor[] traceChain(String dbSystem, DbValue kind) {
        List<SpyProcessor> tr = new ArrayList<SpyProcessor>();
        tr.add(tracer.begin(TraceTypes.DB, traceTime));
        if (dbSystem != null) {
            tr.add(tracer.formatAttrs(ctx.agentAttrs(), "db.query.text", "${SQL}", "db.system.name", dbSystem));
        } else {
            tr.add(tracer.formatAttrs(ctx.agentAttrs(), "db.query.text", "${SQL}"));
            tr.add(tracer.attr("db.system.name", "DB_SYSTEM"));
        }
        switch (kind) {
            case URL:
                tr.add(tracer.attr("server.address", "DB_ADDR"));
                tr.add(tracer.attr("server.port", "DB_PORT"));
                tr.add(tracer.attr("db.namespace", "DB_NAMESPACE"));
                break;
            case NAME:
                tr.add(tracer.attr("db.namespace", "DB_NAMESPACE"));
                break;
            case POOL:
                tr.add(tracer.attr("db.client.connection.pool.name", "DB_POOL"));
                break;
            default:
                break;
        }
        if (tracerModule.dtraceEnabled()) {
            tr.add(tracer.injectContext(Tracer.DFK_CLIENT, null, null));
        }
        return tr.toArray(new SpyProcessor[0]);
    }

    /** Connection data of one {@code DB} value, as record fields. */
    private static final class Conn {
        final String system;
        final String address;
        final Integer port;
        final String namespace;
        final String label;
        final String pool;

        Conn(String system, String address, Integer port, String namespace, String pool) {
            this.system = system;
            this.address = address;
            this.port = port;
            this.namespace = namespace;
            this.label = namespace != null && namespace.length() <= MAX_NS_LABEL ? namespace : null;
            this.pool = pool;
        }
    }

    /**
     * Puts the connection fields into the record: {@code DB_SYSTEM}, {@code DB_NS_LABEL} (label of the metric, null
     * when unknown or longer than {@link #MAX_NS_LABEL}), {@code DB_OP} (null) and by kind {@code DB_ADDR}, {@code DB_PORT},
     * {@code DB_NAMESPACE} or {@code DB_POOL}. Parsed values are remembered per distinct {@code DB} value.
     */
    private SpyProcessor connection(final String dbSystem, final DbValue kind) {
        final Map<String, Conn> cache = new ConcurrentHashMap<String, Conn>();
        final Conn empty = dbSystem != null ? new Conn(dbSystem, null, null, null, null) : null;
        return rec -> {
            Object db = rec.get("DB");
            String value = db != null && kind != DbValue.NONE ? db.toString() : null;
            Conn conn;
            if (value == null) {
                conn = empty != null ? empty : new Conn(JdbcUrl.system(null), null, null, null, null);
            } else {
                conn = cache.get(value);
                if (conn == null) {
                    conn = conn(value, dbSystem, kind);
                    if (cache.size() < MAX_CACHED) {
                        cache.put(value, conn);
                    }
                }
            }
            rec.put("DB_SYSTEM", conn.system);
            // a label field must exist in the record, null leaves the label absent (Spy.callStats)
            rec.put("DB_NS_LABEL", conn.label);
            rec.put("DB_OP", null);
            if (conn.address != null) {
                rec.put("DB_ADDR", conn.address);
            }
            if (conn.port != null) {
                rec.put("DB_PORT", conn.port);
            }
            if (conn.namespace != null) {
                rec.put("DB_NAMESPACE", conn.namespace);
            }
            if (conn.pool != null) {
                rec.put("DB_POOL", conn.pool);
            }
            return rec;
        };
    }

    private static Conn conn(String value, String dbSystem, DbValue kind) {
        String system = dbSystem != null ? dbSystem : JdbcUrl.system(value);
        switch (kind) {
            case URL:
                JdbcUrl url = JdbcUrl.parse(value);
                return new Conn(system, url.serverAddress(), url.serverPort(), url.namespace(), null);
            case NAME:
                return new Conn(system, null, null, value, null);
            case POOL:
                return new Conn(system, null, null, null, value);
            default:
                return new Conn(system, null, null, null, null);
        }
    }

    /** @return true when statement parameters are attached to traces ({@code sql.params}, default no) */
    public boolean params() {
        return params;
    }
}
