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

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;
import com.jitlogic.zorka.instrument.messaging.MessagingTypes;

import java.util.Map;

import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.DEST_ANON;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.DEST_NAME;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.DEST_TEMP;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.EXCH;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.RKEY;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.put;
import static com.jitlogic.zorka.instrument.messaging.rabbit.RabbitFacts.string;

/**
 * The spring-rabbit publisher confirm and return Probes of {@code messaging/rabbit} (correlated confirms), on
 * {@code PublisherCallbackChannelImpl}:
 * <ul>
 *   <li>{@code SPRING_RABBIT_CONFIRM_PENDING}: on return of {@code addPendingConfirm} (inside the publish Span, before
 *       the message is published) a {@code settle} Async Span keyed by the {@code PendingConfirm}, a child of the
 *       publish Span, with the publish's destination from the publish holder.</li>
 *   <li>{@code SPRING_RABBIT_CONFIRM}: the private {@code doHandleConfirm}, which every confirm reaches (single,
 *       multiple, and the nacks of a channel shutdown) on the connection thread: the outcome ({@code ack},
 *       {@code nack} with its cause, returned and its reply code) on the Async Span, which it ends (an error for a
 *       nack), and {@code messaging.rabbitmq.confirms}.</li>
 *   <li>{@code SPRING_RABBIT_RETURN}: {@code handle(Return)}, every basic.return: {@code messaging.rabbitmq.returns}
 *       by the publish label rule.</li>
 * </ul>
 * The publish holder is a per-thread value of strings only (the destination of the current publish), set by the
 * publish Probes of {@link SpringRabbitProbes} as the last processor of their entry and removed first on return and
 * error. The Probes only read the {@code PendingConfirm}, its {@code CorrelationData}'s returned message and the
 * {@code Return}: no callback or completion handle of the application is touched. The pending Probe needs the
 * tracer, the counters are recorded without it.
 */
final class SpringRabbitConfirmProbes {

    static final String CHANNEL_IMPL = "org.springframework.amqp.rabbit.connection.PublisherCallbackChannelImpl";
    static final String LISTENER = "org.springframework.amqp.rabbit.connection.PublisherCallbackChannel$Listener";
    static final MessagingTypes.Type PENDING_CONFIRM =
        MessagingTypes.type("org.springframework.amqp.rabbit.connection.PendingConfirm");
    static final MessagingTypes.Type CORRELATION =
        MessagingTypes.type("org.springframework.amqp.rabbit.connection.CorrelationData");
    static final MessagingTypes.Type RETURNED_MESSAGE =
        MessagingTypes.type("org.springframework.amqp.core.ReturnedMessage");
    static final MessagingTypes.Type RETURN = MessagingTypes.type("com.rabbitmq.client.Return");

    /** Record fields. */
    static final String PENDING = "PENDING";
    static final String ACK = "ACK";
    static final String RET = "RET";
    static final String RETURNED = "RETURNED";
    static final String RETURN_CODE = "RETURN_CODE";
    static final String CAUSE = "CAUSE";
    static final String ERR = "ERR";
    static final String SETTLE = "SETTLE";
    static final String PROTOCOL = "PROTOCOL";
    static final String PROTOCOL_VERSION = "PROTOCOL_VERSION";

    /** The destination of the publish of this thread (Span name and flags), strings and Booleans only. */
    static final class Publish {
        final String name;
        final Boolean temporary;
        final Boolean anonymous;

        Publish(String name, Boolean temporary, Boolean anonymous) {
            this.name = name;
            this.temporary = temporary;
            this.anonymous = anonymous;
        }
    }

    private static final ThreadLocal<Publish> HOLDER = new ThreadLocal<Publish>();

