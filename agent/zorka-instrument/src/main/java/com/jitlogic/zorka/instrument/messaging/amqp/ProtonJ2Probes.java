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
package com.jitlogic.zorka.instrument.messaging.amqp;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.util.Map;

import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.ATTR_DISPOSITION;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.DELIVERY;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.DEST;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.DEST_ANON;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.DEST_TEMP;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.DISPOSITION;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.MSG;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.MSG_ID;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.SERVER_ADDR;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.SERVER_PORT;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.THIS;
import static com.jitlogic.zorka.instrument.messaging.amqp.AmqpFields.TRACKER;

/**
 * The Qpid ProtonJ2 client Probes of {@code messaging/amqp}:
 * <ul>
 *   <li>{@code PROTONJ2_SEND}: {@code Sender.send/trySend} (guard {@code amqp.publish}): a {@code send} Span that
 *       writes its context into the message before the client encodes it; on return with an unsettled tracker the
 *       {@code settle} Async Span, keyed by the tracker and a child of the {@code send} Span (ended at once when the
 *       outcome came before the return); a pre-settled send ({@code AT_MOST_ONCE}) gets
 *       {@code messaging.amqp.disposition=presettled} and is counted at once.</li>
 *   <li>{@code PROTONJ2_SETTLED}: {@code ClientTrackable.processDeliveryUpdated} (the client's own update path): a
 *       remote settlement ends the {@code settle} Span with the remote outcome; {@code rejected}, {@code released}
 *       and {@code modified} are errors of that type, {@code transactional} and {@code settled} are not
 *       ({@link AmqpFields#failed}).</li>
 *   <li>{@code PROTONJ2_LOCAL_SETTLE}: {@code ClientTrackable.settle()} and a settling
 *       {@code disposition(state, true)}: the application settled first, the Span ends without error
 *       ({@link LocalOutcome}).</li>
 *   <li>{@code PROTONJ2_RECEIVE}: {@code Receiver.receive/tryReceive} (guard {@code amqp.receive}), only inside a
 *       trace: a {@code receive} Span, a returned delivery counted as consumed.</li>
 *   <li>{@code PROTONJ2_DISPOSITION}: {@code ClientReceiverLinkType.disposition}, through which
 *       {@code Delivery.accept/release/reject/modified/disposition} pass (guard {@code amqp.disposition}), only inside
 *       a trace: the state applied as {@code messaging.amqp.disposition} of the current Span.</li>
 * </ul>
 * The first end of a settle Span wins; later ones find no open Span and count nothing.
 */
final class ProtonJ2Probes {

    static final String GUARD_PUBLISH = "amqp.publish";
    static final String GUARD_RECEIVE = "amqp.receive";
    static final String GUARD_DISPOSITION = "amqp.disposition";

    private static final String CLIENT = "org.apache.qpid.protonj2.client.";
    private static final String SENDER = CLIENT + "Sender";
    private static final String RECEIVER = CLIENT + "Receiver";
    private static final String DELIVERY_TYPE = CLIENT + "Delivery";
    private static final String TRACKER_TYPE = CLIENT + "Tracker";
    private static final String MESSAGE = CLIENT + "Message";
    private static final String DELIVERY_STATE = CLIENT + "DeliveryState";
    private static final String CLIENT_TRACKABLE = CLIENT + "impl.ClientTrackable";
    private static final String OUTGOING_DELIVERY = "org.apache.qpid.protonj2.engine.OutgoingDelivery";
    /**
     * Every receiver-side disposition ({@code accept()}, {@code release()}, {@code reject}, {@code modified},
     * {@code disposition(state, settle)}, {@code settle()}) passes through this package-private method with the
     * engine's state; the state of the delivery itself changes later, on the connection's event loop.
     */
    private static final String RECEIVER_LINK_TYPE = "org.apache.qpid.protonj2.client.impl.ClientReceiverLinkType";
    private static final String INCOMING_DELIVERY = "org.apache.qpid.protonj2.engine.IncomingDelivery";
    private static final String ENGINE_DELIVERY_STATE = "org.apache.qpid.protonj2.types.transport.DeliveryState";
    /** The engine state a receiver-side disposition applies. */
    private static final String STATE = "STATE";

    /** Fields of the settle path. */
    private static final String TRACKER_STATE = "TRACKER_STATE";
    private static final String OPEN = "open";
    private static final String PRESETTLED = "presettled";
    private static final String SETTLE_ERR = "SETTLE_ERR";
    private static final String SETTLE_OP = "SETTLE_OP";
    private static final String PROTOCOL = "PROTOCOL";
    private static final String PROTOCOL_VERSION = "PROTOCOL_VERSION";

