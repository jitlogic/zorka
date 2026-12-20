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
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.soap.SoapModule;

/**
 * Apache Axis2 server tracing (Module {@code apache/axis2}): {@code AXIS2_SERVER_INVOKE}, registered through the Probe
 * Group {@code soap} ({@code soap.instrument}), which also declares its metric {@code soap.server.request.duration}.
 */
public class Axis2Module extends AgentModule {

    public Axis2Module(ModuleContext ctx) {
        super(ctx);
        SoapModule soap = ctx.require(SoapModule.class);
        TracerModule tm = ctx.require(TracerModule.class);
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        CallMetric duration = soap.stats() ? soap.group().metrics().call("soap.server.request.duration", "s",
            "soap.server", "rpc.service", "rpc.method") : null;

        soap.group().add(spy.instrument("AXIS2_SERVER_INVOKE")
            .onEnter(spy.fetchArg("CTX", 0),
                soap.trace() ? spy.subchain(
                    tracer.begin(TraceTypes.HTTP, soap.traceTime()),
                    tracer.formatAttr("span.kind", "SERVER"),
                    tm.dtraceEnabled() ? tracer.dtraceInput(tm.dtraceInputFlags(), Tracer.DFK_SERVER) : null
                ) : null)
            .onError(spy.fetchError("EX"), spy.format(Spy.ERROR_TYPE, "${EX.class.name}"), tracer.markError())
            .onSubmit(
                spy.format("METHOD", "${CTX.axisOperation.name.localPart}"),
                spy.format("SERVICE", "${CTX.axisService}"),
                soap.fetchXmlIn() ? spy.format("XML_IN", "${CTX.envelope}") : null,
                spy.format("ACTION", "${CTX.soapAction}"),
                soap.trace() ? soap.fetchXmlIn()
                    ? tracer.formatAttrs(ctx.agentAttrs(), "rpc.service", "${SERVICE}", "rpc.method", "${METHOD}",
                        "soap.request.envelope", "${XML_IN}", "soap.action", "${ACTION}")
                    : tracer.formatAttrs(ctx.agentAttrs(), "rpc.service", "${SERVICE}", "rpc.method", "${METHOD}",
                        "soap.action", "${ACTION}") : null,
                soap.stats() ? spy.callStats(duration, "T", "SERVICE", "METHOD") : null)
            .include(
                spy.byMethod(0, "org.apache.axis2.engine.AxisEngine", "receive", null)
            ));

        ZabbixModule.tagMetadata(ctx, "AXIS");
    }
}
