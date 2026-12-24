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
package com.jitlogic.zorka.instrument.messaging.pulsar;

import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.ARG;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.CB;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.CONSUMER;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.ERR;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.MSG;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.MSGS;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.PARTITION;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.RET;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.SYSTEM;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarFields.THIS;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarProbeKit.CONSUMER_TYPE;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarProbeKit.MESSAGE_LISTENER;
import static com.jitlogic.zorka.instrument.messaging.pulsar.PulsarProbeKit.MESSAGE_TYPE;

/**
 * The pulsar-client Probes of {@code messaging/pulsar}:
 * <ul>
 *   <li>{@code PULSAR_SEND}: {@code ProducerImpl.sendAsync(Message, SendCallback)}, once per message on every send
 *       path: a {@code send} Async Span keyed by the client's own callback, its context written into the message
 *       properties before the metadata is serialized.</li>
 *   <li>{@code PULSAR_SEND_COMPLETE}: the public {@code sendComplete} of every {@code SendCallback} (3.1
 *       {@code (Exception)}, 4.x/5.0 {@code (Throwable, OpSendMsgStats)}), the one end of every completion path
 *       (receipt, timeout, connection loss, failures): ends the Async Spans of the callback and of the batch chain
 *       behind it, each with the error, its duration and the sent count.</li>
 *   <li>{@code PULSAR_LISTENER}: {@code MessageListener.received(Consumer, Message)}: a {@code process} root per
 *       message.</li>
 *   <li>{@code PULSAR_RECEIVE}: {@code Consumer.receive()}, {@code receive(int, TimeUnit)}, {@code batchReceive()},
 *       only inside a trace: a {@code receive} Span linked to the received messages.</li>
 *   <li>{@code PULSAR_NACK}: every {@code Consumer.negativeAcknowledge}: the nack counter (outermost call).</li>
 * </ul>
 * The callback, the future and the message are never wrapped or replaced: the callback is only a key.
 */
final class PulsarClientProbes {

    private static final String PRODUCER_IMPL = "org.apache.pulsar.client.impl.ProducerImpl";
    private static final String SEND_CALLBACK = "org.apache.pulsar.client.impl.SendCallback";
    private static final String OP_SEND_MSG_STATS = "org.apache.pulsar.client.impl.OpSendMsgStats";
    private static final String DEFAULT_SEND_CALLBACK =
        "org.apache.pulsar.client.impl.ProducerImpl$DefaultSendMessageCallback";
    private static final String MESSAGES_TYPE = "org.apache.pulsar.client.api.Messages";
    private static final String MESSAGE_ID_TYPE = "org.apache.pulsar.client.api.MessageId";

    private final PulsarProbeKit k;

    PulsarClientProbes(PulsarProbeKit kit) {
        this.k = kit;
    }

