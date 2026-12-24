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
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.db.DbParams;

import java.util.ArrayList;
import java.util.List;

/**
 * JDBC (Module {@code jdbc}, Probe Group {@code jdbc}): one {@code db} Span and one call of
 * {@code db.client.operation.duration} per outermost execution, commit and rollback of any driver behind any pool.
 *
 * <p>With {@code sql.params=yes} the Spans carry the bind values of their statement ({@link JdbcParamsProbes}). The
 * Optional Probe Group {@code jdbc.rows} counts the rows read from each result set ({@link JdbcRowsProbes}). Probe
 * Group {@code jdbc.pool} monitors the connection pools ({@link JdbcPoolProbes}).</p>
 *
 * <p>Probes of upper layers (templates, mappers, repositories) put attributes on those Spans with the logical
 * operation of the current thread, {@link #opBegin} and {@link #opEnd}.</p>
 */
public class JdbcModule extends AgentModule {

    /** Record field of {@link #opBegin} and {@link #opEnd}: the token of the frame that was opened. */
    public static final String OP_TOKEN = "JDBC_OP";

    /** Record field set by {@link #opEnd}: the outermost JDBC executions run while the frame was open. */
    public static final String OP_EXECS = "JDBC_EXECS";

    /** Driver packages that are left out of Method Calls. */
    private static final String[] DRIVERS = {
        "org.postgresql.**", "com.mysql.**", "oracle.jdbc.**", "oracle.sql.**", "com.microsoft.sqlserver.**",
        "com.ibm.db2.**", "org.h2.**", "net.sourceforge.jtds.jdbc.**", "org.mariadb.jdbc.**", "org.firebirdsql.**",
        "org.sqlite.**", "org.hsqldb.**", "org.apache.derby.**"
    };

    private final JdbcStatements statements;
    private final JdbcOpContext operations;
    /** Null with group {@code jdbc.pool} off. */
    private JdbcPoolProbes poolProbes;

    public JdbcModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        cfg.obsolete("sql.stats", "use jdbc.instrument");
        cfg.obsolete("sql.stats.mbean", "metrics are db.client.*");
        cfg.obsolete("sql.trace", "use jdbc.instrument");
        cfg.obsolete("sql.trace.time", "tracer.min.trace.time applies");

        ZabbixModule.tagMetadata(ctx, "SQL");
        boolean trace = ctx.require(TracerModule.class).traceEnabled();
        if (trace) {
            ctx.tracer().exclude(DRIVERS);
        }

        statements = new JdbcStatements(ctx.dyn(), JdbcStatements.MAX_ENTRIES);
        // what other Probes of this package add to the Spans and to the return of an execution (see JdbcProbes)
        List<SpyProcessor> spanEnter = new ArrayList<SpyProcessor>();
        List<SpyProcessor> executeReturn = new ArrayList<SpyProcessor>();

        ProbeGroup group = ctx.group(JdbcProbes.GROUP);
        // without Spans there is nothing to copy the frames to
        boolean active = group.enabled() && trace;
        operations = new JdbcOpContext(ctx.tracer(), active);
        if (active) {
            spanEnter.add(operations.span());
        }
        if (active && DbParams.enabled(cfg)) {
            new JdbcParamsProbes(ctx, group, spanEnter);
        }
        // declared even when off, so that its switches are known
        ProbeGroup rows = ctx.optionalGroup(JdbcRowsProbes.GROUP);
        if (rows.enabled() && group.enabled()) {
            new JdbcRowsProbes(ctx, rows, statements, spanEnter, executeReturn);
        }
        new JdbcProbes(ctx, group, statements, spanEnter, executeReturn, tags(cfg, group));

        // pools are monitored with or without Spans, and with group jdbc on or off
        ProbeGroup pools = ctx.group(JdbcPoolProbes.GROUP);
        if (pools.enabled()) {
            poolProbes = new JdbcPoolProbes(ctx, pools);
        }
    }

    /** @return what is known about live statements */
    public JdbcStatements statements() {
        return statements;
    }

    /**
     * Opens a frame of the current thread's logical operation: every JDBC Span executed until {@link #opEnd},
     * commits and rollbacks included, copies the frame's attributes. An ENTER processor, and the last one of its
     * Probe's ENTER chain: a later processor that drops the record would leave the frame open. Frames nest, an inner
     * one wins on a shared attribute name, and a thread stores at most 16; a deeper frame stores nothing but is still
     * paired with its {@code opEnd}. Nothing is handed to other threads.
     *
     * @param attrField pairs of attribute name and record field; a pair whose field value is non-null is held as
     *                  {@code String.valueOf} of it. The record gets the frame's token in {@link #OP_TOKEN}.
     * @return the processor; with group {@code jdbc} or tracing off it passes records through
     * @throws IllegalArgumentException for an odd number of arguments or a null one
     */
    public SpyProcessor opBegin(String... attrField) {
        return operations.begin(attrField);
    }

    /**
     * Closes the frame the same Probe opened with {@link #opBegin}: put it first in both {@code onReturn} and
     * {@code onError}. It closes the stack down to the record's token, so frames that inner Probes left open go too,
     * and puts into {@link #OP_EXECS} ({@code Integer}) the number of outermost JDBC executions run on this thread
     * while the frame was open, those of nested frames included; a frame beyond the 16th gets none. A record without
     * a token changes nothing; a token that fits no open frame drops all frames of the thread.
     *
     * @return the processor; with group {@code jdbc} or tracing off it passes records through
     */
    public SpyProcessor opEnd() {
        return operations.end();
    }

    JdbcPoolProbes poolProbes() {
        return poolProbes;
    }

    JdbcOpContext opContext() {
        return operations;
    }

    /** @return counts Spans by tag of their SQL ({@code sql.tags*}); null when that is off */
    private SpyProcessor tags(ModuleConfig cfg, ProbeGroup group) {
        if (!group.enabled() || !cfg.bool("sql.tags", false)) {
            return null;
        }
        Spy spy = ctx.spy();
        ctx.log().info("Enabling SQL tagging ...");
        CallMetric metric = group.metrics().call("zorka.tag.duration", "s", "zorka.tag", "zorka.tag.group",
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
        items.add(spy.callStats(metric, "T", "TAG_GROUP", "TAG"));
        return spy.subchain(items.toArray(new SpyProcessor[0]));
    }
}
