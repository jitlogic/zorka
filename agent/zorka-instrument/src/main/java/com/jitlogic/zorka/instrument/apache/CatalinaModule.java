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
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.http.AsyncProbe;
import com.jitlogic.zorka.instrument.http.HttpModule;

import static com.jitlogic.zorka.instrument.http.HttpModule.F_EX;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_REQ;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_RESP;
import static com.jitlogic.zorka.instrument.http.HttpModule.F_STATUS;

/**
 * Tomcat / Catalina request tracing and metrics (Module {@code apache/catalina}): {@code CATALINA_HTTP} on
 * {@code StandardEngineValve.invoke}, a server begin point of the HTTP span model, registered through the Probe Group
 * {@code http.server} ({@code http.server.instrument}; the former switch {@code http.instrument.catalina} is obsolete).
 * Servlet async: the first dispatch of an async request leaves its Span detached under the connector Request, a
 * redispatch makes an {@code async} child Span, and {@code AsyncContextImpl.fireOnComplete} ends the request
 * ({@code timeout} and {@code setErrorState} are its markers; {@code setErrorState}
 * also runs the error page, bound to the request).
 */
public class CatalinaModule extends AgentModule {

    private static final String ASYNC_CONTEXT = "org.apache.catalina.core.AsyncContextImpl";
    private static final String KEY = "KEY";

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
        final DynView<CatalinaRequestView> request = ctx.dyn().view(CatalinaRequestView.class);
        // a recycled connector Request: an open key is a redispatch only while the request has its async context
        AsyncProbe redispatch = rec -> {
            CatalinaRequestView req = request.of(rec.get(F_REQ));
            return req != null && req.getAsyncContextInternal() != null;
        };
        AsyncProbe started = rec -> {
            CatalinaRequestView req = request.of(rec.get(F_REQ));
            return req != null && Boolean.TRUE.equals(req.isAsyncStarted());
        };
        // Null slots are skipped by the agent.
        http.serverGroup().add(spy.instrument("CATALINA_HTTP")
            .onEnter(spy.fetchArg(F_REQ, 1), spy.fetchArg(F_RESP, 2),
                http.serverDispatch(F_REQ, redispatch, true),
                http.servletRequest(),
                http.serverBegin(F_REQ, http.servletHeaders()))
            .onReturn(spy.format(F_STATUS, "${RESP.status}"), http.serverReturn(F_REQ, started))
            .onError(spy.fetchError(F_EX), spy.format(F_STATUS, "${RESP.status}"), http.serverReturn(F_REQ, started))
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

        // servlet async terminal event and markers (AsyncContextImpl, key: its connector Request, the field: the
        // getter answers the request the application passed to startAsync)
        SpyProcessor asyncKey = spy.get(KEY, "THIS", ".request");
        http.serverGroup().add(
            spy.instrument("CATALINA_ASYNC_END")
                .onEnter(spy.fetchArg("THIS", 0), asyncKey, spy.get(F_STATUS, KEY, "response", "status"),
                    http.serverAsyncEnd(KEY, F_STATUS, null))
                .include(spy.byMethod(0, ASYNC_CONTEXT, "fireOnComplete", (String) null)),
            spy.instrument("CATALINA_ASYNC_TIMEOUT")
                .onEnter(spy.fetchArg("THIS", 0), asyncKey,
                    http.serverAsyncTimeout(KEY))
                .include(spy.byMethod(0, ASYNC_CONTEXT, "timeout", (String) null)),
            // CoyoteAdapter calls it outside the engine valve, and it runs the error page (a forward) when no
            // listener ended the request: the thread is bound to the request meanwhile, like a redispatch without
            // an async child Span, so the error page's Servlet.service begins nothing
            spy.instrument("CATALINA_ASYNC_ERROR")
                .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg(F_EX, 1), asyncKey,
                    http.serverAsyncError(KEY, F_EX), http.serverDispatch(KEY, null, false))
                .onSubmit(http.serverEnd())
                .include(spy.byMethod(0, ASYNC_CONTEXT, "setErrorState", null, "java.lang.Throwable", "boolean"))
                .guard(HttpModule.SERVER_GUARD));
    }

    /** {@code REDIRECT} from the Location of the coyote response's {@code MimeHeaders}. */
    private static SpyProcessor redirect(final Dyn dyn, final HttpModule http) {
        final DynView<MimeHeadersView> mimeHeaders = dyn.view(MimeHeadersView.class);
        return rec -> {
            MimeHeadersView mh = mimeHeaders.of(
                dyn.get(rec.get(F_RESP), "coyoteResponse", "mimeHeaders"));
            http.location(rec, mh != null ? mh.getHeader("Location") : null);
            return rec;
        };
    }
}
