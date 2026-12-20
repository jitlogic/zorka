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
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

import static com.jitlogic.zorka.instrument.http.HttpModule.F_EX;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_REQ;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_RESP;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_STATUS;

/**
 * Tomcat / Catalina request tracing and metrics (Module {@code apache/catalina}): {@code CATALINA_HTTP} on
 * {@code StandardEngineValve.invoke}, a server begin point of the HTTP span model, registered through the Probe Group
 * {@code http.server} ({@code http.server.instrument}; the former switch {@code http.instrument.catalina} is obsolete).
 */
public class CatalinaModule extends AgentModule {

    public CatalinaModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);

        ctx.config().obsolete("http.instrument.catalina", "use http.server.instrument");
        instrument(http);

        ZabbixModule.tagMetadata(ctx, "CATALINA");
    }

    private void instrument(HttpModule http) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        // Null slots are skipped by the agent.
        http.serverGroup().add(spy.instrument("CATALINA_HTTP")
            .onEnter(spy.fetchArg(F_REQ, 1), spy.fetchArg(F_RESP, 2),
                http.servletRequest(),
                http.serverBegin(F_REQ, http.servletHeaders()))
            .onReturn(spy.format(F_STATUS, "${RESP.status}"))
            .onError(spy.fetchError(F_EX), spy.format(F_STATUS, "${RESP.status}"))
            .onSubmit(
                http.serverEnd(),
                spy.get("USER", F_REQ, "remoteUser"),
                http.trace() ? spy.subchain(
                    tracer.attr("enduser.id", "USER"),
                    http.cookies() ? http.cookiesProcessor(true, true) : null,
                    http.headers() ? http.headersProcessor(true, false) : null,
                    http.headers() ? tracer.copyAttrs(http.headerCopy(
                        AttrCopy.named("names", "values", F_RESP, "coyoteResponse", "mimeHeaders"), false)) : null,
                    http.params() ? http.paramProcessor() : null
                ) : null,
                http.redirQualifier() != null ? redirect(ctx.dyn(), http) : null,
                http.redirQualifier(),
                http.tagsChain())
            .include(spy.byMethod("org.apache.catalina.core.StandardEngineValve", "invoke"))
            .guard(HttpModule.SERVER_GUARD));
    }

    /** {@code REDIRECT} from the Location of the coyote response's {@code MimeHeaders}. */
    private static SpyProcessor redirect(final Dyn dyn, final HttpModule http) {
        return rec -> {
            MimeHeadersView mh = dyn.as(MimeHeadersView.class,
                dyn.get(rec.get(F_RESP), "coyoteResponse", "mimeHeaders"));
            http.location(rec, mh != null ? mh.getHeader("Location") : null);
            return rec;
        };
    }
}
