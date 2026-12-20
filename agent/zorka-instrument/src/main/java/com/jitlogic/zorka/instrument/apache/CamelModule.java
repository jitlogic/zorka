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
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

/** Apache Camel tracing (Module {@code apache/camel}): {@code CAMEL_PROCESSOR}. */
public class CamelModule extends AgentModule {

    public CamelModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        boolean trace = tm.traceEnabled();
        boolean dtrace = tm.dtraceEnabled();
        int dtraceFlags = tm.dtraceInputFlags();
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        spy.add(spy.instrument("CAMEL_PROCESSOR")
            .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg("EXCH", 1),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.INTEGRATION),
                    dtrace ? tracer.dtraceInput(dtraceFlags, Tracer.DFK_COMPONENT) : null,
                    tracer.formatAttrs(ctx.agentAttrs(), "code.function.name", "${THIS.class.name}.process",
                        "camel.context.name", "${EXCH.context.name}", "integration.route", "${EXCH.fromRouteId}")
                ) : null)
            .include(
                spy.byInterfaceAndMethod("org.apache.camel.Processor", "process"),
                spy.byInterfaceAndMethod("org.apache.camel.Producer", "process"),
                spy.byMethod("org.apache.camel.component.http.HttpProducer", "process"),
                spy.byMethod("org.apache.camel.component.direct.DirectProducer", "process"),
                spy.byMethod("org.apache.camel.component.direct.DirectBlockingProducer", "process"),
                spy.byMethod("org.apache.camel.component.directvm.DirectVmProducer", "process"),
                spy.byMethod("org.apache.camel.component.directvm.DirectVmBlockingProducer", "process")
            ));

        ZabbixModule.tagMetadata(ctx, "CAMEL");
    }
}
