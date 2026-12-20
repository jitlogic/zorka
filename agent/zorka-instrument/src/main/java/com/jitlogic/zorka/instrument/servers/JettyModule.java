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

package com.jitlogic.zorka.instrument.servers;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.JvmModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

import static com.jitlogic.zorka.instrument.http.HttpModule.F_EX;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_REQ;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_RESP;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_STATUS;

/**
 * Jetty request tracing and metrics (Module {@code servers/jetty}): {@code JETTY_HTTP} on
 * {@code ServletHandler.doHandle}, a server begin point of the HTTP span model, registered through the Probe Group
 * {@code http.server} ({@code http.server.instrument}; the former switch {@code http.instrument.jetty} is obsolete).
 * Required by {@code apache/activemq}.
 */
public class JettyModule extends AgentModule {

    public JettyModule(ModuleContext ctx) {
        super(ctx);
        JvmModule jvm = ctx.require(JvmModule.class);
        HttpModule http = ctx.require(HttpModule.class);

        ctx.config().obsolete("http.instrument.jetty", "use http.server.instrument");
        instrument(http);

        ZabbixModule.tagMetadata(ctx, "JETTY");

        jvm.autoregister();
    }

    private void instrument(HttpModule http) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        // Null slots are skipped by the agent.
        http.serverGroup().add(spy.instrument("JETTY_HTTP")
            .onEnter(spy.fetchArg(F_REQ, 2), spy.fetchArg(F_RESP, 4),
                http.servletRequest(),
                http.serverBegin(F_REQ, http.servletHeaders()))
            .onReturn(spy.format(F_STATUS, "${RESP.status}"))
            .onError(spy.fetchError(F_EX), spy.format(F_STATUS, "${RESP.status}"))
            .onSubmit(
                http.serverEnd(),
                spy.get("USER", F_REQ, "remoteUser"),
                http.trace() ? spy.subchain(
                    tracer.attr("enduser.id", "USER"),
                    http.params() ? http.paramProcessor() : null,
                    http.cookies() ? http.cookiesProcessor(true, false) : null,
                    http.headers() ? http.headersProcessor(true, true) : null
                ) : null,
                http.tagsChain())
            .include(spy.byMethod("org.eclipse.jetty.servlet.ServletHandler", "doHandle"))
            .guard(HttpModule.SERVER_GUARD));
    }
}
