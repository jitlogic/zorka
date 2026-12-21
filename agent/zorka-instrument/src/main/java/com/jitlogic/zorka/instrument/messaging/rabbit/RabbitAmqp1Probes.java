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
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.messaging.MessagingDestinations;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.CTX;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.DEST_ANON;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.DEST_NAME;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.DEST_TEMP;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.MSG;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.MSG_ID;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.RKEY_ATTR;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.THIS;

/**
 * The RabbitMQ AMQP 1.0 Java client Probes of {@code messaging/rabbit} (amqp-client 0.8.0 and 1.7.0, under
 * spring-rabbitmq-client 4.0+ or alone):
 * <ul>
 *   <li>{@code RABBIT_AMQP1_PUBLISH}: {@code Publisher.publish(Message, Callback)} (guard
 *       {@code rabbit.amqp1.publish}): a {@code send} Async Span keyed by the message, with every attribute and its
 *       context written into the message's application properties before the client encodes it; a {@code publish}
 *       that throws ends it with the exception.</li>
 *   <li>{@code RABBIT_AMQP1_OUTCOME}: the private constructor of {@code AmqpPublisher$DefaultContext}, which the
 *       client's settlement lambda runs on its executor for every outcome, with the message {@code publish} got:
 *       ends the Async Span (error unless {@code ACCEPTED}), then its duration and the sent message.</li>
 *   <li>{@code RABBIT_AMQP1_HANDLER}: {@code Consumer.MessageHandler.handle} of every named handler class,
 *       spring-rabbitmq-client's {@code ConsumerMessageHandler} included (guard {@code rabbit.amqp1.consumer}): a
 *       {@code process} root per delivery, parented to the message's application properties.</li>
 *   <li>{@code RABBIT_AMQP1_SETTLE}: the private {@code AmqpConsumer$DeliveryContext.settle}, only inside a trace
 *       and only for the first settle of a delivery: {@code messaging.amqp.disposition} on the current Span; a
 *       {@code discarded} or {@code requeued} delivery marks it as error with the disposition as
 *       {@code error.type} (Spring's container catches a failing listener's exception and settles instead).</li>
 * </ul>
 * Publish, outcome and settle need the tracer; without it only the handler Probe is registered (process metrics).
 * The application's callback, Spring's future and the message are never wrapped or replaced.
 */
final class RabbitAmqp1Probes {

    static final String GUARD_PUBLISH = "rabbit.amqp1.publish";
    static final String GUARD_CONSUMER = "rabbit.amqp1.consumer";

    static final String MESSAGE = Amqp1Carrier.MESSAGE;
    static final String PUBLISHER = RabbitFacts.AMQP1_PUBLISHER;
    static final String CALLBACK = "com.rabbitmq.client.amqp.Publisher$Callback";
    static final String STATUS_TYPE = "com.rabbitmq.client.amqp.Publisher$Status";
    static final String DEFAULT_CONTEXT = "com.rabbitmq.client.amqp.impl.AmqpPublisher$DefaultContext";
    static final String HANDLER = "com.rabbitmq.client.amqp.Consumer$MessageHandler";
    static final String CONTEXT = "com.rabbitmq.client.amqp.Consumer$Context";
    static final String DELIVERY_CONTEXT = "com.rabbitmq.client.amqp.impl.AmqpConsumer$DeliveryContext";
    static final String DELIVERY_STATE = "com.rabbitmq.qpid.protonj2.client.DeliveryState";
    static final String CONSUME_DISPOSITION = "com.rabbitmq.client.amqp.metrics.MetricsCollector$ConsumeDisposition";
    /** The cause the client gives a broker's {@code Rejected} outcome. */
    static final String REJECTED_EXCEPTION = "com.rabbitmq.client.amqp.AmqpException$AmqpMessageRejectedException";

    static final String ATTR_DISPOSITION = "messaging.amqp.disposition";
    static final String VERSION = "1.0";

    /** Record fields. */
    static final String ERR = "ERR";
    static final String STATUS = "STATUS";
    static final String CAUSE = "CAUSE";
    static final String DISP = "DISP";
    static final String DISPOSITION = "DISPOSITION";
    static final String PROTOCOL = "PROTOCOL";
    static final String PROTOCOL_VERSION = "PROTOCOL_VERSION";

