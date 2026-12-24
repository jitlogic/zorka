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
package com.jitlogic.zorka.instrument.spring.integration;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

/**
 * Messages that enter Spring Integration from outside, on a thread of their adapter. Outside a trace each is a Root Span
 * that continues the trace context in the message's headers; inside one (the listener Span of a messaging client, a
 * server Span) there is no Span and the handlers are children of the current one.
 *
 * <ul>
 *   <li>{@code SI_INBOUND}: {@code MessageProducerSupport.sendMessage}, only with the tracer on;</li>
 *   <li>{@code SI_INBOUND_GATEWAY}: the exchange methods of {@code MessagingGatewaySupport}, which also see a reply
 *       timeout. The gateways nested in the proxy of a gateway interface are left to {@link GatewayProbes}.</li>
 * </ul>
 */
final class InboundProbes {

    private static final String GATEWAY = "org.springframework.integration.gateway.MessagingGatewaySupport";
    private static final String PROXY_GATEWAY =
        "org.springframework.integration.gateway.GatewayProxyFactoryBean$MethodInvocationGateway";
    private static final String OBJECT = "java.lang.Object";

    private static final String MESSAGE = "MSG";
    private static final String METHOD = "METHOD";
    private static final String REPLY = "RET";
    /** Record field set once the Probe has begun its Span. */
    private static final String BEGUN = "BEGUN";

    private final Spy spy;
    private final Tracer tracer;
    private final SiObjects objects;

    InboundProbes(ModuleContext ctx, SiObjects objects) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.objects = objects;
    }

    void register(ProbeGroup group) {
        if (objects.trace()) {
            group.add(producer());
        }
        group.add(gateway());
    }

    private SpyDefinition producer() {
        return spy.instrument("SI_INBOUND")
            .include(spy.byMethod(0, "org.springframework.integration.endpoint.MessageProducerSupport",
                "sendMessage", null, "org.springframework.messaging.Message", Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(SiObjects.THIS, 0), spy.fetchArg(MESSAGE, 1), outsideTrace(),
                objects.component(), objects.headers(MESSAGE), objects.begin(Tracer.DFK_CONSUMER))
            .onError(spy.fetchError(SiObjects.ERROR), objects.errorType(), objects.failed());
    }

    private SpyDefinition gateway() {
        return spy.instrument("SI_INBOUND_GATEWAY")
            .include(
                spy.byMethod(0, GATEWAY, "send", null, OBJECT, Spy.SM_NOARGS),
                spy.byMethod(0, GATEWAY, "sendAndReceive", null, OBJECT, Spy.SM_NOARGS),
                spy.byMethod(0, GATEWAY, "sendAndReceiveMessage", null, OBJECT, Spy.SM_NOARGS))
            .onEnter(SiObjects.args(spy.fetchArg(SiObjects.THIS, 0), spy.fetchArg(MESSAGE, 1), notOfProxy(),
                spy.get(METHOD, ".CTX", "methodName"), objects.component(),
                objects.trace() ? spy.subchain(outsideTrace(), objects.headers(MESSAGE),
                    objects.begin(Tracer.DFK_CONSUMER), spy.put(BEGUN, Boolean.TRUE)) : null))
            .onReturn(spy.fetchRetVal(REPLY), replied())
            .onError(spy.fetchError(SiObjects.ERROR), objects.errorType(), gatewayFailed());
    }

    private SpyProcessor outsideTrace() {
        return rec -> tracer.inTrace() ? null : rec;
    }

    private static SpyProcessor notOfProxy() {
        return rec -> {
            Object gateway = rec.get(SiObjects.THIS);
            return gateway != null && PROXY_GATEWAY.equals(gateway.getClass().getName()) ? null : rec;
        };
    }

    /** {@code send} has no reply to wait for. */
    private SpyProcessor replied() {
        return rec -> {
            boolean waits = String.valueOf(rec.get(METHOD)).startsWith("sendAndReceive");
            return waits && rec.get(REPLY) == null ? objects.replyTimeout(rec) : rec;
        };
    }

    /** Another error inside a trace is left to the enclosing Span, which may handle it. */
    private SpyProcessor gatewayFailed() {
        SpyProcessor failed = objects.failed();
        return rec -> {
            if (SiObjects.isTimeout(rec)) {
                return objects.replyTimeout(rec);
            }
            return failed != null && rec.containsKey(BEGUN) ? failed.process(rec) : rec;
        };
    }
}
