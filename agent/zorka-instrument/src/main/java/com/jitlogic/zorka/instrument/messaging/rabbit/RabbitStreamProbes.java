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

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static com.jitlogic.zorka.instrument.messaging.MessagingTypes.isA;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.DEST_NAME;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.MSG;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.MSG_ID;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.THIS;

/**
 * The RabbitMQ Streams Probes of {@code messaging/rabbit} (stream-client 0.8.0 to 1.12.0, spring-rabbit-stream
 * 3.0.10 to 4.2.1), all in Probe Group {@code rabbit}:
 * <ul>
 *   <li>{@code RABBIT_STREAM_TEMPLATE_SEND} ({@code RabbitStreamTemplate.send(Message)}) and
 *       {@code RABBIT_STREAM_SEND} ({@code Producer.send(Message, ConfirmationHandler)} of every producer; guard
 *       {@code rabbit.stream.publish}, so a template send is one Span): a {@code send} Span that writes its trace
 *       context before the message is encoded, into the Spring message's headers (the converter copies them into
 *       the application properties) or, for a raw message, through {@link StreamCarrier}.</li>
 *   <li>{@code RABBIT_STREAM_SETTLE_BEGIN}: the private {@code StreamProducer.doSend}, inside the publish Span:
 *       begins the {@code settle} Async Span keyed by the stream message.</li>
 *   <li>{@code RABBIT_STREAM_CONFIRMED}: the constructor of {@code ConfirmationStatus}, which the client runs on
 *       every completion path (confirm, error, timeout, closed producer, deleted stream) with the message that was
 *       sent: ends the Async Span (error unless confirmed, {@code error.type} the code), then its duration and the
 *       sent message. The application's {@code ConfirmationHandler} and Spring's future are neither wrapped nor
 *       hooked.</li>
 *   <li>{@code RABBIT_STREAM_DELIVER}: the client's dispatch lambdas of {@code ConsumersCoordinator
 *       $ClientSubscriptionsManager} (guard {@code rabbit.stream.consumer}), which both plain consumers and
 *       Spring's listener container go through: a {@code process} root per delivered message, parented to the
 *       context in its application properties. The lambdas have synthetic names and argument layouts that differ
 *       between client versions, so there are three definitions by layout and five exact matchers, registered
 *       side by side.</li>
 * </ul>
 * Settle begin and confirmed need the tracer; without it only the publish and deliver Probes are registered (send
 * and process durations, consumed messages).
 */
final class RabbitStreamProbes {

    static final String GUARD_PUBLISH = "rabbit.stream.publish";
    static final String GUARD_CONSUMER = "rabbit.stream.consumer";

    static final String PROTOCOL = "rabbitmq-stream";

    static final String MESSAGE = StreamCarrier.MESSAGE;
    static final String PRODUCER = "com.rabbitmq.stream.Producer";
    static final String HANDLER = "com.rabbitmq.stream.ConfirmationHandler";
    static final String STATUS = "com.rabbitmq.stream.ConfirmationStatus";
    static final String STREAM_PRODUCER = "com.rabbitmq.stream.impl.StreamProducer";
    static final String TEMPLATE = "org.springframework.rabbit.stream.producer.RabbitStreamTemplate";
    static final String SUBSCRIPTIONS = "com.rabbitmq.stream.impl.ConsumersCoordinator$ClientSubscriptionsManager";

    /** Record fields. */
    static final String STREAM = "STREAM";
    static final String SUB = "SUB";
    static final String OPEN = "OPEN";
    static final String ERR = "ERR";
    static final String OK = "OK";
    static final String CODE = "CODE";
    static final String RET = "RET";

    private static final String OBJECT = "java.lang.Object";
    private static final String ATOMIC_REFERENCE = "java.util.concurrent.atomic.AtomicReference";

