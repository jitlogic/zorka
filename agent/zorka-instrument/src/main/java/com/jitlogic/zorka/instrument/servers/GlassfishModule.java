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
import com.jitlogic.zorka.instrument.ejb.EjbModule;
import com.jitlogic.zorka.instrument.jms.JmsModule;
import com.jitlogic.zorka.instrument.libs.JerseyModule;

/**
 * Oracle GlassFish EJB tracing and statistics (Module {@code servers/glassfish}): {@code GLASSFISH_EJB} when
 * {@code ejb} is on, built from the {@link EjbModule} accessors. Also requires {@code jms}, {@code servers/grizzly}
 * (its HTTP) and {@code libs/jersey}.
 */
public class GlassfishModule extends AgentModule {

    private static final String MBS = "java";

    public GlassfishModule(ModuleContext ctx) {
        super(ctx);
        JvmModule jvm = ctx.require(JvmModule.class);
        EjbModule ejb = ctx.require(EjbModule.class);
        ctx.require(JmsModule.class);
        ctx.require(GrizzlyModule.class);
        ctx.require(JerseyModule.class);
        TracerModule tm = ctx.require(TracerModule.class);

        if (ejb.enabled()) {
            glassfishEjb(ejb, tm.dtraceEnabled(), tm.dtraceInputFlags());
        }

        ZabbixModule.tagMetadata(ctx, "GLASSFISH");

        jvm.autoregister();
    }

    private void glassfishEjb(EjbModule ejb, boolean dtrace, int dtraceInputFlags) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        // As the glassfish script, plus the METHOD and CLASS formats it never had (Fix: as JBOSS_EJB).
        spy.add(spy.instrument("GLASSFISH_EJB")
            .onEnter(
                spy.fetchArg("MDESC", 2), spy.fetchArg("ARGS", 3),
                spy.format("METHOD", "${MDESC.name}"),
                spy.format("CLASS", "${MDESC.declaringClass.name}"),
                ejb.trace() ? spy.subchain(
                    tracer.begin("ejb", ejb.traceTime()),
                    dtrace ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_COMPONENT) : null,
                    tracer.formatAttrs(ctx.agentAttrs(),
                        "ejb.method", "${MDESC.name}", "ejb.class", "${MDESC.declaringClass.name}")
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
                spy.byMethod(0, "com.sun.ejb.containers.EJBObjectInvocationHandler", "invoke", "Object", "Class",
                    "java.lang.reflect.Method"),
                spy.byMethod("com.sun.ejb.containers.EJBHomeInvocationHandler", "invoke")));
    }
}
