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
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.db.DbMetrics;

import java.util.concurrent.atomic.AtomicInteger;

/** Gauges of r2dbc-pool 1.0: each {@code ConnectionPool} is tracked, by weak reference, when it is made. */
final class R2dbcPoolProbes {

    private static final String THIS = "THIS";
    private static final String CONFIG = "POOL_CONFIG";
    private static final String NAME = "POOL_NAME";

    private final Spy spy;
    private final Dyn dyn;
    private final ProbeGroup group;
    /** Number of the last pool without a name. */
    private final AtomicInteger unnamed = new AtomicInteger();

    R2dbcPoolProbes(ModuleContext ctx, ProbeGroup group) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.group = group;
    }

    void register() {
        DbMetrics.PoolGauges gauges = DbMetrics.poolGauges(group.metrics())
            .used("metrics", "get", "acquiredSize")
            .idle("metrics", "get", "idleSize")
            .max("metrics", "get", "maxAllocatedSize")
            .pending("metrics", "get", "pendingAcquireSize");
        group.add(spy.instrument("R2DBC_POOL")
            .onReturn(spy.fetchArg(THIS, 0), spy.fetchArg(CONFIG, 1), name(), gauges.trackState(spy, THIS, NAME))
            .include(spy.byMethod(0, "io.r2dbc.pool.ConnectionPool", "<init>", null,
                "io.r2dbc.pool.ConnectionPoolConfiguration", Spy.SM_NOARGS)));
    }

    /** The configured name, else {@code r2dbc-pool-<n>}. */
    private SpyProcessor name() {
        return rec -> {
            Object name = dyn.field(rec.get(CONFIG), "name");
            boolean named = name instanceof String && !((String) name).trim().isEmpty();
            rec.put(NAME, named ? name : "r2dbc-pool-" + unnamed.incrementAndGet());
            return rec;
        };
    }
}
