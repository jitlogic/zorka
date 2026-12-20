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
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;

/** Netflix Hystrix tracing (Module {@code libs/hystrix}): {@code HYSTRIX_COMMAND_OUT} and {@code _IN}. */
public class HystrixModule extends AgentModule {

    public HystrixModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        boolean trace = tm.traceEnabled();
        boolean dtrace = tm.dtraceEnabled();
        int dtraceFlags = tm.dtraceInputFlags();
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        spy.add(spy.instrument("HYSTRIX_COMMAND_OUT")
            .onEnter(
                spy.fetchArg("THIS", 0),
                trace ? tracer.begin(TraceTypes.BREAKER) : null,
                dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                dtrace ? spy.shelve("HYSTRIX", 120000, true, "THIS", "DTRACE") : null)
            .onError(tracer.markError())
            .onSubmit(
                trace ? tracer.formatAttrs(ctx.agentAttrs(), "breaker.system", "hystrix",
                    "breaker.group", "${THIS.commandGroup}", "breaker.name", "${THIS.commandKey}") : null)
            .include(spy.byMethod("com.netflix.hystrix.HystrixCommand", "execute")));

        spy.add(spy.instrument("HYSTRIX_COMMAND_IN")
            .onEnter(
                spy.fetchArg("THIS", 0),
                trace ? tracer.begin(TraceTypes.BREAKER) : null,
                dtrace ? spy.unshelve("HYSTRIX", true, "THIS", "DTRACE") : null,
                dtrace ? tracer.dtraceInput(dtraceFlags, Tracer.DFK_SERVER) : null)
            .onError(tracer.markError())
            .onSubmit(
                trace ? tracer.formatAttrs(ctx.agentAttrs(), "breaker.system", "hystrix",
                    "breaker.group", "${THIS.commandGroup}", "breaker.name", "${THIS.commandKey}") : null)
            .include(
                spy.byMethod(0, ctx.config().string("hystrix.command.class",
                    "com.netflix.hystrix.contrib.javanica.command.GenericCommand"), "run", null),
                spy.byMethod(0, "org.springframework.cloud.openfeign.support.FallbackCommand", "run", null),
                spy.byMethod(0, "com.netflix.hystrix.contrib.javanica.command.BatchHystrixCommand", "run", null)));
    }
}
