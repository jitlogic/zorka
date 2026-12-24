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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.messaging.MessagingDestinations;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Probes of kafka-clients 3.3–4.x {@code KafkaProducer} and {@code KafkaConsumer} (group {@code kafka}).
 *
 * <ul>
 *   <li>{@code KAFKA_SEND_BEGIN}: on return of the 4-argument {@code KafkaProducer$AppendCallbacks} constructor
 *       (not the 3.x synthetic bridge), which {@code doSend} runs once per record with the record actually sent:
 *       begins the publish Async Span keyed by the {@code AppendCallbacks}, sets its attributes, writes its context
 *       into the record headers and keeps the key in the per-thread send slot.</li>
 *   <li>{@code KAFKA_SEND}: {@code KafkaProducer.send} (outermost, guard {@code kafka.send}): ends the slot's Span
 *       for a synchronous failure (a returned {@code FutureFailure}, a thrown exception), which never reaches
 *       {@code onCompletion}; empties the slot on every exit.</li>
 *   <li>{@code KAFKA_SEND_ACK}: {@code AppendCallbacks.onCompletion}: partition and offset of the ack, then the end
 *       of the Span with the error passed.</li>
 *   <li>{@code KAFKA_POLL}: {@code KafkaConsumer.poll(Duration)} and {@code poll(long)} (outermost, guard
 *       {@code kafka.poll}): {@code messaging.client.operation.duration} and, per topic of the returned records,
 *       {@code messaging.client.consumed.messages}; inside a trace only, a {@code receive} Span with links to the
 *       records' trace contexts. No per-record trace.</li>
 *   <li>{@code KAFKA_COMMIT}: {@code KafkaConsumer.commitSync} (all overloads, outermost, guard
 *       {@code kafka.commit}): {@code messaging.client.operation.duration} with {@code error.type} on a throw.</li>
 * </ul>
 *
 * <p>Every end counts {@code messaging.client.operation.duration} (send to ack) and
 * {@code messaging.client.sent.messages} once per Span: a second end (abort after expiry) counts nothing. The producer
 * Probes need the tracer; with {@code tracer = no} only the consumer metrics are registered. The consumer group label
 * is read from {@code groupId} (3.3–3.6), {@code delegate.groupId} (classic consumer) or
 * {@code delegate.groupMetadata} (async consumer), and left absent when none is found.</p>
 */
final class KafkaClientProbes {

    static final String GUARD_SEND = "kafka.send";
    static final String GUARD_POLL = "kafka.poll";
    static final String GUARD_COMMIT = "kafka.commit";

    static final String SYSTEM = "kafka";

    static final String PRODUCER = "org.apache.kafka.clients.producer.KafkaProducer";
    static final String APPEND_CALLBACKS = PRODUCER + "$AppendCallbacks";
    static final String FUTURE_FAILURE = PRODUCER + "$FutureFailure";
    private static final String CALLBACK = "org.apache.kafka.clients.producer.Callback";
    private static final String INTERCEPTORS = "org.apache.kafka.clients.producer.internals.ProducerInterceptors";
    private static final String RECORD = "org.apache.kafka.clients.producer.ProducerRecord";
    private static final String METADATA = "org.apache.kafka.clients.producer.RecordMetadata";
    static final String CONSUMER = "org.apache.kafka.clients.consumer.KafkaConsumer";

    static final String ATTR_PARTITION = "messaging.destination.partition.id";
    static final String ATTR_OFFSET = "messaging.kafka.offset";

    private static final String THIS = "THIS";
    private static final String KEY = "KEY";
    private static final String ERR = "ERR";
    private static final String RECV = "RECV";
    private static final String LINKS = "LINKS";
    private static final String COUNT = "COUNT";
    private static final String TEMP = "DEST_TEMP";
    private static final String ANON = "DEST_ANON";
    private static final String ATTR_TEMPORARY = "messaging.destination.temporary";