    private RabbitAmqp1Probes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group, MessagingMetrics mm, RabbitModule.Chains c) {
        Amqp1Carrier carrier = new Amqp1Carrier(ctx.dyn());
        group.add(handler(ctx, mm, c, carrier));
        if (c.trace) {
            SpyProcessor end = end(ctx, mm);
            group.add(publish(ctx, c, carrier, end), outcome(ctx, end), settle(ctx));
        }
    }

    private static SpyDefinition publish(ModuleContext ctx, RabbitModule.Chains c, Amqp1Carrier carrier,
                                         SpyProcessor end) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.instrument("RABBIT_AMQP1_PUBLISH")
            .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, PUBLISHER, "publish", "void", MESSAGE, CALLBACK,
                Spy.SM_NOARGS))
            .guard(GUARD_PUBLISH)
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(MSG, 1), c.labels("send"),
                RabbitFacts.amqp1Publish(ctx.dyn()),
                RabbitDestinations.into(RabbitDestinations.Kind.AMQP1_PUBLISH),
                spy.put(PROTOCOL, "amqp"), spy.put(PROTOCOL_VERSION, VERSION),
                tracer.asyncBegin(TraceTypes.MESSAGING, MSG),
                tracer.asyncAttr(MSG, "messaging.system", MessagingMetrics.SYSTEM),
                tracer.asyncAttr(MSG, "messaging.operation.type", MessagingMetrics.OPERATION),
                tracer.asyncAttr(MSG, "messaging.operation.name", MessagingMetrics.OPERATION),
                tracer.asyncAttr(MSG, "network.protocol.name", PROTOCOL),
                tracer.asyncAttr(MSG, "network.protocol.version", PROTOCOL_VERSION),
                tracer.asyncAttr(MSG, "messaging.destination.name", DEST_NAME),
                tracer.asyncAttr(MSG, "messaging.rabbitmq.destination.routing_key", RKEY_ATTR),
                tracer.asyncAttr(MSG, "messaging.destination.temporary", DEST_TEMP),
                tracer.asyncAttr(MSG, "messaging.destination.anonymous", DEST_ANON),
                tracer.asyncAttr(MSG, "messaging.message.id", MSG_ID),
                new AgentAttrs(spy, tracer, MSG, ctx.agentAttrs()),
                tracer.asyncInject(MSG, Tracer.DFK_PRODUCER, c.dtrace ? MSG : null, carrier))
            .onError(spy.fetchError(ERR), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"), end);
    }

    private static SpyDefinition outcome(ModuleContext ctx, SpyProcessor end) {
        Spy spy = ctx.spy();
        return spy.instrument("RABBIT_AMQP1_OUTCOME")
            .include(spy.byMethod(0, DEFAULT_CONTEXT, "<init>", null, MESSAGE, STATUS_TYPE, "java.lang.Throwable",
                Spy.SM_NOARGS))
            .onReturn(spy.fetchArg(MSG, 1), spy.fetchArg(STATUS, 2), spy.fetchArg(CAUSE, 3), outcomeError(), end);
    }

    /**
     * The end of a publish Async Span (outcome or {@code publish} that threw): its {@code error.type}, the metric
     * labels back from the Span, the end, and only when this call ended the Span its duration and the sent message.
     */
    private static SpyProcessor end(ModuleContext ctx, MessagingMetrics mm) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.subchain(
            tracer.asyncAttr(MSG, "error.type", Spy.ERROR_TYPE),
            tracer.asyncGet(MSG, "messaging.system", MessagingMetrics.SYSTEM),
            tracer.asyncGet(MSG, "messaging.operation.name", MessagingMetrics.OPERATION),
            tracer.asyncGet(MSG, "messaging.destination.name", DEST_NAME),
            tracer.asyncGet(MSG, "messaging.destination.temporary", DEST_TEMP),
            tracer.asyncGet(MSG, "messaging.destination.anonymous", DEST_ANON),
            MessagingDestinations.labelInto(MessagingMetrics.DESTINATION, DEST_NAME, DEST_TEMP, DEST_ANON),
            tracer.asyncEnd(MSG, ERR),
            spy.vcmp(Tracer.ASYNC_DURATION, "!=", null),
            mm.operationStats(spy, Tracer.ASYNC_DURATION),
            mm.countSent(spy));
    }

    private static SpyDefinition handler(ModuleContext ctx, MessagingMetrics mm, RabbitModule.Chains c,
                                         Amqp1Carrier carrier) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.instrument("RABBIT_AMQP1_HANDLER")
            .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, HANDLER, "handle", "void", CONTEXT, MESSAGE,
                Spy.SM_NOARGS))
            .guard(GUARD_CONSUMER)
            .onEnter(spy.fetchArg(CTX, 1), spy.fetchArg(MSG, 2), c.labels("process"),
                RabbitFacts.amqp1Delivery(ctx.dyn()),
                RabbitDestinations.into(RabbitDestinations.Kind.AMQP1_CONSUMER),
                c.traced(c.begin("process", false, VERSION),
                    c.dtrace ? spy.subchain(Amqp1Carrier.headersInto(carrier, MSG),
                        tracer.dtraceInput(c.dtraceInputFlags, Tracer.DFK_CONSUMER)) : null,
                    c.destinationAttrs(),
                    tracer.attr("messaging.message.id", MSG_ID)))
            .onError(c.error())
            .onSubmit(mm.processStats(spy, "T"), RabbitFacts.countConsumed(mm));
    }

    private static SpyDefinition settle(ModuleContext ctx) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.instrument("RABBIT_AMQP1_SETTLE")
            .include(spy.byMethod(0, DELIVERY_CONTEXT, "settle", "void", DELIVERY_STATE, CONSUME_DISPOSITION,
                "String", Spy.SM_NOARGS))
            .onEnter(tracer.ifInTrace(), spy.fetchArg(THIS, 0), spy.fetchArg(DISP, 2), firstSettle(ctx.dyn()),
                tracer.attr(ATTR_DISPOSITION, DISPOSITION),
                spy.subchain(spy.vcmp(Spy.ERROR_TYPE, "!=", null), tracer.attr("error.type", Spy.ERROR_TYPE),
                    tracer.markError()));
    }

    /**
     * The outcome in {@link #STATUS} and {@link #CAUSE} as the error of the Async Span ({@link #ERR}) and its
     * {@link Spy#ERROR_TYPE}: none for {@code ACCEPTED}; otherwise the cause (a recorded exception) when there is one,
     * else the status in lower case; {@code error.type} is the status in lower case ({@code rejected},
     * {@code released}) without a cause or for the client's own rejected-message cause, else the cause's class.
     * Never throws.
     */
    static SpyProcessor outcomeError() {
        return rec -> {
            try {
                rec.remove(ERR);
                Object status = rec.get(STATUS);
                Object cause = rec.get(CAUSE);
                String s = status instanceof Enum ? ((Enum<?>) status).name().toLowerCase(Locale.ROOT) : null;
                if ("accepted".equals(s)) {
                    return rec;
                }
                if (cause instanceof Throwable) {
                    String cls = cause.getClass().getName();
                    rec.put(ERR, cause);
                    rec.put(Spy.ERROR_TYPE, s != null && REJECTED_EXCEPTION.equals(cls) ? s : cls);
                } else if (s != null) {
                    rec.put(ERR, s);
                    rec.put(Spy.ERROR_TYPE, s);
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * Only the first settle of a delivery counts, as in the client: stops the chain when the delivery context in
     * {@link #THIS} is settled already ({@code settled}) or the disposition in {@link #DISP} is not an enum;
     * otherwise puts its name in lower case into {@link #DISPOSITION}, and for a delivery not accepted also into
     * {@link Spy#ERROR_TYPE}. Never throws.
     */
    static SpyProcessor firstSettle(final Dyn dyn) {
        return rec -> {
            try {
                Object settled = dyn.field(rec.get(THIS), "settled");
                Object d = rec.get(DISP);
                if ((settled instanceof AtomicBoolean && ((AtomicBoolean) settled).get()) || !(d instanceof Enum)) {
                    return null;
                }
                String name = ((Enum<?>) d).name().toLowerCase(Locale.ROOT);
                rec.put(DISPOSITION, name);
                if (!"accepted".equals(name)) {
                    rec.put(Spy.ERROR_TYPE, name);
                }
                return rec;
            } catch (Throwable e) {
                return null;
            }
        };
    }
}
