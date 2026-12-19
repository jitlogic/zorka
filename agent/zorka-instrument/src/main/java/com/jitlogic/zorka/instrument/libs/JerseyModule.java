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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.rest.RestModule;

/** Jersey 2 server tracing (was {@code libs/jersey.bsh}): {@code JERSEY2_SERVICE}. */
public class JerseyModule extends AgentModule {

    public JerseyModule(ModuleContext ctx) {
        super(ctx);
        RestModule rest = ctx.require(RestModule.class);
        TracerModule tm = ctx.require(TracerModule.class);
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        spy.add(spy.instrument("JERSEY2_SERVICE")
            .onEnter(spy.fetchArg("REQ", 1),
                rest.trace() ? spy.subchain(
                    tracer.begin("rest", rest.traceTime()),
                    tm.dtraceEnabled() ? tracer.dtraceInput(tm.dtraceInputFlags(), Tracer.DFK_SERVER) : null
                ) : null)
            .onError(tracer.markError())
            .onSubmit(
                spy.get("SERVICE", "REQ", "baseUri"),
                rest.trace() ? tracer.formatAttrs(ctx.agentAttrs(), "rest.service", "${SERVICE}",
                    "http.url", "${REQ.requestUri}", "http.method", "${REQ.method}") : null,
                rest.stats() ? spy.subchain(
                    spy.zorkaStats("java", rest.mbean(), "stats", "SVC")
                ) : null)
            .include(spy.byMethod("org.glassfish.jersey.server.ApplicationHandler", "handle")));

        ZabbixModule.tagMetadata(ctx, "JERSEY");
    }
}
