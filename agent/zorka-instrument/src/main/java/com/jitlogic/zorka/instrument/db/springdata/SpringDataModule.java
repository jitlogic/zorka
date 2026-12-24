/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.db.springdata;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

/**
 * Spring Data of any store (Module {@code db/springdata}, Probe Group {@code spring.data}): a {@code db} Span and a
 * call of {@code spring.data.repository.invocation.duration} per synchronous repository call, a count of
 * {@code spring.data.repository.reactive.invocations} per reactive one (no Span), the operation and entity of Data
 * JDBC's aggregate template with a metric of its own, and the repository and entity of a Data REST request on its HTTP
 * server Span. No {@code RepositoryMethodInvocationListener} is registered.
 *
 * <p>With tracing off only the metrics are left.</p>
 */
public class SpringDataModule extends AgentModule {

    static final String GROUP = "spring.data";

    final SpringDataProbes probes;

    public SpringDataModule(ModuleContext ctx) {
        super(ctx);
        JdbcModule jdbc = ctx.require(JdbcModule.class);
        boolean trace = ctx.require(TracerModule.class).traceEnabled();
        ProbeGroup group = ctx.group(GROUP);
        RepositoryKinds kinds = new RepositoryKinds(ctx.dyn());
        probes = new SpringDataProbes(ctx, group, kinds, jdbc);
        probes.repositories();
        new SpringDataReactiveProbes(ctx, group, kinds).register();
        if (trace) {
            probes.queryKinds();
            probes.rest(ctx.require(HttpModule.class));
        }
        probes.aggregates();
    }
}
