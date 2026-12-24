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
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.ejb.EjbModule;

/**
 * JBoss EJB tracing and statistics (Module {@code servers/jbossejb}): {@code JBOSS_EJB} (JBoss 4/5) and
 * {@code JBOSS_EJB3}, built from the {@link EjbModule} accessors and registered through its Probe Group
 * {@code ejb} ({@code ejb.instrument}). Has no Module Trigger: create it through {@code modules=}.
 */
public class JbossEjbModule extends AgentModule {

    public JbossEjbModule(ModuleContext ctx) {
        super(ctx);
        EjbModule ejb = ctx.require(EjbModule.class);
        TracerModule tm = ctx.require(TracerModule.class);

        jbossEjb(ejb, tm.dtraceEnabled(), tm.dtraceInputFlags());
        jbossEjb3(ejb, tm.dtraceEnabled());
    }

    private void jbossEjb(EjbModule ejb, boolean dtrace, int dtraceInputFlags) {
        Spy spy = ctx.spy();
        // Chain as in the jbossejb script, null slots included (the agent skips them).
        ejb.group().add(spy.instrument("JBOSS_EJB")
            .onEnter(
                spy.fetchArg("INV", 1),
                spy.format("METHOD", "${INV.method.name}"),
                spy.format("CLASS", "${INV.method.declaringClass.name}"),
                spy.get("ARGS", "INV", "arguments"),
                ejb.rpcBegin(dtrace, dtraceInputFlags))
            .onError(spy.fetchError("ERR"), ejb.errorChain())
            .onReturn(
                ejb.params() ? spy.fetchRetVal("RET") : spy.put("RET", ""))
            .onSubmit(
                ejb.params() ? ejb.argProcessor() : spy.put("PARAMS", ""),
                ejb.submitChain())
            .include(spy.byMethod("org.jboss.ejb.Container", "invoke")));
    }

    private void jbossEjb3(EjbModule ejb, boolean dtrace) {
        Spy spy = ctx.spy();
        // As the jbossejb script, which never set METHOD and CLASS here (Fix: formats added, as JBOSS_EJB has them);
        // the container chains of EjbModule are the same as for JBOSS_EJB, but no trace context is read from the call:
        // the Span gets one of its own.
        ejb.group().add(spy.instrument("JBOSS_EJB3")
            .onEnter(
                spy.fetchArg("MDESC", 2), spy.fetchArg("ARGS", 3),
                spy.format("METHOD", "${MDESC.name}"),
                spy.format("CLASS", "${MDESC.declaringClass.name}"),
                ejb.rpcBeginOwnContext(dtrace))
            .onError(spy.fetchError("ERR"), ejb.errorChain())
            .onReturn(
                ejb.params() ? spy.fetchRetVal("RET") : spy.put("RET", ""))
            .onSubmit(
                ejb.params() ? ejb.argProcessor() : spy.put("PARAMS", ""),
                ejb.submitChain())
            .include(spy.byMethod(0,
                "org.jboss.ejb3.proxy.impl.handler.session.SessionProxyInvocationHandlerBase", "invoke",
                "Object", "Object", "java.lang.reflect.Method")));
    }
}
