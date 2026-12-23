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
package com.jitlogic.zorka.instrument.db.couchbase;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbParams;

/**
 * Couchbase Java SDK 3.4 to 3.13 (Module {@code db/couchbase}, Probe Group {@code couchbase}): a {@code db} Async Span
 * and one call of {@code db.client.operation.duration} per key-value operation and SQL++ query of the application
 * ({@link CouchbaseProbes}). Document ids, contents and results are never recorded; the messages of the SDK's
 * exceptions hold the document id, so the tracer leaves them out, those of their wrappers too.
 *
 * <p>With {@code tracer = no} no Probe is registered: duration and count come from the Async Span.</p>
 */
public class CouchbaseModule extends AgentModule {

    /** Probe Group of the Couchbase Probes. */
    public static final String GROUP = "couchbase";

    private static final String SDK = "com.couchbase.client.";

    /** Null without {@code sql.params} or Probes. */
    private final CouchbaseParams params;

    public CouchbaseModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group(GROUP);
        DbMetrics.Operations operations = DbMetrics.operations(group.metrics());
        boolean active = tm.traceEnabled() && group.enabled();
        params = active && DbParams.enabled(ctx.config()) ? new CouchbaseParams(ctx.dyn(), ctx.tracer()) : null;
        if (active) {
            tm.hideMessagesIf(t -> t.getClass().getName().startsWith(SDK));
            new CouchbaseProbes(ctx, operations, tm.dtraceEnabled(), params).register(group);
        }
    }

    /** @return number of built and not yet sent queries whose parameters are held (tests) */
    int heldParameters() {
        return params != null ? params.size() : 0;
    }
}