    private final ModuleContext ctx;
    private final ProbeGroup group;
    private final MessagingMetrics mm;
    private final KafkaReplyTopics replies;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final DynView<Object> recordsField;
    private final DynView<Object> topicField;
    private final DynView<Object> headersField;
    private final DynView<KafkaMetadataView> metadataView;

    /** The publish Span key {@code KAFKA_SEND_BEGIN} made on this thread inside the current outermost {@code send}. */
    private final ThreadLocal<Object> slot = new ThreadLocal<Object>();

    KafkaClientProbes(ModuleContext ctx, ProbeGroup group, MessagingMetrics mm, KafkaReplyTopics replies) {
        this.ctx = ctx;
        this.group = group;
        this.mm = mm;
        this.replies = replies;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.recordsField = dyn.fieldView("records");
        this.topicField = dyn.fieldView("topic");
        this.headersField = dyn.fieldView("headers");
        this.metadataView = dyn.view(KafkaMetadataView.class);
    }

    /** The value of the send slot of the calling thread (tests). */
    Object slotValue() {
        return slot.get();
    }

    void register() {
        TracerModule tm = ctx.require(TracerModule.class);
        if (tm.traceEnabled()) {
            registerProducer(tm.dtraceEnabled());
        } else {
            ctx.log().info("Kafka producer Probes need the tracer (tracer = yes): only consumer metrics registered.");
        }
        registerConsumer(tm.traceEnabled(), tm.dtraceEnabled());
    }

