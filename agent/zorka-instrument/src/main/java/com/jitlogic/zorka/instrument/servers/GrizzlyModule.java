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
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

/**
 * Grizzly request tracing and statistics (Module {@code servers/grizzly}): {@code GRIZZLY_HTTP} on
 * {@code HttpHandler.doHandle} when {@code http.instrument.grizzly} is on (default yes), built from the
 * {@link HttpModule} accessors.
 */
public class GrizzlyModule extends AgentModule {

    private static final String MBS = "java";

    public GrizzlyModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);
        TracerModule tm = ctx.require(TracerModule.class);

        if (ctx.config().bool("http.instrument.grizzly", true)) {
            instrument(http, tm.dtraceEnabled(), tm.dtraceInputFlags());
        }
    }

    private void instrument(HttpModule http, boolean dtrace, int dtraceInputFlags) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        // Chain as in the grizzly script, null slots included (the agent skips them).
        spy.add(spy.instrument("GRIZZLY_HTTP")
            .onEnter(spy.fetchArg("REQ", 1), spy.fetchArg("RESP", 2),
                spy.format("URI", "${REQ.request.requestURI}"),
                http.trace() ? spy.subchain(
                    http.uriQualifier(),
                    tracer.begin("http", http.traceTime()),
                    tracer.attr("http.url", "URI"),
                    tracer.formatAttrs(ctx.agentAttrs(), "http.method", "${REQ.method}"),
                    http.headers() ? http.headersProcessor(true, false) : null,
                    dtrace && http.headers() ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_SERVER) : null
                ) : null,
                http.congestion() ? spy.zorkaStats(MBS, http.mbean(), "stats", "ALL", "T", null, Spy.ACTION_ENTER)
                    : null)
            .onReturn(spy.put("ERR", ""))
            .onError(spy.fetchError("EX"), spy.format("ERR", "${EX}"),
                http.trace() ? spy.subchain(
                    http.uriQualifier(),
                    tracer.flags(Tracer.SUBMIT_TRACE),
                    tracer.attr("jvm.exception", "ERR")
                ) : null)
            .onSubmit(
                spy.strTime("TIME"),
                spy.format("STATUS", "${RESP.status}"),
                spy.get("USER", "REQ", "remoteUser"),
                http.trace() ? spy.subchain(
                    http.uriQualifier(),
                    tracer.attr("http.status_code", "STATUS"),
                    tracer.filterBy("STATUS", null, http.errorCodes(), null, null),
                    tracer.attr("http.user", "USER"),
                    http.cookies() ? http.cookiesProcessor(true, true) : spy.put("COOKIES", ""),
                    http.params() ? http.paramProcessor() : spy.put("PARAMS", "")
                ) : null,
                spy.subchain(
                    spy.valSetFilter("STATUS", http.errorCodes()),
                    spy.markError(), tracer.markError()),
                http.redirQualifier(),
                http.stats() ? spy.zorkaStats(MBS, http.mbean(), "stats", "ALL", "T", null, http.statsAction()) : null,
                http.tagsChain())
            .include(spy.byMethod(0, "org.glassfish.grizzly.http.server.HttpHandler", "doHandle", "boolean")));
    }
}
