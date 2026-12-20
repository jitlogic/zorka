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
import com.jitlogic.zorka.instrument.agent.JvmModule;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.apache.CxfModule;
import com.jitlogic.zorka.instrument.ejb.EjbModule;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.jms.JmsModule;

/**
 * Oracle WebLogic tracing and statistics (Module {@code servers/wls}): {@code WLS_HTTP} on
 * {@code WebAppServletContext.execute}, built from the {@link HttpModule} accessors and registered through the Probe
 * Group {@code http.server} ({@code http.server.instrument}; the former switch {@code http.instrument.wls} is
 * obsolete and ignored), and {@code WLS_EJB} on the session bean invokers, built from {@link EjbModule} and
 * registered through its Probe Group {@code ejb}. Also requires {@code jms} and {@code apache/cxf}.
 */
public class WlsModule extends AgentModule {

    private static final String MBS = "java";

    public WlsModule(ModuleContext ctx) {
        super(ctx);
        EjbModule ejb = ctx.require(EjbModule.class);
        JvmModule jvm = ctx.require(JvmModule.class);
        HttpModule http = ctx.require(HttpModule.class);
        ctx.require(JmsModule.class);
        ctx.require(CxfModule.class);
        TracerModule tm = ctx.require(TracerModule.class);

        ctx.config().obsolete("http.instrument.wls", "use http.server.instrument");
        wlsHttp(http, tm.dtraceEnabled(), tm.dtraceInputFlags());
        wlsEjb(ejb, tm.dtraceEnabled(), tm.dtraceInputFlags());

        ZabbixModule.tagMetadata(ctx, "WEBLOGIC");

        if (ctx.config().bool("wls.mbs.autoregister", true)) {
            jvm.autoregister();
        }
    }

    private void wlsHttp(HttpModule http, boolean dtrace, int dtraceInputFlags) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        boolean headersOut = ctx.config().bool("wls.headers.out", true);
        // Null slots are skipped by the agent; as before, a status error does not mark the trace.
        ctx.group("http.server").add(spy.instrument("WLS_HTTP")
            .onEnter(spy.fetchArg("REQ", 1), spy.fetchArg("RESP", 2),
                spy.format("URI", "${REQ.requestURI}"),
                http.trace() ? spy.subchain(
                    http.uriQualifier(),
                    tracer.begin(TraceTypes.HTTP, http.traceTime()),
                    http.serverKind(),
                    tracer.formatAttrs(ctx.agentAttrs(), "url.path", "${URI}"),
                    http.headers() ? http.headersProcessor(true, false) : null,
                    http.trace() && dtrace && http.headers()
                        ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_SERVER) : null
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
                    http.params() ? http.paramProcessor() : null,
                    http.cookies() ? http.cookiesProcessor(true, false) : null,
                    headersOut && http.headers() ? http.headersProcessor(false, true) : null
                ) : null,
                http.statusError(false),
                http.serverStats(),
                http.tagsChain())
            .include(spy.byMethod(0, "weblogic.servlet.internal.WebAppServletContext", "execute", (String) null)));
    }

    private void wlsEjb(EjbModule ejb, boolean dtrace, int dtraceInputFlags) {
        Spy spy = ctx.spy();
        // As the wls script (which ignored the ejb switch; it follows the group now), plus the METHOD and CLASS formats it never had (Fix: as JBOSS_EJB).
        ejb.group().add(spy.instrument("WLS_EJB")
            .onEnter(
                spy.fetchArg("IWRAP", 2), spy.fetchArg("ARGS", 3),
                spy.format("METHOD", "${IWRAP.methodDescriptor.method.name}"),
                spy.format("CLASS", "${IWRAP.methodDescriptor.method.declaringClass.name}"),
                ejb.rpcBegin(dtrace, dtraceInputFlags))
            .onError(spy.fetchError("ERR"), ejb.errorChain())
            .onReturn(
                ejb.params() ? spy.fetchRetVal("RET") : spy.put("RET", ""))
            .onSubmit(
                ejb.params() ? ejb.argProcessor() : spy.put("PARAMS", ""),
                ejb.submitChain())
            .include(
                spy.byMethod(0, "weblogic.ejb.container.internal.SessionLocalMethodInvoker", "invoke", (String) null),
                spy.byMethod(0, "weblogic.ejb.container.internal.SessionRemoteMethodInvoker", "invoke",
                    (String) null)));
    }
}
