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
package com.jitlogic.zorka.instrument.db.springtx;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.instrument.agent.TracerModule;

/**
 * Spring transactions (Module {@code db/springtx}, Probe Group {@code spring.tx}): a metric of every physical commit
 * and rollback of an {@code AbstractPlatformTransactionManager}, and on the Span it ends in the outcome and, for a
 * rollback, the class of the exception that caused it. No Span.
 *
 * <p>With tracing off only the completion Probes, which feed the metric, are registered.</p>
 */
public class SpringTxModule extends AgentModule {

    static final String GROUP = "spring.tx";

    private final SpringTxProbes probes;

    public SpringTxModule(ModuleContext ctx) {
        super(ctx);
        boolean trace = ctx.require(TracerModule.class).traceEnabled();
        probes = new SpringTxProbes(ctx, ctx.group(GROUP));
        if (trace) {
            probes.causes();
        }
        probes.completions();
    }

    /** @return the rollback cause this thread's Probes hold; null between completions */
    String currentCause() {
        return probes.currentCause();
    }
}
