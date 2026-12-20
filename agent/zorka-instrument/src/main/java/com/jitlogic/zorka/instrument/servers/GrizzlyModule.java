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
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

/**
 * Grizzly request tracing and statistics (Module {@code servers/grizzly}): {@code GRIZZLY_HTTP} on
 * {@code HttpHandler.doHandle}, built from the {@link HttpModule} accessors and registered through the Probe Group
 * {@code http.server} ({@code http.server.instrument}; the former switch {@code http.instrument.grizzly} is obsolete
 * and ignored).
 */
public class GrizzlyModule extends AgentModule {

    public GrizzlyModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);
        TracerModule tm = ctx.require(TracerModule.class);

        ctx.config().obsolete("http.instrument.grizzly", "use http.server.instrument");
        instrument(http, tm.dtraceEnabled(), tm.dtraceInputFlags());
    }

    private void instrument(HttpModule http, boolean dtrace, int dtraceInputFlags) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        // Null slots are skipped by the agent.
        ctx.group("http.server").add(spy.instrument("GRIZZLY_HTTP")
            .onEnter(spy.fetchArg("REQ", 1), spy.fetchArg("RESP", 2),
                spy.format("URI", "${REQ.request.requestURI}"),
                http.trace() ? spy.subchain(
                    http.uriQualifier(),
                    tracer.begin(TraceTypes.HTTP, http.traceTime()),
                    http.serverKind(),
                    tracer.formatAttrs(ctx.agentAttrs(), "url.path", "${URI}"),
                    http.headers() ? http.headersProcessor(true, false) : null,
                    dtrace && http.headers() ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_SERVER) : null
                ) : null,
                http.serverEnter())
            .onError(spy.fetchError("EX"), http.errorAttrs())
            .onSubmit(
                spy.strTime("TIME"),
                spy.format("STATUS", "${RESP.status}"),
                spy.format("METHOD", "${REQ.method}"),
                spy.get("USER", "REQ", "remoteUser"),
                http.trace() ? spy.subchain(
                    http.uriQualifier(),
                    tracer.attr("http.request.method", "METHOD"),
                    tracer.attr("http.response.status_code", "STATUS"),
                    tracer.filterBy("STATUS", null, http.errorCodes(), null, null),
                    tracer.attr("enduser.id", "USER"),
                    http.cookies() ? http.cookiesProcessor(true, true) : spy.put("COOKIES", ""),
                    http.params() ? http.paramProcessor() : spy.put("PARAMS", "")
                ) : null,
                http.statusError(true),
                http.redirQualifier(),
                http.serverStats(),
                http.tagsChain())
            .include(spy.byMethod(0, "org.glassfish.grizzly.http.server.HttpHandler", "doHandle", "boolean")));
    }
}
