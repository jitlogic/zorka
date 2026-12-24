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
package com.jitlogic.zorka.instrument.db.springjdbc;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcModule;

/**
 * Spring JDBC (Module {@code db/springjdbc}, Probe Group {@code spring.jdbc}): names the {@code JdbcTemplate},
 * {@code NamedParameterJdbcTemplate} or {@code JdbcClient} operation on every JDBC Span run inside it. No Span, no
 * metric.
 *
 * <p>With tracing off no Probe is registered: the operation is only ever seen on a Span.</p>
 */
public class SpringJdbcModule extends AgentModule {

    static final String GROUP = "spring.jdbc";

    public SpringJdbcModule(ModuleContext ctx) {
        super(ctx);
        JdbcModule jdbc = ctx.require(JdbcModule.class);
        ProbeGroup group = ctx.group(GROUP);
        if (ctx.require(TracerModule.class).traceEnabled()) {
            new SpringJdbcProbes(ctx, group).operations(jdbc);
        }
    }
}
