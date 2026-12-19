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
import com.jitlogic.zorka.instrument.apache.CxfModule;
import com.jitlogic.zorka.instrument.ejb.EjbModule;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.jms.JmsModule;

/**
 * Oracle WebLogic tracing and statistics (Module {@code servers/wls}): {@code WLS_HTTP} on
 * {@code WebAppServletContext.execute} when {@code http.instrument.wls} is on (default yes), built from the
 * {@link HttpModule} accessors, and {@code WLS_EJB} on the session bean invokers, built from {@link EjbModule}.
 * Also requires {@code jms} and {@code apache/cxf}.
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

        if (ctx.config().bool("http.instrument.wls", true)) {
            wlsHttp(http, tm.dtraceEnabled(), tm.dtraceInputFlags());
        }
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
        // Chain as in the wls script, null slots included (the agent skips them).
        spy.add(spy.instrument("WLS_HTTP")
            .onEnter(spy.fetchArg("REQ", 1), spy.fetchArg("RESP", 2),
                spy.format("URI", "${REQ.requestURI}"),
                http.trace() ? spy.subchain(
                    http.uriQualifier(),
                    tracer.begin("http", http.traceTime()),
                    tracer.formatAttrs(ctx.agentAttrs(), "http.method", "${REQ.method}", "http.url", "${URI}"),
                    http.headers() ? http.headersProcessor(true, false) : null,
                    http.trace() && dtrace && http.headers()
                        ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_SERVER) : null
                ) : null,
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
                    headersOut && http.headers() ? http.headersProcessor(false, true) : null
                ) : null,
                spy.subchain(
                    spy.valSetFilter("STATUS", http.errorCodes()),
                    spy.markError()),
                http.stats() ? spy.zorkaStats(MBS, http.mbean(), "stats", "ALL", "T", null, http.statsAction()) : null,
                http.tagsChain())
            .include(spy.byMethod(0, "weblogic.servlet.internal.WebAppServletContext", "execute", (String) null)));
    }

    private void wlsEjb(EjbModule ejb, boolean dtrace, int dtraceInputFlags) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        // As the wls script (it ignores the ejb switch), plus the METHOD and CLASS formats it never had (Fix: as JBOSS_EJB).
        spy.add(spy.instrument("WLS_EJB")
            .onEnter(
                spy.fetchArg("IWRAP", 2), spy.fetchArg("ARGS", 3),
                spy.format("METHOD", "${IWRAP.methodDescriptor.method.name}"),
                spy.format("CLASS", "${IWRAP.methodDescriptor.method.declaringClass.name}"),
                ejb.trace() ? spy.subchain(
                    tracer.begin("ejb", ejb.traceTime()),
                    dtrace ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_COMPONENT) : null,
                    tracer.formatAttrs(ctx.agentAttrs(),
                        "ejb.method", "${IWRAP.methodDescriptor.method.name}",
                        "ejb.class", "${IWRAP.methodDescriptor.method.declaringClass.name}")
                ) : null)
            .onError(
                ejb.trace() ? tracer.flags(Tracer.SUBMIT_TRACE) : null,
                spy.fetchError("ERR"),
                spy.format("MSG", "${ERR.message}"))
            .onReturn(
                ejb.params() ? spy.fetchRetVal("RET") : spy.put("RET", ""))
            .onSubmit(
                ejb.params() ? ejb.argProcessor() : spy.put("PARAMS", ""),
                ejb.trace() ? tracer.attr("ejb.result", "RET") : null,
                ejb.stats() ? spy.zorkaStats(MBS, ejb.mbean(), "byMethod", "${CLASS}.${METHOD}") : null,
                ejb.stats() ? spy.zorkaStats(MBS, ejb.mbean(), "stats", "ALL") : null,
                ejb.tagsChain())
            .include(
                spy.byMethod(0, "weblogic.ejb.container.internal.SessionLocalMethodInvoker", "invoke", (String) null),
                spy.byMethod(0, "weblogic.ejb.container.internal.SessionRemoteMethodInvoker", "invoke",
                    (String) null)));
    }
}
