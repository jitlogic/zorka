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
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.sql.DbClientMetric;

/**
 * UnboundID LDAP SDK tracing (Module {@code libs/unboundid}): {@code UNBOUNDID_CONNECT}, {@code _BIND}, {@code _SEARCH}.
 * Every public {@code connect} overload of {@code LDAPConnection} ends in {@code connect(String, InetAddress, int, int)}:
 * only that one is matched, so a connect is one Span and one count.
 */
public class UnboundidModule extends AgentModule {

    public UnboundidModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();
        boolean trace = cfg.bool("ldap.trace", tm.traceEnabled());
        long traceTime = cfg.longValue("ldap.trace.time", tm.minTraceTime());
        boolean dtrace = tm.dtraceEnabled();
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        CallMetric metric = DbClientMetric.declare(ctx.metrics());

        spy.add(spy.instrument("UNBOUNDID_CONNECT")
            .onEnter(spy.fetchArg("HOST", 1), spy.fetchArg("PORT", 3),
                DbClientMetric.ldapLabels(spy, "connect"),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.DB, traceTime),
                    dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "db.system.name", "ldap", "db.operation.name", "connect"),
                    tracer.attr("server.address", "HOST"),
                    tracer.attr("server.port", "PORT")
                ) : null)
            .onError(spy.fetchError("ERR"), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
            .onSubmit(DbClientMetric.callStats(spy, metric))
            .include(spy.byMethod(0, "com.unboundid.ldap.sdk.LDAPConnection", "connect", "void",
                "java.lang.String", "java.net.InetAddress", "int", "int")));

        spy.add(spy.instrument("UNBOUNDID_BIND")
            .onEnter(spy.fetchArg("REQ", 1),
                DbClientMetric.ldapLabels(spy, "bind"),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.DB, traceTime),
                    dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "ldap.bind_dn", "${REQ.bindDN}", "db.system.name", "ldap",
                        "db.operation.name", "bind")
                ) : null)
            .onError(spy.fetchError("ERR"), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
            .onSubmit(DbClientMetric.callStats(spy, metric))
            .include(spy.byMethod(0, "com.unboundid.ldap.sdk.LDAPConnection", "bind",
                "com.unboundid.ldap.sdk.BindResult", "com.unboundid.ldap.sdk.BindRequest")));

        spy.add(spy.instrument("UNBOUNDID_SEARCH")
            .onEnter(spy.fetchArg("REQ", 1),
                DbClientMetric.ldapLabels(spy, "search"),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.DB, traceTime),
                    dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "ldap.base_dn", "${REQ.baseDN}", "db.system.name", "ldap",
                        "db.operation.name", "search", "db.query.text", "${REQ.filter}")
                ) : null)
            .onError(spy.fetchError("ERR"), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
            .onSubmit(DbClientMetric.callStats(spy, metric))
            .include(spy.byMethod(0, "com.unboundid.ldap.sdk.LDAPConnection", "search",
                "com.unboundid.ldap.sdk.SearchResult", "com.unboundid.ldap.sdk.SearchRequest")));

        ZabbixModule.tagMetadata(ctx, "LDAP");
    }
}
