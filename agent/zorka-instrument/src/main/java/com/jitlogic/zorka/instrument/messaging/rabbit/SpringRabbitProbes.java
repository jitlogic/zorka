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
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.BATCH;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.BATCH_SIZE;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.CHANNEL;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.CLIENT_ID;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.CONTENT_TYPE;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.DATA;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.DELIVERY_MODE;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.DELIVERY_TAG;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.EXCH;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.HEADERS;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.MSG;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.PRIORITY;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.RKEY;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.THIS;

/**
 * The spring-rabbit Probes of {@code messaging/rabbit}:
 * <ul>
 *   <li>{@code SPRING_RABBIT_SEND}: {@code RabbitTemplate.send(String, String, Message, CorrelationData)}, where every
 *       {@code send}/{@code convertAndSend} funnels (and a broker that is down fails, before {@code doSend}), and
 *       {@code SPRING_RABBIT_DO_SEND}: {@code doSend}, reached by the request/reply paths without {@code send}
 *       (guard {@code rabbit.publish}): one {@code send} Span per message, its destination from the arguments
 *       (the template's {@code exchange}/{@code routingKey} for null); with the tracer they keep that destination
 *       in the publish holder of {@link SpringRabbitConfirmProbes} while they run. A publish that fails before
 *       {@code sendToRabbit} (no connection, a before-publish post-processor that throws) gets its trace context on
 *       the error path, so that the error Span stays in the Trace of the Span around it.</li>
 *   <li>{@code SPRING_RABBIT_TO_RABBIT}: {@code sendToRabbit}, the last Spring frame before
 *       {@code Channel.basicPublish}, no Span: on the current publish Span the message facts, {@code server.*}, and
 *       the trace context written into the message's headers after post-processors and the application's own
 *       observation wrote theirs.</li>
 *   <li>{@code SPRING_RABBIT_LISTENER}: {@code AbstractMessageListenerContainer.executeListener(Channel, Object)}
 *       (guard {@code rabbit.listener}): one {@code process} root per delivery; a single message is parented to its
 *       headers' context, a {@code List} (batch listener) links every message's.</li>
 * </ul>
 */
final class SpringRabbitProbes {

    static final String GUARD_LISTENER = "rabbit.listener";

    private static final String HEADER_PREFIX = "messaging.rabbitmq.message.header.";

    private static final String TEMPLATE = "org.springframework.amqp.rabbit.core.RabbitTemplate";
    private static final String CONTAINER = "org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer";
    private static final String MESSAGE = "org.springframework.amqp.core.Message";
    private static final String CORRELATION = "org.springframework.amqp.rabbit.connection.CorrelationData";
    private static final String CHANNEL_TYPE = "com.rabbitmq.client.Channel";

