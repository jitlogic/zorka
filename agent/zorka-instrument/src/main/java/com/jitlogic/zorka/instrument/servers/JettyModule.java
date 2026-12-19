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
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

/**
 * Jetty request tracing and statistics (Module {@code servers/jetty}): {@code JETTY_HTTP} on
 * {@code ServletHandler.doHandle} when {@code http.instrument.jetty} is on (default yes), built from the
 * {@link HttpModule} accessors. Required by {@code apache/activemq}.
 */
public class JettyModule extends AgentModule {

    private static final String MBS = "java";

    public JettyModule(ModuleContext ctx) {
        super(ctx);
        JvmModule jvm = ctx.require(JvmModule.class);
        HttpModule http = ctx.require(HttpModule.class);
        TracerModule tm = ctx.require(TracerModule.class);

        if (ctx.config().bool("http.instrument.jetty", true)) {
            instrument(http, tm.dtraceEnabled(), tm.dtraceInputFlags());
        }

        ZabbixModule.tagMetadata(ctx, "JETTY");

        jvm.autoregister();
    }

    private void instrument(HttpModule http, boolean dtrace, int dtraceInputFlags) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        // Chain as in the jetty script (no onReturn, no tracer.markError() on submit), null slots included.
        spy.add(spy.instrument("JETTY_HTTP")
            .onEnter(spy.fetchArg("REQ", 2), spy.fetchArg("RESP", 4),
                spy.format("URI", "${REQ.requestURI}"),
                http.trace() ? spy.subchain(
                    http.uriQualifier(),
                    tracer.begin("http", http.traceTime()),
                    tracer.attr("http.url", "URI"),
                    tracer.formatAttrs(ctx.agentAttrs(), "http.method", "${REQ.method}"),
                    http.headers() ? http.headersProcessor(true, false) : null
                ) : null,
                http.trace() && dtrace && http.headers()
                    ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_SERVER) : null,
                http.congestion() ? spy.zorkaStats(MBS, http.mbean(), "stats", "ALL", "T", null, Spy.ACTION_ENTER)
                    : null)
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
                    http.params() ? http.paramProcessor() : null,
                    http.cookies() ? http.cookiesProcessor(true, false) : null,
                    http.headers() ? http.headersProcessor(false, true) : null
                ) : null,
                spy.subchain(
                    spy.valSetFilter("STATUS", http.errorCodes()),
                    spy.markError()),
                http.stats() ? spy.zorkaStats(MBS, http.mbean(), "stats", "ALL", "T", null, http.statsAction()) : null,
                http.tagsChain())
            .include(spy.byMethod("org.eclipse.jetty.servlet.ServletHandler", "doHandle")));
    }
}
