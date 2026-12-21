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
package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.BODY;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.CHANNEL;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.DELIVERY_TAG;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.ENV;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.EXCH;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.PROPS;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.RKEY;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.THIS;

/**
 * The amqp-client Probes of {@code messaging/rabbit}:
 * <ul>
 *   <li>{@code RABBIT_CLIENT_PUBLISH}: {@code ChannelN.basicPublish} with {@code byte[]} body and, in 5.37+, the
 *       7-argument {@code ByteBuffer}/{@code WriteListener} form; every overload, {@code AutorecoveringChannel},
 *       Spring's channel proxies and {@code PublisherCallbackChannelImpl} funnel here (guard
 *       {@code rabbit.publish}: inside a {@code RabbitTemplate} publish it adds nothing). One {@code send} Span; the
 *       trace context is not written (the {@code BasicProperties} are immutable and their headers map may be shared
 *       by the application), an application's own context becomes a link.</li>
 *   <li>{@code RABBIT_CLIENT_CONSUMER}: {@code Consumer.handleDelivery} of any implementation (guard
 *       {@code rabbit.consumer}): one {@code process} root per delivery, parented to the message's headers. Spring's
 *       internal consumers (traced at {@code executeListener}), the enqueue-only RPC consumers and the client's
 *       Micrometer wrapper are dropped by class name first; the client's {@code DeliverCallback} adapters stay
 *       traced.</li>
 * </ul>
 */
final class RabbitClientProbes {

    static final String GUARD_CONSUMER = "rabbit.consumer";

    private static final String CHANNEL_N = "com.rabbitmq.client.impl.ChannelN";
    private static final String CONSUMER = "com.rabbitmq.client.Consumer";
    private static final String PROPERTIES = "com.rabbitmq.client.AMQP$BasicProperties";
    private static final String ENVELOPE = "com.rabbitmq.client.Envelope";

    private RabbitClientProbes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group, MessagingMetrics mm, RabbitModule.Chains c) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        Dyn dyn = ctx.dyn();

        group.add(
            spy.instrument("RABBIT_CLIENT_PUBLISH")
                .include(spy.byMethod(Spy.AC_PUBLIC, CHANNEL_N, "basicPublish", "void", "String", "String",
                        "boolean", "boolean", PROPERTIES, "byte[]"),
                    spy.byMethod(Spy.AC_PUBLIC, CHANNEL_N, "basicPublish", "void", "String", "String",
                        "boolean", "boolean", PROPERTIES, "java.nio.ByteBuffer", "com.rabbitmq.client.WriteListener"))
                .guard(RabbitModule.GUARD_PUBLISH)
                .onEnter(spy.fetchArg(CHANNEL, 0), spy.fetchArg(EXCH, 1), spy.fetchArg(RKEY, 2),
                    spy.fetchArg(PROPS, 5), spy.fetchArg(BODY, 6), c.labels("send"),
                    RabbitDestinations.into(RabbitDestinations.Kind.PUBLISH),
                    c.traced(c.begin("send", true), c.destinationAttrs(),
                        RabbitFacts.clientMessage(dyn), c.messageAttrs(),
                        RabbitFacts.server(dyn), c.serverAttrs(),
                        // the Span's context and span.kind only: nothing is written into the properties, an
                        // application context in their headers becomes a link
                        c.dtrace ? tracer.injectContext(Tracer.DFK_PRODUCER, null, c.carrier) : null,
                        c.dtrace ? tracer.linkFrom(PROPS, c.carrier) : null))
                .onError(c.error())
                .onSubmit(mm.operationStats(spy, "T"), mm.countSent(spy)),

            spy.instrument("RABBIT_CLIENT_CONSUMER")
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, CONSUMER, "handleDelivery", "void", "String",
                    ENVELOPE, PROPERTIES, "byte[]"))
                .guard(GUARD_CONSUMER)
                .onEnter(spy.fetchArg(THIS, 0), RabbitFacts.consumerFilter(),
                    spy.fetchArg(ENV, 2), spy.fetchArg(PROPS, 3), spy.fetchArg(BODY, 4), c.labels("process"),
                    RabbitFacts.envelope(dyn), RabbitFacts.clientMessage(dyn),
                    RabbitDestinations.into(RabbitDestinations.Kind.CONSUMER),
                    c.traced(c.begin("process", false), c.parentFrom(PROPS), c.destinationAttrs(),
                        c.messageAttrs(), tracer.attr("messaging.rabbitmq.message.delivery_tag", DELIVERY_TAG),
                        RabbitFacts.consumerChannel(dyn), RabbitFacts.server(dyn), c.serverAttrs()))
                .onError(c.error())
                .onSubmit(mm.processStats(spy, "T"), RabbitFacts.countConsumed(mm)));
    }
}
