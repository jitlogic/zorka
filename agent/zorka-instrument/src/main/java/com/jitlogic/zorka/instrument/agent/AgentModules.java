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
import com.jitlogic.zorka.common.http.HttpProtocol;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.mod.ModuleContextImpl;
import com.jitlogic.zorka.core.spy.Tracer;

import java.util.regex.Matcher;

/** Glue the agent Modules share: core access and tracer outputs with their stop hooks. */
final class AgentModules {

    private AgentModules() {
    }

    /** @return the agent instance behind a Module's context (agent Modules run on core's context only) */
    static AgentInstance agent(ModuleContext ctx) {
        return ((ModuleContextImpl) ctx).agentInstance();
    }

    /**
     * @return the URL as a message may show it: scheme, host and port as the HTTP client takes them, and the path unless
     *         it has an {@code @}, as it may then be the rest of a password. The client refuses any other text with a
     *         scheme, so what does not match is an address of host and port, shown without user info.
     */
    static String shown(String address) {
        Matcher m = HttpProtocol.RE_URL.matcher(address);
        if (!m.matches()) {
            return address.substring(address.lastIndexOf('@') + 1);
        }
        String port = m.group(HttpProtocol.REG_URL_PORT), path = m.group(HttpProtocol.REG_URL_PATH);
        return m.group(HttpProtocol.REG_URL_PROTO) + "://" + m.group(HttpProtocol.REG_URL_ADDR)
            + (port != null ? port : "") + (path != null && path.indexOf('@') < 0 ? path.split("#", 2)[0] : "");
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
