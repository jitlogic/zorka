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
package com.jitlogic.zorka.instrument.ldap;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.sql.DbClientMetric;

import java.text.MessageFormat;

/** JNDI LDAP tracing (Module {@code ldap}): {@code LDAP_SEARCH} and {@code LDAP_SEARCH_ATTRS}. */
public class LdapModule extends AgentModule {

    public LdapModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();
        boolean trace = cfg.bool("ldap.trace", tm.traceEnabled());
        long traceTime = cfg.longValue("ldap.trace.time", tm.minTraceTime());
        boolean dtrace = tm.dtraceEnabled();
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        CallMetric metric = DbClientMetric.declare(ctx.metrics());

        ZabbixModule.tagMetadata(ctx, "LDAP");

        spy.add(spy.instrument("LDAP_SEARCH")
            .onEnter(spy.fetchArg("NAME", 1), spy.fetchArg("FILTER", 2),
                DbClientMetric.ldapLabels(spy, "search"),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.DB, traceTime),
                    dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "db.system.name", "ldap", "db.operation.name", "search",
                        "ldap.base_dn", "${NAME}", "db.query.text", "${FILTER}")
                ) : null)
            .onError(spy.fetchError("ERR"), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"),
                trace ? tracer.flags(Tracer.SUBMIT_TRACE) : null)
            .onSubmit(DbClientMetric.callStats(spy, metric))
            .include(
                spy.byMethod(0, "javax.naming.directory.InitialDirContext", "search", null,
                    "javax.naming.Name"),
                spy.byMethod(0, "javax.naming.directory.InitialDirContext", "search", null,
                    "String", "javax.naming.directory.Attributes"),
                spy.byMethod(0, "javax.naming.directory.InitialDirContext", "search", null,
                    "String", "String", "javax.naming.directory.SearchControls")
            ));

        spy.add(spy.instrument("LDAP_SEARCH_ATTRS")
            .onEnter(spy.fetchArg("NAME", 1), spy.fetchArg("FILTER", 2), spy.fetchArg("ARGS", 3),
                DbClientMetric.ldapLabels(spy, "search"),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.DB, traceTime),
                    dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "db.system.name", "ldap", "db.operation.name", "search",
                        "ldap.base_dn", "${NAME}"),
                    argsFormatter(tracer)
                ) : null)
            .onError(spy.fetchError("ERR"), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
            .onSubmit(DbClientMetric.callStats(spy, metric))
            .include(
                spy.byMethod(0, "javax.naming.directory.InitialDirContext", "search", null,
                    "String", "String", "Object[]", "javax.naming.directory.SearchControls")
            ));
    }

    private static String text(Object obj) {
        try {
            return String.valueOf(obj);
        } catch (RuntimeException e) {
            return "<" + obj.getClass().getName() + ">";
        }
    }

    /**
     * Formats the search filter with its arguments ({@link MessageFormat}) into the {@code db.query.text} attribute;
     * when that fails, records {@code <err> '<filter>' [arg, arg, ]} there instead.
     */
    static SpyProcessor argsFormatter(final Tracer tracer) {
        return rec -> {
            try {
                tracer.newAttr("db.query.text", MessageFormat.format((String) rec.get("FILTER"), (Object[]) rec.get("ARGS")));
            } catch (Exception e) {
                StringBuilder sb = new StringBuilder();
                sb.append("<err> '").append(text(rec.get("FILTER"))).append("' [");
                Object args = rec.get("ARGS");
                if (args instanceof Object[]) {
                    for (Object arg : (Object[]) args) {
                        sb.append(text(arg)).append(", ");
                    }
                }
                sb.append("]");
                tracer.newAttr("db.query.text", sb.toString());
            }
            return rec;
        };
    }
}
