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

import java.util.ArrayList;
import java.util.List;

/**
 * JDBC (Module {@code jdbc}, Probe Group {@code jdbc}): one {@code db} Span and one call of
 * {@code db.client.operation.duration} per outermost execution, commit and rollback of any driver behind any pool.
 */
public class JdbcModule extends AgentModule {

    /** Driver packages that are left out of Method Calls. */
    private static final String[] DRIVERS = {
        "org.postgresql.**", "com.mysql.**", "oracle.jdbc.**", "oracle.sql.**", "com.microsoft.sqlserver.**",
        "com.ibm.db2.**", "org.h2.**", "net.sourceforge.jtds.jdbc.**", "org.mariadb.jdbc.**", "org.firebirdsql.**",
        "org.sqlite.**", "org.hsqldb.**", "org.apache.derby.**"
    };

    private final JdbcStatements statements;

    public JdbcModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        cfg.obsolete("sql.stats", "use jdbc.instrument");
        cfg.obsolete("sql.stats.mbean", "metrics are db.client.*");
        cfg.obsolete("sql.trace", "use jdbc.instrument");
        cfg.obsolete("sql.trace.time", "tracer.min.trace.time applies");

        ZabbixModule.tagMetadata(ctx, "SQL");
        if (ctx.require(TracerModule.class).traceEnabled()) {
            ctx.tracer().exclude(DRIVERS);
        }

        statements = new JdbcStatements(ctx.dyn(), JdbcStatements.MAX_ENTRIES);
        // what other Probes of this package add to the Spans and to the return of an execution (see JdbcProbes)
        List<SpyProcessor> spanEnter = new ArrayList<SpyProcessor>();
        List<SpyProcessor> executeReturn = new ArrayList<SpyProcessor>();

        ProbeGroup group = ctx.group(JdbcProbes.GROUP);
        new JdbcProbes(ctx, group, statements, spanEnter, executeReturn, tags(cfg, group));
    }

    /** @return what is known about live statements */
    public JdbcStatements statements() {
        return statements;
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
