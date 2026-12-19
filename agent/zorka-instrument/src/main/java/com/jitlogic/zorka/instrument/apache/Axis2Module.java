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
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.soap.SoapModule;

/** Apache Axis2 server tracing (was {@code apache/axis2.bsh}): {@code AXIS2_SERVER_INVOKE}. */
public class Axis2Module extends AgentModule {

    public Axis2Module(ModuleContext ctx) {
        super(ctx);
        SoapModule soap = ctx.require(SoapModule.class);
        TracerModule tm = ctx.require(TracerModule.class);
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        spy.add(spy.instrument("AXIS2_SERVER_INVOKE")
            .onEnter(spy.fetchArg("CTX", 0),
                soap.trace() ? spy.subchain(
                    tracer.begin("soap", soap.traceTime()),
                    tm.dtraceEnabled() ? tracer.dtraceInput(tm.dtraceInputFlags(), Tracer.DFK_SERVER) : null
                ) : null)
            .onError(tracer.markError())
            .onSubmit(
                spy.format("METHOD", "${CTX.axisOperation.name.localPart}"),
                spy.format("SERVICE", "${CTX.axisService}"),
                soap.fetchXmlIn() ? spy.format("XML_IN", "${CTX.envelope}") : null,
                spy.format("ACTION", "${CTX.soapAction}"),
                soap.trace() ?
                    tracer.formatAttrs(ctx.agentAttrs(), "soap.url", "${SERVICE}", "soap.method", "${METHOD}",
                        "soap.xml.in", "${XML_IN}", "soap.action", "${ACTION}") : null,
                soap.stats() ? spy.subchain(
                    spy.zorkaStats("java", soap.mbean(), "stats", "SVC"),
                    spy.zorkaStats("java", soap.mbean(), "svc", "${SERVICE}.${METHOD}")
                ) : null)
            .include(
                spy.byMethod(0, "org.apache.axis2.engine.AxisEngine", "receive", null)
            ));

        ZabbixModule.tagMetadata(ctx, "AXIS");
    }
}
