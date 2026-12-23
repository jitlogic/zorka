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
package com.jitlogic.zorka.instrument.db.cassandra;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;

/**
 * Cassandra (Module {@code db/cassandra}, Probe Group {@code cassandra}): every CQL request of the java-driver, whether
 * {@code com.datastax.oss} or {@code org.apache.cassandra} ships it, is a {@code db} Async Span that names the Spring
 * Data Cassandra template method it was made in ({@link CassandraProbes}).
 */
public class CassandraModule extends AgentModule {

    final CassandraProbes probes;

    public CassandraModule(ModuleContext ctx) {
        super(ctx);
        probes = new CassandraProbes(ctx, ctx.group("cassandra"));
        probes.register();
    }
}
