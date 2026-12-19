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
import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

/**
 * Undertow request tracing and statistics (Module {@code servers/undertow}): {@code UNDERTOW_HTTP_2} on
 * {@code Connectors.executeRootHandler} when {@code http.instrument.undertow} is on (default yes), built from the
 * {@link HttpModule} accessors. Parameters, cookies and headers of the {@code HttpServerExchange} are copied
 * declaratively ({@code AttrCopy}).
 */
public class UndertowModule extends AgentModule {

    private static final String MBS = "java";

    public UndertowModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);
        TracerModule tm = ctx.require(TracerModule.class);

        if (ctx.config().bool("http.instrument.undertow", true)) {
            instrument(http, tm.dtraceEnabled(), tm.dtraceInputFlags());
        }
    }

    private void instrument(HttpModule http, boolean dtrace, int dtraceInputFlags) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        // Chain as in the undertow script, null slots included (the agent skips them).
        spy.add(spy.instrument("UNDERTOW_HTTP_2")
            .onEnter(spy.fetchArg("EXCH", 1),
                spy.format("URI", "${EXCH.requestURI}"),
                http.trace() ? spy.subchain(
                    http.uriQualifier(),
                    tracer.begin("http", http.traceTime()),
                    tracer.attr("http.url", "URI"),
                    tracer.formatAttrs(ctx.agentAttrs(), "http.method", "${EXCH.requestMethod}"),
                    http.headers() ? tracer.copyAttrs(http.headerCopy(headers("requestHeaders"), true)) : null,
                    dtrace ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_SERVER) : null
                ) : null)
            .onReturn(spy.put("ERR", ""))
            .onError(spy.fetchError("EX"), spy.format("ERR", "${EX}"),
                http.trace() ? spy.subchain(
                    http.uriQualifier(),
                    tracer.markError(),
                    tracer.attr("jvm.exception", "ERR")
                ) : null)
            .onSubmit(
                spy.strTime("TIME"),
                spy.format("STATUS", "${EXCH.responseCode}"),
                spy.get("USER", "EXCH", "securityContext", "authenticatedAccount", "principal", "name"),
                http.trace() ? spy.subchain(
                    http.uriQualifier(),
                    tracer.attr("http.status_code", "STATUS"),
                    tracer.filterBy("STATUS", null, http.errorCodes(), null, null),
                    tracer.attr("http.user", "USER"),
                    http.cookies() ? cookies(http, spy, tracer) : spy.put("COOKIES", ""),
                    http.headers() ? headersOut(http, spy, tracer) : null,
                    http.params() ? tracer.copyAttrs(http.paramCopy(AttrCopy.map("EXCH", "queryParameters")))
                        : spy.put("PARAMS", "")
                ) : null,
                spy.subchain(
                    spy.valSetFilter("STATUS", http.errorCodes()),
                    spy.markError(), tracer.markError()),
                http.redirQualifier(),
                http.stats() ? spy.zorkaStats(MBS, http.mbean(), "stats", "ALL", "T", null, http.statsAction()) : null,
                http.tagsChain())
            .include(spy.byMethod(0, "io.undertow.server.Connectors", "executeRootHandler", (String) null)));
    }

    /** Header names are {@code HttpString}s; they go to {@code get} as they are. */
    private static AttrCopy headers(String map) {
        return AttrCopy.named("headerNames", "get", "EXCH", map);
    }

    /** Request and response cookies of the exchange. */
    private SpyProcessor cookies(HttpModule http, Spy spy, Tracer tracer) {
        return spy.subchain(
            tracer.copyAttrs(http.cookieCopy(AttrCopy.pairs("EXCH", "requestCookies"), true)),
            tracer.copyAttrs(http.cookieCopy(AttrCopy.pairs("EXCH", "responseCookies"), false)));
    }

    /** Response headers, and {@code REDIRECT} from the first {@code Location} value. */
    private SpyProcessor headersOut(HttpModule http, Spy spy, Tracer tracer) {
        return spy.subchain(
            tracer.copyAttrs(http.headerCopy(headers("responseHeaders"), false)),
            redirect(ctx.dyn(), tracer));
    }

    private static SpyProcessor redirect(final Dyn dyn, final Tracer tracer) {
        return rec -> {
            UndertowHeaderMap hm = dyn.as(UndertowHeaderMap.class, dyn.get(rec.get("EXCH"), "responseHeaders"));
            String location = hm != null ? hm.getFirst("Location") : null;
            if (location != null) {
                tracer.newAttr("REDIRECT", location);
                rec.put("REDIRECT", location);
            }
            return rec;
        };
    }
}