    void register(ProbeGroup group) {
        Spy spy = k.spy;
        group.add(k.listener("PULSAR_LISTENER", false,
            spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, MESSAGE_LISTENER, "received", "void", CONSUMER_TYPE,
                MESSAGE_TYPE, Spy.SM_NOARGS)));
        group.add(spy.instrument("PULSAR_NACK")
            .include(nack(MESSAGE_TYPE), nack(MESSAGE_ID_TYPE), nack(MESSAGES_TYPE))
            .guard(PulsarProbeKit.GUARD_NACK)
            .onEnter(spy.fetchArg(CONSUMER, 0), spy.fetchArg(ARG, 1),
                new PulsarProcessors.Nack(k.dyn, k.nacked)));
        if (k.trace) {
            group.add(send(), sendComplete(), receive());
        }
    }

    private SpyMatcher nack(String argType) {
        return k.spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, CONSUMER_TYPE, "negativeAcknowledge", "void", argType,
            Spy.SM_NOARGS);
    }

    private SpyDefinition send() {
        Spy spy = k.spy;
        Tracer tracer = k.tracer;
        return spy.instrument("PULSAR_SEND")
            .include(spy.byMethod(Spy.AC_PUBLIC, PRODUCER_IMPL, "sendAsync", "void", MESSAGE_TYPE, SEND_CALLBACK,
                Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(MSG, 1), spy.fetchArg(CB, 2),
                tracer.asyncBegin(TraceTypes.MESSAGING, CB),
                spy.put(MessagingMetrics.SYSTEM, SYSTEM),
                spy.put(MessagingMetrics.OPERATION, "send"),
                new PulsarProcessors.ProducerTopic(k.dyn),
                tracer.asyncAttr(CB, "messaging.system", MessagingMetrics.SYSTEM),
                tracer.asyncAttr(CB, "messaging.operation.type", MessagingMetrics.OPERATION),
                tracer.asyncAttr(CB, "messaging.operation.name", MessagingMetrics.OPERATION),
                tracer.asyncAttr(CB, "messaging.destination.name", MessagingMetrics.DESTINATION),
                tracer.asyncAttr(CB, PulsarFields.ATTR_PARTITION, PARTITION),
                new AgentAttrs(spy, tracer, CB, k.ctx.agentAttrs()),
                tracer.asyncInject(CB, Tracer.DFK_PRODUCER, k.dtrace ? MSG : null, PulsarCarrier.producer(k.dyn)));
    }

    /**
     * Per callback of a completed chain: error type on the Span, the labels back from the Span, the end, and only when
     * this call ended the Span its duration and the sent message (with {@code error.type} for a failed send). On 4.0/4.1
     * the public completion delegates to the private one 4.2 calls directly; the inner call finds the chain already
     * ended and adds nothing. No re-entry guard: the completion of another send nested in this one (a send failing
     * synchronously in a continuation) ends its own Span.
     */
    private SpyDefinition sendComplete() {
        Spy spy = k.spy;
        Tracer tracer = k.tracer;
        SpyProcessor perCallback = spy.subchain(
            tracer.asyncAttr(CB, "error.type", Spy.ERROR_TYPE),
            tracer.asyncGet(CB, "messaging.system", MessagingMetrics.SYSTEM),
            tracer.asyncGet(CB, "messaging.operation.name", MessagingMetrics.OPERATION),
            tracer.asyncGet(CB, "messaging.destination.name", MessagingMetrics.DESTINATION),
            tracer.asyncEnd(CB, ERR),
            spy.vcmp(Tracer.ASYNC_DURATION, "!=", null),
            k.metrics.operationStats(spy, Tracer.ASYNC_DURATION),
            k.metrics.countSent(spy));
        return spy.instrument("PULSAR_SEND_COMPLETE")
            .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, SEND_CALLBACK, "sendComplete", "void",
                    "java.lang.Exception", Spy.SM_NOARGS),
                spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, SEND_CALLBACK, "sendComplete", "void",
                    "java.lang.Throwable", OP_SEND_MSG_STATS, Spy.SM_NOARGS),
                // 4.2 completes its own callbacks through this private method, not through the interface
                spy.byMethod(0, DEFAULT_SEND_CALLBACK, "sendComplete", "void", "java.lang.Throwable", Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(ERR, 1),
                new PulsarProcessors.SendChainEnd(k.dyn, perCallback));
    }

    private SpyDefinition receive() {
        Spy spy = k.spy;
        Tracer tracer = k.tracer;
        return spy.instrument("PULSAR_RECEIVE")
            .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, CONSUMER_TYPE, "receive", MESSAGE_TYPE, Spy.SM_NOARGS),
                spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, CONSUMER_TYPE, "receive", MESSAGE_TYPE, "int",
                    "java.util.concurrent.TimeUnit", Spy.SM_NOARGS),
                spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, CONSUMER_TYPE, "batchReceive", MESSAGES_TYPE,
                    Spy.SM_NOARGS))
            .guard(PulsarProbeKit.GUARD_RECEIVE)
            .onEnter(spy.fetchArg(CONSUMER, 0),
                tracer.ifInTrace(),
                k.begin("receive"),
                k.dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null)
            .onReturn(spy.fetchRetVal(RET),
                new PulsarProcessors.ConsumerFields(k.dyn, PulsarProcessors.Source.RESULT, false),
                k.consumerAttrs(),
                tracer.linkFrom(MSGS, k.consumerCarrier),
                new PulsarProcessors.Redelivered(k.dyn, k.redelivered),
                new PulsarProcessors.CountConsumed(k.metrics.consumed()))
            .onError(spy.fetchError(ERR), spy.subchain(k.errorChain()));
    }
}