    private SpringRabbitConfirmProbes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group, RabbitModule.Chains c) {
        CounterMetric confirms = group.metrics().counter("messaging.rabbitmq.confirms", "{confirm}",
            "messaging.rabbitmq.confirms", MessagingMetrics.OPERATION);
        CounterMetric returns = group.metrics().counter("messaging.rabbitmq.returns", "{message}",
            "messaging.rabbitmq.returns", MessagingMetrics.DESTINATION);
        if (c.trace) {
            group.add(pending(ctx));
        }
        group.add(confirm(ctx, c, confirms), returned(ctx, returns));
    }

    private static SpyDefinition pending(ModuleContext ctx) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.instrument("SPRING_RABBIT_CONFIRM_PENDING")
            .include(spy.byMethod(Spy.AC_PUBLIC, CHANNEL_IMPL, "addPendingConfirm", "void", LISTENER, "long",
                PENDING_CONFIRM.name()))
            .onReturn(spy.fetchArg(PENDING, 3), held(),
                spy.put(MessagingMetrics.SYSTEM, RabbitModule.SYSTEM), spy.put(SETTLE, "settle"),
                spy.put(PROTOCOL, "amqp"), spy.put(PROTOCOL_VERSION, "0.9.1"),
                tracer.asyncBegin(TraceTypes.MESSAGING, PENDING),
                tracer.asyncAttr(PENDING, "messaging.system", MessagingMetrics.SYSTEM),
                tracer.asyncAttr(PENDING, "messaging.operation.type", SETTLE),
                tracer.asyncAttr(PENDING, "network.protocol.name", PROTOCOL),
                tracer.asyncAttr(PENDING, "network.protocol.version", PROTOCOL_VERSION),
                tracer.asyncAttr(PENDING, "messaging.destination.name", DEST_NAME),
                tracer.asyncAttr(PENDING, "messaging.destination.temporary", DEST_TEMP),
                tracer.asyncAttr(PENDING, "messaging.destination.anonymous", DEST_ANON),
                new AgentAttrs(spy, tracer, PENDING, ctx.agentAttrs()));
    }

    private static SpyDefinition confirm(ModuleContext ctx, RabbitModule.Chains c, CounterMetric confirms) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.instrument("SPRING_RABBIT_CONFIRM")
            .include(spy.byMethod(0, CHANNEL_IMPL, "doHandleConfirm", "void", "boolean", LISTENER,
                PENDING_CONFIRM.name()))
            .onEnter(spy.fetchArg(ACK, 1), spy.fetchArg(PENDING, 3), confirmFacts(ctx.dyn(), c.trace),
                c.traced(
                    tracer.asyncAttr(PENDING, "messaging.operation.name", MessagingMetrics.OPERATION),
                    tracer.asyncAttr(PENDING, "messaging.rabbitmq.message.returned", RETURNED),
                    tracer.asyncAttr(PENDING, "messaging.rabbitmq.message.return_code", RETURN_CODE),
                    tracer.asyncAttr(PENDING, "messaging.rabbitmq.confirm.cause", CAUSE),
                    tracer.asyncAttr(PENDING, "error.type", Spy.ERROR_TYPE),
                    tracer.asyncEnd(PENDING, ERR)),
                spy.count(confirms, MessagingMetrics.OPERATION));
    }

    private static SpyDefinition returned(ModuleContext ctx, CounterMetric returns) {
        Spy spy = ctx.spy();
        return spy.instrument("SPRING_RABBIT_RETURN")
            .include(spy.byMethod(Spy.AC_PUBLIC, CHANNEL_IMPL, "handle", "void", RETURN.name()))
            .onEnter(spy.fetchArg(RET, 1), returnFacts(ctx.dyn()),
                RabbitDestinations.into(RabbitDestinations.Kind.PUBLISH),
                spy.count(returns, MessagingMetrics.DESTINATION));
    }

    /**
     * The outcome of a confirm: {@link MessagingMetrics#OPERATION} {@code ack} or {@code nack} by {@link #ACK};
     * from the {@code PendingConfirm} in {@link #PENDING} {@link #RETURNED} ({@code Boolean.TRUE} when returned),
     * {@link #RETURN_CODE} (the reply code of its correlation data's returned message) and, for a nack,
     * {@link #CAUSE} when not empty; for a nack also {@link #ERR} (the cause, else {@code nack}) and
     * {@link Spy#ERROR_TYPE} {@code nack}. Drops the record when {@link #ACK} is not a {@code Boolean} or
     * {@link #PENDING} is not a {@code PendingConfirm}. Never throws.
     *
     * @param traced false without the tracer: only the outcome (the counter's label) and the error fields are set,
     *               the {@code PendingConfirm}'s getters (read for the settle Span only) are not called
     */
    static SpyProcessor confirmFacts(final Dyn dyn, final boolean traced) {
        return rec -> {
            try {
                Object ack = rec.get(ACK);
                Object pc = rec.get(PENDING);
                if (!(ack instanceof Boolean) || !PENDING_CONFIRM.is(pc)) {
                    return null;
                }
                boolean a = (Boolean) ack;
                rec.put(MessagingMetrics.OPERATION, a ? "ack" : "nack");
                rec.remove(ERR);
                rec.remove(CAUSE);
                rec.remove(RETURNED);
                rec.remove(RETURN_CODE);
                if (traced) {
                    spanFacts(dyn, rec, pc, a);
                }
                if (!a) {
                    Object cause = rec.get(CAUSE);
                    rec.put(ERR, cause != null ? cause : "nack");
                    rec.put(Spy.ERROR_TYPE, "nack");
                }
                return rec;
            } catch (Throwable e) {
                return null;
            }
        };
    }

    /**
     * {@link #RETURNED}, {@link #RETURN_CODE} and, for a nack, {@link #CAUSE} from the {@code PendingConfirm}; a getter
     * that throws leaves its field and the ones after it unset.
     */
    private static void spanFacts(Dyn dyn, Map<String, Object> rec, Object pc, boolean ack) {
        try {
            put(rec, RETURNED, Boolean.TRUE.equals(dyn.call(pc, "isReturned")) ? Boolean.TRUE : null);
            Object cd = dyn.call(pc, "getCorrelationData");
            Object rm = CORRELATION.is(cd) ? dyn.call(cd, "getReturned") : null;
            Object code = RETURNED_MESSAGE.is(rm) ? dyn.call(rm, "getReplyCode") : null;
            put(rec, RETURN_CODE, code instanceof Number ? code : null);
            if (!ack) {
                String cause = string(dyn.call(pc, "getCause"));
                put(rec, CAUSE, cause != null && !cause.isEmpty() ? cause : null);
            }
        } catch (Throwable e) {
            // leave the rest unset
        }
    }

    /**
     * {@link RabbitFacts#EXCH} and {@link RabbitFacts#RKEY} of the {@code Return} in {@link #RET}; drops the record
     * when it is not one. Never throws.
     */
    static SpyProcessor returnFacts(final Dyn dyn) {
        return rec -> {
            try {
                Object r = rec.get(RET);
                if (!RETURN.is(r)) {
                    return null;
                }
                put(rec, EXCH, string(dyn.call(r, "getExchange")));
                put(rec, RKEY, string(dyn.call(r, "getRoutingKey")));
                return rec;
            } catch (Throwable e) {
                return null;
            }
        };
    }

    /** Keeps the destination fields of the record as the publish of this thread. Never throws. */
    static SpyProcessor hold() {
        return rec -> {
            try {
                Object t = rec.get(DEST_TEMP);
                Object a = rec.get(DEST_ANON);
                HOLDER.set(new Publish(string(rec.get(DEST_NAME)), t instanceof Boolean ? (Boolean) t : null,
                    a instanceof Boolean ? (Boolean) a : null));
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** Forgets the publish of this thread. Never throws. */
    static SpyProcessor release() {
        return rec -> {
            try {
                HOLDER.remove();
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** The destination fields of the publish of this thread into the record (none without one). Never throws. */
    static SpyProcessor held() {
        return rec -> {
            try {
                Publish p = HOLDER.get();
                put(rec, DEST_NAME, p != null ? p.name : null);
                put(rec, DEST_TEMP, p != null ? p.temporary : null);
                put(rec, DEST_ANON, p != null ? p.anonymous : null);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** The publish of this thread, or null (tests). */
    static Publish current() {
        return HOLDER.get();
    }

    /** Forgets the publish of this thread (tests). */
    static void reset() {
        HOLDER.remove();
    }
}