    private void registerConsumer(boolean trace, boolean dtrace) {
        KafkaHeadersCarrier carrier = new KafkaHeadersCarrier(dyn);

        group.add(
            spy.instrument("KAFKA_POLL")
                .include(spy.byMethod(Spy.AC_PUBLIC, CONSUMER, "poll", null, "java.time.Duration", Spy.SM_NOARGS),
                    spy.byMethod(Spy.AC_PUBLIC, CONSUMER, "poll", null, "long", Spy.SM_NOARGS))
                .guard(GUARD_POLL)
                .onEnter(spy.fetchArg(THIS, 0),
                    trace ? spy.subchain(tracer.ifInTrace(), tracer.begin(TraceTypes.MESSAGING),
                        dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                        spy.put(RECV, Boolean.TRUE)) : null)
                .onReturn(spy.fetchRetVal("RET"), consumed(),
                    trace ? spy.subchain(ifReceiving(),
                        spy.put("OPERATION_TYPE", "receive"),
                        tracer.attr(MessagingMetrics.SYSTEM, MessagingMetrics.SYSTEM),
                        tracer.attr("messaging.operation.type", "OPERATION_TYPE"),
                        tracer.attr(MessagingMetrics.OPERATION, MessagingMetrics.OPERATION),
                        tracer.attr("messaging.batch.message_count", COUNT),
                        tracer.attr(MessagingMetrics.GROUP, MessagingMetrics.GROUP),
                        recordHeaders(),
                        tracer.linkFrom(LINKS, carrier)) : null)
                .onError(spy.fetchError(ERR), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
                .onSubmit(consumerLabels("poll"), mm.operationStats(spy, "T")),

            spy.instrument("KAFKA_COMMIT")
                .include(spy.byMethod(Spy.AC_PUBLIC, CONSUMER, "commitSync", "void"))
                .guard(GUARD_COMMIT)
                .onEnter(spy.fetchArg(THIS, 0))
                .onError(spy.fetchError(ERR), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
                .onSubmit(consumerLabels("commit"), mm.operationStats(spy, "T")));
    }

    /** The consumer group of the {@code KafkaConsumer} in {@code THIS}, or null. */
    private String groupOf(Object consumer) {
        Object g = dyn.get(consumer, ".groupId");
        if (g == null) {
            Object delegate = dyn.get(consumer, ".delegate");
            if (delegate != null) {
                g = dyn.get(delegate, ".groupId");
                if (g == null) {
                    Object ref = dyn.get(delegate, ".groupMetadata");
                    Object md = unwrap(ref instanceof AtomicReference ? ((AtomicReference<?>) ref).get() : null);
                    g = md != null ? dyn.get(md, ".groupId") : null;
                }
            }
        }
        g = unwrap(g);
        return g instanceof String ? (String) g : null;
    }

    private static Object unwrap(Object o) {
        return o instanceof Optional ? ((Optional<?>) o).orElse(null) : o;
    }

    /** System, operation and group labels of a consumer call (once per record). */
    private SpyProcessor consumerLabels(final String operation) {
        return rec -> {
            try {
                rec.put(MessagingMetrics.SYSTEM, SYSTEM);
                rec.put(MessagingMetrics.OPERATION, operation);
                if (!rec.containsKey(MessagingMetrics.GROUP)) {
                    rec.put(MessagingMetrics.GROUP, groupOf(rec.get(THIS)));
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * Return of {@code poll}: the labels, the record count ({@code COUNT}) and, per topic of non-empty records,
     * {@code messaging.client.consumed.messages}.
     */
    private SpyProcessor consumed() {
        final SpyProcessor labels = consumerLabels("poll");
        return rec -> {
            labels.process(rec);
            rec.put(COUNT, 0);
            try {
                Object records = recordsField.of(rec.get("RET"));
                if (!(records instanceof Map) || ((Map<?, ?>) records).isEmpty()) {
                    return rec;
                }
                Object group = rec.get(MessagingMetrics.GROUP);
                int total = 0;
                for (Map.Entry<?, ?> e : ((Map<?, ?>) records).entrySet()) {
                    Object recs = e.getValue();
                    int n = recs instanceof Collection ? ((Collection<?>) recs).size() : 0;
                    Object topic = n > 0 ? topicField.of(e.getKey()) : null;
                    if (topic instanceof String) {
                        String label = MessagingDestinations.label((String) topic, replies.isReply((String) topic), false);
                        mm.consumed().add(n, SYSTEM, "poll", label, (String) group);
                    }
                    total += n;
                }
                rec.put(COUNT, total);
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /** Passes only a {@code poll} that began a {@code receive} Span. */
    private static SpyProcessor ifReceiving() {
        return rec -> Boolean.TRUE.equals(rec.get(RECV)) ? rec : null;
    }

    /** {@code LINKS}: the headers of every returned record, in an array of the agent's own. */
    private SpyProcessor recordHeaders() {
        return rec -> {
            List<Object> headers = new ArrayList<Object>();
            try {
                Object records = recordsField.of(rec.get("RET"));
                if (records instanceof Map) {
                    for (Object recs : ((Map<?, ?>) records).values()) {
                        if (recs instanceof Collection) {
                            for (Object r : (Collection<?>) recs) {
                                Object h = headersField.of(r);
                                if (h != null) {
                                    headers.add(h);
                                }
                            }
                        }
                    }
                }
            } catch (RuntimeException e) {
                // never into the application: the headers read so far
            }
            rec.put(LINKS, headers.toArray());
            return rec;
        };
    }

    private void registerProducer(boolean dtrace) {
        KafkaHeadersCarrier carrier = new KafkaHeadersCarrier(dyn);
        Map<String, String> agentAttrs = ctx.agentAttrs();

        group.add(
            spy.instrument("KAFKA_SEND_BEGIN")
                .include(spy.byMethod(0, APPEND_CALLBACKS, "<init>", null, PRODUCER, CALLBACK, INTERCEPTORS, RECORD,
                    Spy.SM_NOARGS))
                .onReturn(args(spy.fetchArg(THIS, 0), spy.fetchArg("PRODUCER", 1),
                    spy.fetchArg("RECORD", 4),
                    tracer.asyncBegin(TraceTypes.MESSAGING, THIS),
                    spy.get("TOPIC", "RECORD", "topic"),
                    spy.get("PARTITION", "RECORD", "partition"),
                    spy.get("HEADERS", "RECORD", "headers"),
                    spy.get("CLIENT_ID", "PRODUCER", "clientId"),
                    partitionString("PARTITION"),
                    spy.put("SYSTEM", SYSTEM),
                    spy.put("OPERATION", "send"),
                    tracer.asyncAttr(THIS, MessagingMetrics.SYSTEM, "SYSTEM"),
                    tracer.asyncAttr(THIS, "messaging.operation.type", "OPERATION"),
                    tracer.asyncAttr(THIS, MessagingMetrics.OPERATION, "OPERATION"),
                    tracer.asyncAttr(THIS, MessagingMetrics.DESTINATION, "TOPIC"),
                    replyFlag(),
                    tracer.asyncAttr(THIS, ATTR_TEMPORARY, TEMP),
                    tracer.asyncAttr(THIS, ATTR_PARTITION, "PARTITION"),
                    tracer.asyncAttr(THIS, "messaging.client.id", "CLIENT_ID"),
                    new AgentAttrs(spy, tracer, THIS, agentAttrs),
                    tracer.asyncInject(THIS, Tracer.DFK_PRODUCER, dtrace ? "HEADERS" : null, carrier),
                    keepInSlot())),

            spy.instrument("KAFKA_SEND")
                .include(spy.byMethod(Spy.AC_PUBLIC, PRODUCER, "send", null, RECORD, Spy.SM_NOARGS),
                    spy.byMethod(Spy.AC_PUBLIC, PRODUCER, "send", null, RECORD, CALLBACK, Spy.SM_NOARGS))
                .guard(GUARD_SEND)
                .onEnter(takeSlot())
                .onReturn(args(spy.fetchRetVal("RET"), sendReturned(), ifSendFailed(),
                    terminal(KEY)))
                .onError(args(spy.fetchError(ERR), sendThrew(), ifSendFailed(), terminal(KEY))),

            spy.instrument("KAFKA_SEND_ACK")
                .include(spy.byMethod(0, APPEND_CALLBACKS, "onCompletion", "void", METADATA, "java.lang.Exception",
                    Spy.SM_NOARGS))
                .onEnter(args(spy.fetchArg(THIS, 0), spy.fetchArg("META", 1), spy.fetchArg(ERR, 2),
                    ackAttrs(), terminal(THIS))));
    }

    /**
     * The end of the publish Span of {@code key} with the error in {@code ERR}: {@code error.type}, the metric labels
     * from the Span, the end, and both metrics only for the call that ended the Span.
     */
    private SpyDefArg[] terminal(String key) {
        return new SpyDefArg[]{
            errorType(),
            tracer.asyncAttr(key, "error.type", Spy.ERROR_TYPE),
            tracer.asyncGet(key, MessagingMetrics.SYSTEM, MessagingMetrics.SYSTEM),
            tracer.asyncGet(key, MessagingMetrics.OPERATION, MessagingMetrics.OPERATION),
            tracer.asyncGet(key, MessagingMetrics.DESTINATION, MessagingMetrics.DESTINATION),
            tracer.asyncGet(key, ATTR_TEMPORARY, TEMP),
            MessagingDestinations.labelInto(MessagingMetrics.DESTINATION, MessagingMetrics.DESTINATION, TEMP, ANON),
            tracer.asyncEnd(key, ERR),
            ifEnded(),
            mm.operationStats(spy, Tracer.ASYNC_DURATION),
            mm.countSent(spy)};
    }

    /** {@link Spy#ERROR_TYPE}: the class name of a {@code Throwable} in {@code ERR}, unless set already. */
    private static SpyProcessor errorType() {
        return rec -> {
            Object e = rec.get(ERR);
            if (e instanceof Throwable && rec.get(Spy.ERROR_TYPE) == null) {
                rec.put(Spy.ERROR_TYPE, e.getClass().getName());
            }
            return rec;
        };
    }

    /** Passes only the call that ended an open Async Span. */
    static SpyProcessor ifEnded() {
        return rec -> rec.get(Tracer.ASYNC_DURATION) != null ? rec : null;
    }

    /** {@code DEST_TEMP}: true when the record's topic is a reply topic, else absent. */
    private SpyProcessor replyFlag() {
        return rec -> {
            Object topic = rec.get("TOPIC");
            if (topic instanceof String && replies.isReply((String) topic)) {
                rec.put(TEMP, Boolean.TRUE);
            }
            return rec;
        };
    }

    /** The record's partition ({@code Integer}, null when the partitioner picks one) as a string. */
    static SpyProcessor partitionString(final String field) {
        return rec -> {
            Object p = rec.get(field);
            rec.put(field, p instanceof Integer && (Integer) p >= 0 ? p.toString() : null);
            return rec;
        };
    }

    /** Flattens processors and arrays of them into the arguments of one stage. */
    static SpyDefArg[] args(Object... parts) {
        List<SpyDefArg> ret = new ArrayList<SpyDefArg>();
        for (Object p : parts) {
            if (p instanceof SpyDefArg[]) {
                ret.addAll(Arrays.asList((SpyDefArg[]) p));
            } else {
                ret.add((SpyDefArg) p);
            }
        }
        return ret.toArray(new SpyDefArg[0]);
    }

    /**
     * Keeps the key in the slot only while the slot is empty: the first {@code AppendCallbacks} of the outermost
     * {@code send} wins. A {@code send} nested in its synchronous failure path (a callback or interceptor that sends)
     * is under guard {@code kafka.send}, so it never takes or releases the slot, and its key must not replace the
     * outer one.
     */
    private SpyProcessor keepInSlot() {
        return rec -> {
            Object key = rec.get(THIS);
            if (key != null && slot.get() == null) {
                slot.set(key);
            }
            return rec;
        };
    }

    /** At the entry of the outermost {@code send}: empties the slot. */
    private SpyProcessor takeSlot() {
        return rec -> {
            slot.remove();
            return rec;
        };
    }

    /** Moves the slot's key into {@code KEY} and empties the slot. */
    private void releaseSlot(Map<String, Object> rec) {
        rec.put(KEY, slot.get());
        slot.remove();
    }

    /** Return of {@code send}: {@code ERR} is the cause of a returned {@code FutureFailure}'s exception. */
    private SpyProcessor sendReturned() {
        return rec -> {
            releaseSlot(rec);
            Object ret = rec.get("RET");
            if (ret != null && FUTURE_FAILURE.equals(ret.getClass().getName())) {
                Object ex = dyn.field(ret, "exception");
                if (ex instanceof Throwable) {
                    Throwable cause = ((Throwable) ex).getCause();
                    rec.put(ERR, cause != null ? cause : ex);
                }
            }
            return rec;
        };
    }

    /** Error of {@code send}: the thrown error is in {@code ERR} already. */
    private SpyProcessor sendThrew() {
        return rec -> {
            releaseSlot(rec);
            return rec;
        };
    }

    private static SpyProcessor ifSendFailed() {
        return rec -> rec.get(ERR) != null && rec.get(KEY) != null ? rec : null;
    }

    /** Offset of the ack and, when the record named none, its partition (both only when ≥ 0). */
    private SpyProcessor ackAttrs() {
        return rec -> {
            Object key = rec.get(THIS);
            Object meta = rec.get("META");
            if (key == null || meta == null) {
                return rec;
            }
            try {
                KafkaMetadataView m = metadataView.of(meta);
                Object offset = m.offset();
                if (offset instanceof Long && (Long) offset >= 0) {
                    tracer.asyncSpanAttr(key, ATTR_OFFSET, offset);
                }
                Object partition = m.partition();
                if (partition instanceof Integer && (Integer) partition >= 0
                    && tracer.asyncSpanGet(key, ATTR_PARTITION) == null) {
                    tracer.asyncSpanAttr(key, ATTR_PARTITION, partition.toString());
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }
}
