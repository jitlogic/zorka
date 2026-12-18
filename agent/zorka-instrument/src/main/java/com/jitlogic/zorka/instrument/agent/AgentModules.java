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

package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.common.ZorkaService;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.mod.ModuleContextImpl;
import com.jitlogic.zorka.core.spy.Tracer;

/** Glue the agent Modules share: core access and tracer outputs with their stop hooks. */
final class AgentModules {

    private AgentModules() {
    }

    /** @return the agent instance behind a Module's context (agent Modules run on core's context only) */
    static AgentInstance agent(ModuleContext ctx) {
        return ((ModuleContextImpl) ctx).agentInstance();
    }

    /**
     * Adds a tracer output and registers its stop hook: the hook removes the output first (so no record reaches a
     * stopped thread), then shuts the threads down.
     *
     * @param out     output to add
     * @param threads threads feeding or being the output, shut down on stop
     */
    static void output(ModuleContext ctx, final ZorkaSubmitter<SymbolicRecord> out, final ZorkaService... threads) {
        final Tracer tracer = agent(ctx).getTracer();
        agent(ctx).getTracerLib().output(out);
        ctx.onStop(() -> {
            tracer.removeOutput(out);
            for (ZorkaService t : threads) {
                t.shutdown();
            }
        });
    }
}
