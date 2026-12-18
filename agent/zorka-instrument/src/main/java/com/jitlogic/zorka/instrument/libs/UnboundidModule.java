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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

/** UnboundID LDAP SDK tracing (was {@code libs/unboundid.bsh}): {@code UNBOUNDID_CONNECT}, {@code _BIND}, {@code _SEARCH}. */
public class UnboundidModule extends AgentModule {

    public UnboundidModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();
        boolean trace = cfg.bool("ldap.trace", tm.traceEnabled());
        long traceTime = cfg.longValue("ldap.trace.time", tm.minTraceTime());
        String mbean = "zorka:type=ZorkaStats,name=Ldap";
        boolean dtrace = tm.dtraceEnabled();
        int dtraceFlags = tm.dtraceInputFlags();
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        spy.add(spy.instrument("UNBOUNDID_CONNECT")
            .onEnter(spy.fetchArg("HOST", 1), spy.fetchArg("PORT", 2),
                trace ? spy.subchain(
                    tracer.begin("db", traceTime),
                    dtrace ? tracer.dtraceOutput(dtraceFlags, Tracer.DFK_CLIENT) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "peer.port", "${PORT}", "peer.host", "${HOST}",
                        "db.type", "ldap")
                ) : null)
            .onSubmit(spy.zorkaStats("java", mbean, "stats", "CONNECT"), spy.zorkaStats("java", mbean, "stats", "ALL"))
            .include(spy.byMethod("com.unboundid.ldap.sdk.LDAPConnection", "connect")));

        spy.add(spy.instrument("UNBOUNDID_BIND")
            .onEnter(spy.fetchArg("REQ", 1),
                trace ? spy.subchain(
                    tracer.begin("db", traceTime),
                    dtrace ? tracer.dtraceOutput(dtraceFlags, Tracer.DFK_CLIENT) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "db.user", "${REQ.bindDN}", "db.type", "ldap")
                ) : null)
            .onSubmit(spy.zorkaStats("java", mbean, "stats", "BIND"), spy.zorkaStats("java", mbean, "stats", "ALL"))
            .include(spy.byMethod(0, "com.unboundid.ldap.sdk.LDAPConnection", "bind",
                "com.unboundid.ldap.sdk.BindResult", "com.unboundid.ldap.sdk.BindRequest")));

        spy.add(spy.instrument("UNBOUNDID_SEARCH")
            .onEnter(spy.fetchArg("REQ", 1),
                trace ? spy.subchain(
                    tracer.begin("db", traceTime),
                    dtrace ? tracer.dtraceOutput(dtraceFlags, Tracer.DFK_CLIENT) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "ldap.base_dn", "${REQ.baseDN}", "db.type", "ldap",
                        "db.statement", "${REQ.filter}")
                ) : null)
            .onSubmit(spy.zorkaStats("java", mbean, "stats", "SEARCH"), spy.zorkaStats("java", mbean, "stats", "ALL"))
            .include(spy.byMethod(0, "com.unboundid.ldap.sdk.LDAPConnection", "search",
                "com.unboundid.ldap.sdk.SearchResult", "com.unboundid.ldap.sdk.SearchRequest")));

        ZabbixModule.tagMetadata(ctx, "LDAP");
    }
}
