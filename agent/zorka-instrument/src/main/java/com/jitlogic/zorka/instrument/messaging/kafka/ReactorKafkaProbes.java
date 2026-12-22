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
package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.messaging.MessagingDestinations;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

/**
 * Probes of reactor-kafka 1.3.22–1.3.25 (Boot 3.0–3.5), group {@code kafka}: a {@code process} Async Span per
 * {@code ReceiverRecord}.
 *
 * <ul>
 *   <li>{@code REACTOR_KAFKA_RECORD}: on return of the {@code ReceiverRecord(ConsumerRecord, ReceiverOffset)}
 *       constructor, which only {@code receive()} and {@code receiveBatch()} run per record: begins the Async Span
 *       keyed by the {@code ReceiverOffset} argument, with the producer's context in the record headers as parent
 *       (a new trace without one), and sets its attributes.</li>
 *   <li>{@code REACTOR_KAFKA_ACK}: {@code acknowledge()} and {@code commit()} of any {@code ReceiverOffset}, at
 *       entry: ends the Span of {@code this} without error and counts {@code messaging.process.duration} once. The
 *       {@code Mono} of {@code commit()} is never touched.</li>
 * </ul>
 *
 * <p>A record never acknowledged expires after {@code tracer.async.timeout} (counted by the tracer as
 * {@code AsyncExpired}, or as {@code AsyncCollected} when the application drops the record earlier, as the key is held
 * weakly; no Span and no metric). Both Probes need the tracer: the process metric is taken at the end of the Async
 * Span.</p>
 */
final class ReactorKafkaProbes {

    static final String RECEIVER_RECORD = "reactor.kafka.receiver.ReceiverRecord";
    static final String RECEIVER_OFFSET = "reactor.kafka.receiver.ReceiverOffset";
    private static final String CONSUMER_RECORD = "org.apache.kafka.clients.consumer.ConsumerRecord";

    private static final String THIS = "THIS";
    private static final String KEY = "KEY";
    private static final String RECORD = "RECORD";

    private final ModuleContext ctx;
    private final ProbeGroup group;
    private final MessagingMetrics mm;
    private final Spy spy;
    private final Tracer tracer;

    ReactorKafkaProbes(ModuleContext ctx, ProbeGroup group, MessagingMetrics mm) {
        this.ctx = ctx;
        this.group = group;
        this.mm = mm;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
    }

    void register() {
        TracerModule tm = ctx.require(TracerModule.class);
        if (!tm.traceEnabled()) {
            ctx.log().info("Reactor Kafka Probes need the tracer (tracer = yes): not registered.");
            return;
        }
        KafkaHeadersCarrier carrier = new KafkaHeadersCarrier(ctx.dyn());

        group.add(
            spy.instrument("REACTOR_KAFKA_RECORD")
                .include(spy.byMethod(Spy.AC_PUBLIC, RECEIVER_RECORD, "<init>", null, CONSUMER_RECORD,
                    RECEIVER_OFFSET, Spy.SM_NOARGS))
                .onReturn(KafkaClientProbes.args(spy.fetchArg(RECORD, 1), spy.fetchArg(KEY, 2),
                    spy.get("TOPIC", RECORD, "topic"),
                    spy.get("PARTITION", RECORD, "partition"),
                    spy.get("OFFSET", RECORD, "offset"),
                    spy.get("HEADERS", RECORD, "headers"),
                    tracer.asyncBeginFrom(TraceTypes.MESSAGING, KEY, tm.dtraceEnabled() ? "HEADERS" : null, carrier,
                        Tracer.DFK_CONSUMER),
                    KafkaClientProbes.partitionString("PARTITION"),
                    knownOffset("OFFSET"),
                    spy.put("SYSTEM", KafkaClientProbes.SYSTEM),
                    spy.put("OPERATION", "process"),
                    tracer.asyncAttr(KEY, MessagingMetrics.SYSTEM, "SYSTEM"),
                    tracer.asyncAttr(KEY, "messaging.operation.type", "OPERATION"),
                    tracer.asyncAttr(KEY, MessagingMetrics.OPERATION, "OPERATION"),
                    tracer.asyncAttr(KEY, MessagingMetrics.DESTINATION, "TOPIC"),
                    tracer.asyncAttr(KEY, KafkaClientProbes.ATTR_PARTITION, "PARTITION"),
                    tracer.asyncAttr(KEY, KafkaClientProbes.ATTR_OFFSET, "OFFSET"),
                    new AgentAttrs(spy, tracer, KEY, ctx.agentAttrs()))),

            spy.instrument("REACTOR_KAFKA_ACK")
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, RECEIVER_OFFSET, "acknowledge", "void",
                        Spy.SM_NOARGS),
                    spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, RECEIVER_OFFSET, "commit",
                        "reactor.core.publisher.Mono", Spy.SM_NOARGS))
                .onEnter(KafkaClientProbes.args(spy.fetchArg(THIS, 0),
                    tracer.asyncGet(THIS, MessagingMetrics.SYSTEM, MessagingMetrics.SYSTEM),
                    tracer.asyncGet(THIS, MessagingMetrics.OPERATION, MessagingMetrics.OPERATION),
                    tracer.asyncGet(THIS, MessagingMetrics.DESTINATION, "NAME"),
                    tracer.asyncEnd(THIS, null),
                    KafkaClientProbes.ifEnded(),
                    MessagingDestinations.labelInto(MessagingMetrics.DESTINATION, "NAME", null, null),
                    mm.processStats(spy, Tracer.ASYNC_DURATION))));
    }

    /** The offset as a {@code Long}, or null for an unknown (negative) one: then the attribute is not set. */
    private static SpyProcessor knownOffset(final String field) {
        return rec -> {
            Object o = rec.get(field);
            if (!(o instanceof Long) || (Long) o < 0) {
                rec.put(field, null);
            }
            return rec;
        };
    }
}
