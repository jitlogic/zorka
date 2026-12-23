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
package com.jitlogic.zorka.instrument.db.jpa;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcModule;

/**
 * JPA and Hibernate (Module {@code db/jpa}, Probe Group {@code jpa}): the {@code EntityManager} operation on the JDBC
 * Spans it runs, the statement, flush and entity counts of a Hibernate session on the Span it closes in, the flush
 * metric and the counter of lock failures. No Hibernate {@code Statistics}, listener or interceptor is used.
 *
 * <p>With tracing off only the metric Probes (lock failures, flushes) are registered.</p>
 */
public class JpaModule extends AgentModule {

    static final String GROUP = "jpa";

    final HibernateProbes hibernate;

    public JpaModule(ModuleContext ctx) {
        super(ctx);
        JdbcModule jdbc = ctx.require(JdbcModule.class);
        boolean trace = ctx.require(TracerModule.class).traceEnabled();
        ProbeGroup group = ctx.group(GROUP);
        JpaProbes jpa = new JpaProbes(ctx, group);
        hibernate = new HibernateProbes(ctx, group);
        if (trace) {
            jpa.entityManager(jdbc);
            hibernate.sessionCounts();
        }
        jpa.lockFailures();
        hibernate.flushes();
    }
}