    private RabbitStreamProbes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group, MessagingMetrics mm, RabbitModule.Chains c) {
        Dyn dyn = ctx.dyn();
        StreamCarrier carrier = new StreamCarrier(dyn);
        Spy spy = ctx.spy();
        group.add(
            publish(ctx, mm, c, "RABBIT_STREAM_TEMPLATE_SEND",
                spy.byMethod(Spy.AC_PUBLIC, TEMPLATE, "send", null, RabbitCarrier.SPRING_MESSAGE.name(), Spy.SM_NOARGS),
                templateFacts(dyn), c.carrier, true),
            publish(ctx, mm, c, "RABBIT_STREAM_SEND",
                spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, PRODUCER, "send", "void", MESSAGE, HANDLER,
                    Spy.SM_NOARGS),
                producerFacts(dyn), carrier, false),
            deliver(ctx, mm, c, carrier, "RABBIT_STREAM_DELIVER", 1, 6,
                method(spy, "lambda$new$3", "byte", "long", "long", "long", OBJECT, MESSAGE),
                method(spy, "lambda$new$2", "byte", "long", "long", "long", OBJECT, MESSAGE),
                method(spy, "lambda$messageListener$2", "byte", "long", "long", "long", OBJECT, MESSAGE)),
            deliver(ctx, mm, c, carrier, "RABBIT_STREAM_DELIVER_0_8", 1, 5,
                method(spy, "lambda$new$3", "byte", "long", "long", "long", MESSAGE)),
            deliver(ctx, mm, c, carrier, "RABBIT_STREAM_DELIVER_0_23", 2, 7,
                method(spy, "lambda$new$2", ATOMIC_REFERENCE, "byte", "long", "long", "long", OBJECT, MESSAGE)));
        if (c.trace) {
            group.add(settleBegin(ctx, c, dyn), confirmed(ctx, mm));
        }
    }

    private static SpyMatcher method(Spy spy, String name, String... args) {
        String[] exact = new String[args.length + 1];
        System.arraycopy(args, 0, exact, 0, args.length);
        exact[args.length] = Spy.SM_NOARGS;
        return spy.byMethod(0, SUBSCRIPTIONS, name, "void", exact);
    }

    // ---- publish ------------------------------------------------------------------------------------------

    /** A publish Probe: facts of the call, the Span, the context written into the message, the send duration. */
    private static SpyDefinition publish(ModuleContext ctx, MessagingMetrics mm, RabbitModule.Chains c, String name,
                                         SpyMatcher matcher, SpyProcessor facts, CarrierAccess access,
                                         boolean future) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.instrument(name)
            .include(matcher)
            .guard(GUARD_PUBLISH)
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(MSG, 1), c.labels("send"), facts, destination(),
                c.traced(beginStream(c, "send", true), destinationAttrs(tracer),
                    tracer.attr("messaging.message.id", MSG_ID),
                    c.dtrace ? tracer.injectContext(Tracer.DFK_PRODUCER, MSG, access) : null))
            .onReturn(future ? spy.fetchRetVal(RET) : null, future ? failedFuture(spy) : null,
                future ? c.traced(spy.subchain(spy.vcmp(Spy.ERROR_TYPE, "!=", null),
                    tracer.attr("error.type", Spy.ERROR_TYPE), tracer.markError())) : null)
            .onError(c.error())
            .onSubmit(mm.operationStats(spy, "T"));
    }

    /** Begins a messaging Span of the operation over the stream protocol (no protocol version). */
    static SpyProcessor beginStream(RabbitModule.Chains c, String operation, boolean producer) {
        Spy spy = c.spy;
        Tracer tracer = c.tracer;
        return spy.subchain(
            tracer.begin(TraceTypes.MESSAGING, c.traceTime),
            producer
                ? tracer.formatAttrs(c.ctx.agentAttrs(), "messaging.system", RabbitModule.SYSTEM,
                    "messaging.operation.type", operation, "messaging.operation.name", operation,
                    "network.protocol.name", PROTOCOL, "span.kind", "PRODUCER")
                : tracer.formatAttrs(c.ctx.agentAttrs(), "messaging.system", RabbitModule.SYSTEM,
                    "messaging.operation.type", operation, "messaging.operation.name", operation,
                    "network.protocol.name", PROTOCOL));
    }

    private static SpyProcessor destinationAttrs(Tracer tracer) {
        return tracer.attr("messaging.destination.name", DEST_NAME);
    }

    /** {@link #DEST_NAME} and the metric label from {@link #STREAM}; both unset without it. */
    static SpyProcessor destination() {
        return rec -> {
            try {
                Object s = rec.get(STREAM);
                String name = s != null ? RabbitFacts.string(s) : null;
                RabbitFacts.put(rec, DEST_NAME, name);
                RabbitFacts.put(rec, MessagingMetrics.DESTINATION, name);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * A template send reports a failure before {@code Producer.send} (a producer that cannot be created, a locator
     * that is down) through the future it returns, completed exceptionally already, not by throwing: the future in
     * {@link #RET} that has failed gives the record {@link Spy#ERROR_TYPE} (the exception's class, unwrapped from a
     * {@code CompletionException}) and the error stage. The future is only read. Never throws.
     */
    static SpyProcessor failedFuture(final Spy spy) {
        return rec -> {
            try {
                Object ret = rec.get(RET);
                if (ret instanceof CompletableFuture && ((CompletableFuture<?>) ret).isCompletedExceptionally()) {
                    Throwable t = ((CompletableFuture<?>) ret).handle((r, e) -> e).getNow(null);
                    if (t instanceof CompletionException && t.getCause() != null) {
                        t = t.getCause();
                    }
                    rec.put(Spy.ERROR_TYPE, t != null ? t.getClass().getName() : "java.lang.Throwable");
                    spy.markError(rec);
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** Facts of a template send: {@link #STREAM} = the template's {@code streamName}, {@link RabbitFacts#MSG_ID}. */
    static SpyProcessor templateFacts(final Dyn dyn) {
        return rec -> {
            try {
                RabbitFacts.put(rec, STREAM, string(dyn.field(rec.get(THIS), "streamName")));
                Object m = rec.get(MSG);
                Object p = RabbitCarrier.SPRING_MESSAGE.is(m) ? dyn.call(m, "getMessageProperties") : null;
                RabbitFacts.put(rec, MSG_ID, RabbitCarrier.SPRING_PROPERTIES.is(p)
                    ? RabbitCarrier.text(dyn.call(p, "getMessageId")) : null);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * Facts of a producer's send: {@link #STREAM} = the producer's {@code stream}, else its {@code superStream};
     * {@link RabbitFacts#MSG_ID} of the stream message.
     */
    static SpyProcessor producerFacts(final Dyn dyn) {
        return rec -> {
            try {
                Object p = rec.get(THIS);
                Object stream = dyn.get(p, "stream");
                RabbitFacts.put(rec, STREAM, string(stream != null ? stream : dyn.get(p, "superStream")));
                RabbitFacts.put(rec, MSG_ID, messageId(dyn, rec.get(MSG)));
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** {@code getProperties().getMessageId()} of a stream message as a String; null for anything else. */
    private static String messageId(Dyn dyn, Object msg) {
        if (!isA(msg, MESSAGE)) {
            return null;
        }
        Object props = dyn.call(msg, "getProperties");
        return props != null ? RabbitCarrier.text(dyn.call(props, "getMessageId")) : null;
    }

    private static String string(Object v) {
        return v instanceof String ? (String) v : null;
    }

    // ---- settle -------------------------------------------------------------------------------------------

    private static SpyDefinition settleBegin(ModuleContext ctx, RabbitModule.Chains c, Dyn dyn) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.instrument("RABBIT_STREAM_SETTLE_BEGIN")
            .include(spy.byMethod(0, STREAM_PRODUCER, "doSend", "void", MESSAGE, HANDLER, Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(MSG, 1), tracer.asyncGet(MSG, "messaging.operation.name", OPEN),
                firstBegin(), c.labels("settle"), producerStream(dyn), destination(),
                tracer.asyncBegin(TraceTypes.MESSAGING, MSG),
                tracer.asyncAttr(MSG, "messaging.system", MessagingMetrics.SYSTEM),
                tracer.asyncAttr(MSG, "messaging.operation.type", MessagingMetrics.OPERATION),
                tracer.asyncAttr(MSG, "messaging.operation.name", MessagingMetrics.OPERATION),
                spy.put("PROTOCOL", PROTOCOL),
                tracer.asyncAttr(MSG, "network.protocol.name", "PROTOCOL"),
                tracer.asyncAttr(MSG, "messaging.destination.name", DEST_NAME),
                new AgentAttrs(spy, tracer, MSG, ctx.agentAttrs()));
    }

    /** The first begin wins: stops the chain when the message has an open Async Span already. */
    static SpyProcessor firstBegin() {
        return rec -> rec.remove(OPEN) == null ? rec : null;
    }

    /** {@link #STREAM}: the {@code stream} of the {@code StreamProducer} in {@link RabbitFacts#THIS}. */
    static SpyProcessor producerStream(final Dyn dyn) {
        return rec -> {
            try {
                RabbitFacts.put(rec, STREAM, string(dyn.field(rec.get(THIS), "stream")));
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    private static SpyDefinition confirmed(ModuleContext ctx, MessagingMetrics mm) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.instrument("RABBIT_STREAM_CONFIRMED")
            .include(spy.byMethod(Spy.AC_PUBLIC, STATUS, "<init>", null, MESSAGE, "boolean", "short", Spy.SM_NOARGS))
            .onReturn(spy.fetchArg(MSG, 1), spy.fetchArg(OK, 2), spy.fetchArg(CODE, 3), outcome(),
                tracer.asyncAttr(MSG, "error.type", Spy.ERROR_TYPE),
                tracer.asyncGet(MSG, "messaging.system", MessagingMetrics.SYSTEM),
                tracer.asyncGet(MSG, "messaging.destination.name", MessagingMetrics.DESTINATION),
                spy.put(MessagingMetrics.OPERATION, "settle"),
                tracer.asyncEnd(MSG, ERR),
                spy.vcmp(Tracer.ASYNC_DURATION, "!=", null),
                mm.operationStats(spy, Tracer.ASYNC_DURATION),
                spy.put(MessagingMetrics.OPERATION, "send"),
                mm.countSent(spy));
    }

    /**
     * The outcome in {@link #OK} and {@link #CODE} as the error of the Async Span: none for a confirmed message;
     * otherwise {@link #ERR} is {@code TRUE} and {@link Spy#ERROR_TYPE} the code as a decimal String (none
     * without a code). Never throws.
     */
    static SpyProcessor outcome() {
        return rec -> {
            try {
                rec.remove(ERR);
                rec.remove(Spy.ERROR_TYPE);
                if (Boolean.FALSE.equals(rec.get(OK))) {
                    rec.put(ERR, Boolean.TRUE);
                    Object code = rec.get(CODE);
                    if (code != null) {
                        rec.put(Spy.ERROR_TYPE, String.valueOf(code));
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    // ---- deliver ------------------------------------------------------------------------------------------

    /**
     * A dispatch Probe for the layouts of the matchers given, which must all have the subscription id as argument
     * {@code subArg} and the message as argument {@code msgArg} (one definition cannot fetch "the last argument" of
     * methods with different argument counts).
     */
    private static SpyDefinition deliver(ModuleContext ctx, MessagingMetrics mm, RabbitModule.Chains c,
                                         StreamCarrier carrier, String name, int subArg, int msgArg,
                                         SpyMatcher... matchers) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.instrument(name)
            .include(matchers)
            .guard(GUARD_CONSUMER)
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(SUB, subArg), spy.fetchArg(MSG, msgArg), c.labels("process"),
                trackerStream(ctx.dyn()), destination(), messageFacts(ctx.dyn()),
                c.traced(beginStream(c, "process", false),
                    c.dtrace ? spy.subchain(StreamCarrier.headersInto(carrier, MSG),
                        tracer.dtraceInput(c.dtraceInputFlags, Tracer.DFK_CONSUMER)) : null,
                    destinationAttrs(tracer), tracer.attr("messaging.message.id", MSG_ID)))
            .onError(c.error())
            .onSubmit(mm.processStats(spy, "T"), RabbitFacts.countConsumed(mm));
    }

    /** {@link RabbitFacts#MSG_ID} of the stream message in {@link RabbitFacts#MSG}. */
    static SpyProcessor messageFacts(final Dyn dyn) {
        return rec -> {
            try {
                RabbitFacts.put(rec, MSG_ID, messageId(dyn, rec.get(MSG)));
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * {@link #STREAM}: {@code subscriptionTrackers.get(SUB & 0xFF).stream} of the dispatching manager in
     * {@link RabbitFacts#THIS}; unset for any miss (no list, an empty slot, an id out of range). Never throws.
     */
    static SpyProcessor trackerStream(final Dyn dyn) {
        return rec -> {
            try {
                String stream = null;
                Object trackers = dyn.field(rec.get(THIS), "subscriptionTrackers");
                Object id = rec.get(SUB);
                if (trackers instanceof List && id instanceof Number) {
                    List<?> l = (List<?>) trackers;
                    int i = ((Number) id).intValue() & 0xFF;
                    Object tracker = i < l.size() ? l.get(i) : null;
                    stream = tracker != null ? string(dyn.field(tracker, "stream")) : null;
                }
                RabbitFacts.put(rec, STREAM, stream);
            } catch (Throwable e) {
                RabbitFacts.put(rec, STREAM, null);
            }
            return rec;
        };
    }
}