    private ProtonJ2Probes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group, MessagingMetrics metrics, boolean dtrace,
                         long traceTime) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        Dyn dyn = ctx.dyn();
        ProtonCarrier carrier = new ProtonCarrier(dyn);
        Map<String, String> agentAttrs = ctx.agentAttrs();

        SpyProcessor[] end = settleEnd(spy, tracer, metrics);

        group.add(
            spy.instrument("PROTONJ2_SEND")
                .include(sends(spy, "send"))
                .include(sends(spy, "trySend"))
                .guard(GUARD_PUBLISH)
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(MSG, 1),
                    begin(ctx, "send", traceTime),
                    new AmqpFields.Target(dyn, THIS, MSG, true),
                    destinationAttrs(spy, tracer),
                    tracer.attr("messaging.message.id", MSG_ID),
                    tracer.attr("server.address", SERVER_ADDR),
                    tracer.attr("server.port", SERVER_PORT),
                    dtrace ? tracer.injectContext(Tracer.DFK_PRODUCER, MSG, carrier) : null)
                .onReturn(spy.fetchRetVal(TRACKER),
                    new TrackerState(dyn),
                    spy.subchain(spy.vcmp(TRACKER_STATE, "==", PRESETTLED),
                        spy.put(DISPOSITION, PRESETTLED),
                        tracer.attr(ATTR_DISPOSITION, DISPOSITION),
                        metrics.countSent(spy)),
                    spy.subchain(spy.vcmp(TRACKER_STATE, "==", OPEN),
                        tracer.asyncBegin(TraceTypes.MESSAGING, TRACKER),
                        spy.put(SETTLE_OP, "settle"),
                        spy.put(PROTOCOL, "amqp"),
                        spy.put(PROTOCOL_VERSION, "1.0"),
                        tracer.asyncAttr(TRACKER, "messaging.system", MessagingMetrics.SYSTEM),
                        tracer.asyncAttr(TRACKER, "network.protocol.name", PROTOCOL),
                        tracer.asyncAttr(TRACKER, "network.protocol.version", PROTOCOL_VERSION),
                        tracer.asyncAttr(TRACKER, "messaging.destination.name", DEST),
                        tracer.asyncAttr(TRACKER, "messaging.destination.temporary", DEST_TEMP),
                        tracer.asyncAttr(TRACKER, "messaging.destination.anonymous", DEST_ANON),
                        tracer.asyncAttr(TRACKER, "messaging.message.id", MSG_ID),
                        new AgentAttrs(spy, tracer, TRACKER, agentAttrs),
                        // Order matters: the event loop may end the Span between any two of these calls, and the end
                        // takes the Span for open only once it has messaging.operation.type (SettleEnd). So that
                        // attribute comes last: a Span seen as open already carries every label.
                        tracer.asyncAttr(TRACKER, "messaging.operation.name", SETTLE_OP),
                        tracer.asyncAttr(TRACKER, "messaging.operation.type", SETTLE_OP),
                        AmqpFields.isolated(remoteOutcome(dyn), spy.subchain(end))))
                .onError(errorChain(spy, tracer))
                .onSubmit(metrics.operationStats(spy, "T")),

            spy.instrument("PROTONJ2_SETTLED")
                .include(spy.byMethod(0, CLIENT_TRACKABLE, "processDeliveryUpdated", "void", OUTGOING_DELIVERY))
                .onEnter(spy.fetchArg(TRACKER, 0))
                .onReturn(remoteOutcome(dyn), spy.subchain(end)),

            spy.instrument("PROTONJ2_LOCAL_SETTLE")
                .include(spy.byMethod(Spy.AC_PUBLIC, CLIENT_TRACKABLE, "settle", null, Spy.SM_NOARGS),
                    spy.byMethod(Spy.AC_PUBLIC, CLIENT_TRACKABLE, "disposition", null, DELIVERY_STATE, "boolean"))
                .onEnter(spy.fetchArg(TRACKER, 0))
                .onReturn(new LocalOutcome(dyn), spy.subchain(end)),

            spy.instrument("PROTONJ2_RECEIVE")
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, RECEIVER, "receive", DELIVERY_TYPE, Spy.SM_NOARGS),
                    spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, RECEIVER, "receive", DELIVERY_TYPE, "long",
                        "java.util.concurrent.TimeUnit"),
                    spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, RECEIVER, "tryReceive", DELIVERY_TYPE, Spy.SM_NOARGS))
                .guard(GUARD_RECEIVE)
                .onEnter(spy.fetchArg(THIS, 0),
                    tracer.ifInTrace(),
                    begin(ctx, "receive", traceTime),
                    dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                    new AmqpFields.Target(dyn, THIS, null, false),
                    destinationAttrs(spy, tracer))
                .onReturn(spy.fetchRetVal(DELIVERY),
                    spy.subchain(AmqpFields.present(DELIVERY), metrics.countConsumed(spy)))
                .onError(errorChain(spy, tracer))
                .onSubmit(metrics.operationStats(spy, "T")),

            spy.instrument("PROTONJ2_DISPOSITION")
                .include(spy.byMethod(0, RECEIVER_LINK_TYPE, "disposition", "void", INCOMING_DELIVERY,
                    ENGINE_DELIVERY_STATE, "boolean"))
                .guard(GUARD_DISPOSITION)
                .onEnter(tracer.ifInTrace(), spy.fetchArg(STATE, 2))
                .onReturn(new DeliveryDisposition(dyn), tracer.attr(ATTR_DISPOSITION, DISPOSITION)));
    }

    /**
     * The state a receiver-side disposition applies ({@code STATE}, an engine {@code DeliveryState}) into
     * {@link AmqpFields#DISPOSITION}; stops the chain when there is none (a plain {@code settle()} of a delivery
     * without a state).
     */
    static final class DeliveryDisposition implements SpyProcessor {
        private final Dyn dyn;

        DeliveryDisposition(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Object state = rec.get(STATE);
                if (state == null) {
                    return null;
                }
                rec.put(DISPOSITION, AmqpFields.disposition(dyn, state));
                return rec;
            } catch (Throwable e) {
                return null;
            }
        }
    }

    /** The one- and two-argument forms of a send method of {@code Sender}. */
    private static SpyMatcher[] sends(Spy spy, String method) {
        return new SpyMatcher[]{
            spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, SENDER, method, TRACKER_TYPE, MESSAGE),
            spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, SENDER, method, TRACKER_TYPE, MESSAGE, "java.util.Map")};
    }

    /**
     * Begins a messaging Span of the operation with the common attributes and puts the constant metric labels into
     * the record.
     */
    static SpyProcessor begin(ModuleContext ctx, String operation, long traceTime) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        return spy.subchain(
            tracer.begin(TraceTypes.MESSAGING, traceTime),
            tracer.formatAttrs(ctx.agentAttrs(), "messaging.system", AmqpModule.SYSTEM,
                "messaging.operation.type", operation, "messaging.operation.name", operation,
                "network.protocol.name", "amqp", "network.protocol.version", "1.0"),
            spy.put(MessagingMetrics.SYSTEM, AmqpModule.SYSTEM),
            spy.put(MessagingMetrics.OPERATION, operation));
    }

    /** The destination attributes of the current Span from the fields of {@link AmqpFields.Target}. */
    static SpyProcessor destinationAttrs(Spy spy, Tracer tracer) {
        return spy.subchain(
            tracer.attr("messaging.destination.name", DEST),
            tracer.attr("messaging.destination.temporary", DEST_TEMP),
            tracer.attr("messaging.destination.anonymous", DEST_ANON));
    }

    /** Marks the current Span with the exception's class as {@code error.type}. */
    static SpyDefArg[] errorChain(Spy spy, Tracer tracer) {
        return new SpyDefArg[]{
            spy.fetchError("ERR"),
            spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"),
            tracer.attr("error.type", Spy.ERROR_TYPE),
            tracer.markError()};
    }

    /**
     * End of the settle Span (after {@link #remoteOutcome} or {@link LocalOutcome}): {@link SettleEnd}, the label
     * from the Span's destination, and only when this call ended the Span the {@code settle} duration and the sent
     * message.
     */
    private static SpyProcessor[] settleEnd(Spy spy, Tracer tracer, MessagingMetrics metrics) {
        return new SpyProcessor[]{
            new SettleEnd(spy, tracer),
            AmqpFields.labelFromSpan(),
            spy.subchain(spy.vcmp(Tracer.ASYNC_DURATION, "!=", null),
                spy.put(MessagingMetrics.OPERATION, "settle"),
                metrics.operationStats(spy, Tracer.ASYNC_DURATION),
                spy.put(MessagingMetrics.OPERATION, "send"),
                metrics.countSent(spy))};
    }

    /**
     * Ends the settle Span of the tracker in {@link AmqpFields#TRACKER} with the outcome in the record, as one step
     * per tracker: the remote outcome (event loop) and the application's local settle may end the same Span at once,
     * and each end's disposition and error type must stay with that end. Only a Span that is open and complete
     * (it has {@code messaging.operation.type}, the attribute the send writes last) is ended: else an end racing the
     * send's return could end it without its labels (the send then ends it itself). Puts the Span's system and
     * destination into the record for the labels, ends it with {@code SETTLE_ERR} as the error and, only when this
     * call ended it, puts {@link Tracer#ASYNC_DURATION} and marks an error end as an error of the record. Stops the
     * chain otherwise; never throws.
     */
    static final class SettleEnd implements SpyProcessor {
        private static final Object[] LOCKS = new Object[64];

        static {
            for (int i = 0; i < LOCKS.length; i++) {
                LOCKS[i] = new Object();
            }
        }

        private final Spy spy;
        private final Tracer tracer;

        SettleEnd(Spy spy, Tracer tracer) {
            this.spy = spy;
            this.tracer = tracer;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Object key = rec.get(TRACKER);
                if (key == null) {
                    return null;
                }
                Object error = rec.get(SETTLE_ERR);
                long duration;
                synchronized (LOCKS[(System.identityHashCode(key) & 0x7fffffff) % LOCKS.length]) {
                    if (tracer.asyncSpanGet(key, "messaging.operation.type") == null) {
                        return null;
                    }
                    tracer.asyncSpanAttr(key, ATTR_DISPOSITION, rec.get(DISPOSITION));
                    tracer.asyncSpanAttr(key, "error.type", error);
                    AmqpFields.put(rec, MessagingMetrics.SYSTEM, tracer.asyncSpanGet(key, "messaging.system"));
                    AmqpFields.put(rec, DEST, tracer.asyncSpanGet(key, "messaging.destination.name"));
                    AmqpFields.put(rec, DEST_TEMP, tracer.asyncSpanGet(key, "messaging.destination.temporary"));
                    duration = tracer.asyncSpanEnd(key, error);
                }
                if (duration < 0) {
                    return null;
                }
                rec.put(Tracer.ASYNC_DURATION, duration);
                if (error != null) {
                    spy.markError(rec);
                }
                return rec;
            } catch (Throwable e) {
                return null;
            }
        }
    }

    /** A remote settlement of the tracker: its outcome; stops the chain for an update that does not settle. */
    private static SpyProcessor remoteOutcome(final Dyn dyn) {
        return rec -> {
            try {
                Object tracker = rec.get(TRACKER);
                if (tracker == null || !Boolean.TRUE.equals(dyn.call(tracker, "remoteSettled"))) {
                    return null;
                }
                Object state = null;
                try {
                    state = dyn.callOrThrow(tracker, "remoteState");
                } catch (Throwable e) {
                    // no outcome readable: settled without a state
                }
                outcome(rec, AmqpFields.disposition(dyn, state), true);
                return rec;
            } catch (Throwable e) {
                return null;
            }
        };
    }

    private static void outcome(Map<String, Object> rec, String disposition, boolean remote) {
        rec.put(DISPOSITION, disposition);
        if (remote && AmqpFields.failed(disposition)) {
            rec.put(SETTLE_ERR, disposition);
            rec.put(Spy.ERROR_TYPE, disposition);
        } else {
            rec.remove(SETTLE_ERR);
        }
    }

    /**
     * The application's own settlement after {@code settle()} or {@code disposition(state, settle)}. Both only queue
     * the change of the engine delivery on the connection's event loop, so {@code settled()} and {@code state()}
     * still read the old values at the return; what they change before they return is the tracker's settlement
     * future, completed for a settling call. So: a tracker the peer settled already gives the peer's outcome (as
     * {@link #remoteOutcome}); else a completed settlement future means the application settled first, ended without
     * error as {@code settled}; else (a disposition that does not settle) the chain stops.
     */
    static final class LocalOutcome implements SpyProcessor {
        private final Dyn dyn;
        private final SpyProcessor remote;

        LocalOutcome(Dyn dyn) {
            this.dyn = dyn;
            this.remote = remoteOutcome(dyn);
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Object tracker = rec.get(TRACKER);
                if (tracker == null) {
                    return null;
                }
                if (Boolean.TRUE.equals(dyn.call(tracker, "remoteSettled"))) {
                    return remote.process(rec);
                }
                Object future = dyn.call(tracker, "settlementFuture");
                if (future == null || !Boolean.TRUE.equals(dyn.call(future, "isDone"))) {
                    return null;
                }
                outcome(rec, AmqpFields.disposition(dyn, null), false);
                return rec;
            } catch (Throwable e) {
                return null;
            }
        }
    }

    /**
     * The tracker a send returned: {@code open} (not settled, or settled by the peer already), {@code presettled}
     * (settled here and not by the peer: an {@code AT_MOST_ONCE} sender) or nothing (no tracker). {@code settled()}
     * is read before {@code remoteSettled()}: the client settles locally only after the peer's outcome, so a tracker
     * the peer settles meanwhile is never taken for a pre-settled one.
     */
    static final class TrackerState implements SpyProcessor {
        private final Dyn dyn;

        TrackerState(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                rec.remove(TRACKER_STATE);
                Object tracker = rec.get(TRACKER);
                if (tracker == null) {
                    return rec;
                }
                boolean settled = Boolean.TRUE.equals(dyn.call(tracker, "settled"));
                boolean remote = Boolean.TRUE.equals(dyn.call(tracker, "remoteSettled"));
                rec.put(TRACKER_STATE, settled && !remote ? PRESETTLED : OPEN);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }
    }
}
