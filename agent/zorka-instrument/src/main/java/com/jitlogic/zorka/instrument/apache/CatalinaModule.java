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

package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

/**
 * Tomcat / Catalina request tracing and statistics (Module {@code apache/catalina}): {@code CATALINA_HTTP} on
 * {@code StandardEngineValve.invoke} when {@code http.instrument.catalina} is on (default yes), built from the
 * {@link HttpModule} accessors.
 */
public class CatalinaModule extends AgentModule {

    public CatalinaModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);
        TracerModule tm = ctx.require(TracerModule.class);

        if (ctx.config().bool("http.instrument.catalina", true)) {
            instrument(http, tm.dtraceEnabled(), tm.dtraceInputFlags());
        }

        ZabbixModule.tagMetadata(ctx, "CATALINA");
    }

    private void instrument(HttpModule http, boolean dtrace, int dtraceInputFlags) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        // Null slots are skipped by the agent.
        spy.add(spy.instrument("CATALINA_HTTP")
            .onEnter(spy.fetchArg("REQ", 1), spy.fetchArg("RESP", 2),
                spy.format("URI", "${REQ.request.requestURI}"),
                http.trace() ? spy.subchain(
                    http.uriQualifier(),
                    tracer.begin(TraceTypes.HTTP, http.traceTime()),
                    http.serverKind(),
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
                    tracer.formatAttrs(ctx.agentAttrs(), "url.path", "${URI}"),
                    tracer.attr("http.request.method", "METHOD"),
                    tracer.attr("http.response.status_code", "STATUS"),
                    tracer.attr("enduser.id", "USER"),
                    tracer.filterBy("STATUS", null, http.errorCodes(), null, null),
                    http.cookies() ? http.cookiesProcessor(true, true) : spy.put("COOKIES", ""),
                    http.headers() ? headersOut(http, spy, tracer) : null,
                    http.params() ? http.paramProcessor() : spy.put("PARAMS", "")
                ) : null,
                http.statusError(true),
                http.redirQualifier(),
                http.serverStats(),
                http.tagsChain())
            .include(spy.byMethod("org.apache.catalina.core.StandardEngineValve", "invoke")));
    }

    /** Response headers from the coyote response's {@code MimeHeaders}, and {@code REDIRECT} from its Location. */
    private SpyProcessor headersOut(HttpModule http, Spy spy, Tracer tracer) {
        return spy.subchain(
            tracer.copyAttrs(http.headerCopy(
                AttrCopy.named("names", "values", "RESP", "coyoteResponse", "mimeHeaders"), false)),
            redirect(ctx.dyn(), http));
    }

    private static SpyProcessor redirect(final Dyn dyn, final HttpModule http) {
        return rec -> {
            MimeHeadersView mh = dyn.as(MimeHeadersView.class,
                dyn.get(rec.get("RESP"), "coyoteResponse", "mimeHeaders"));
            http.location(rec, mh != null ? mh.getHeader("Location") : null);
            return rec;
        };
    }
}