    private SpringRabbitProbes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group, MessagingMetrics mm, RabbitModule.Chains c) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        Dyn dyn = ctx.dyn();

        group.add(
            publish(c, mm, dyn, "SPRING_RABBIT_SEND", 1, 2, 3,
                spy.byMethod(Spy.AC_PUBLIC, TEMPLATE, "send", "void", "String", "String", MESSAGE, CORRELATION)),
            publish(c, mm, dyn, "SPRING_RABBIT_DO_SEND", 2, 3, 4,
                spy.byMethod(Spy.AC_PUBLIC, TEMPLATE, "doSend", "void", CHANNEL_TYPE, "String", "String", MESSAGE,
                    "boolean", CORRELATION)),

            spy.instrument("SPRING_RABBIT_TO_RABBIT")
                .include(spy.byMethod(Spy.AC_PROTECTED, TEMPLATE, "sendToRabbit", "void", CHANNEL_TYPE, "String",
                    "String", "boolean", MESSAGE))
                .onEnter(spy.fetchArg(CHANNEL, 1), spy.fetchArg(MSG, 5),
                    c.traced(tracer.ifInTrace(),
                        RabbitFacts.springMessage(dyn, false), RabbitFacts.server(dyn),
                        c.messageAttrs(), c.serverAttrs(),
                        tracer.attr("messaging.client.id", CLIENT_ID),
                        tracer.attr("messaging.rabbitmq.message.delivery_mode", DELIVERY_MODE),
                        tracer.attr("messaging.rabbitmq.message.content_type", CONTENT_TYPE),
                        tracer.attr("messaging.rabbitmq.message.priority", PRIORITY),
                        c.dtrace ? tracer.injectContext(Tracer.DFK_PRODUCER, MSG, c.carrier) : null)),

            spy.instrument("SPRING_RABBIT_LISTENER")
                .include(spy.byMethod(Spy.AC_PROTECTED, CONTAINER, "executeListener", "void", CHANNEL_TYPE,
                    "java.lang.Object"))
                .guard(GUARD_LISTENER)
                .onEnter(spy.fetchArg(CHANNEL, 1), spy.fetchArg(DATA, 2), c.labels("process"),
                    RabbitFacts.listenerData(), RabbitFacts.springMessage(dyn, true),
                    RabbitDestinations.into(RabbitDestinations.Kind.LISTENER),
                    c.traced(c.begin("process", false), c.destinationAttrs(),
                        c.chain(batch(false), c.parentFrom(MSG), c.messageAttrs(),
                            tracer.attr("messaging.rabbitmq.message.delivery_tag", DELIVERY_TAG),
                            tracer.attr("messaging.rabbitmq.message.content_type", CONTENT_TYPE),
                            tracer.attr("messaging.rabbitmq.message.priority", PRIORITY),
                            tracer.procAttr(Tracer.PA_MAP_OF_ANY, HEADER_PREFIX, HEADERS)),
                        c.chain(batch(true), c.dtrace ? tracer.linkFrom(BATCH, c.carrier) : null,
                            tracer.attr("messaging.batch.message_count", BATCH_SIZE)),
                        RabbitFacts.server(dyn), c.serverAttrs(),
                        tracer.attr("messaging.client.id", CLIENT_ID)))
                .onError(c.error())
                .onSubmit(mm.processStats(spy, "T"), RabbitFacts.countConsumed(mm)));
    }

    /** A publish Probe of {@code RabbitTemplate}: arguments of exchange, routing key and message. */
    private static SpyDefinition publish(RabbitModule.Chains c, MessagingMetrics mm, Dyn dyn, String name,
                                         int exchArg, int rkeyArg, int msgArg, SpyMatcher matcher) {
        Spy spy = c.spy;
        return spy.instrument(name)
            .include(matcher)
            .guard(RabbitModule.GUARD_PUBLISH)
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(EXCH, exchArg), spy.fetchArg(RKEY, rkeyArg),
                spy.fetchArg(MSG, msgArg), c.labels("send"), RabbitFacts.templateDefaults(dyn),
                RabbitDestinations.into(RabbitDestinations.Kind.PUBLISH),
                c.traced(c.begin("send", true), c.destinationAttrs(), SpringRabbitConfirmProbes.hold()))
            .onReturn(c.traced(SpringRabbitConfirmProbes.release(), headerAttrs(c, dyn)))
            // a context only when sendToRabbit was not reached and so gave none: not at begin, where it would be
            // that Span's own, and injectContext writes no header for a dropped own context (b3: 0)
            .onError(c.error(SpringRabbitConfirmProbes.release(),
                c.dtrace ? c.tracer.injectContext(Tracer.DFK_PRODUCER, null, null) : null,
                headerAttrs(c, dyn)))
            .onSubmit(mm.operationStats(spy, "T"), mm.countSent(spy));
    }

    /**
     * The message's headers as written by {@code sendToRabbit} (the context included) as attributes of the publish
     * Span: run on return of the Span's own method, whose record is the current one then ({@code procAttr} writes
     * the current method's record, which a fast {@code sendToRabbit} call would not keep).
     */
    private static SpyProcessor headerAttrs(RabbitModule.Chains c, Dyn dyn) {
        return c.spy.subchain(RabbitFacts.springHeaders(dyn),
            c.tracer.procAttr(Tracer.PA_MAP_OF_ANY, HEADER_PREFIX, HEADERS));
    }

    /** Passes the records of a batch delivery (a {@code List}) or, with {@code false}, of a single message. */
    private static SpyProcessor batch(final boolean batch) {
        return rec -> (rec.get(BATCH) != null) == batch ? rec : null;
    }
}
