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

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.messaging.MessagingDestinations;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * spring-kafka listener Probes (group {@code kafka}), on the container's private {@code ListenerConsumer} (the
 * public {@code MessageListener.onMessage} runs outside the error handler, so the dead-letter publish and the
 * outcome of an attempt would fall outside the trace).
 *
 * <ul>
 *   <li>{@code SPRING_KAFKA_RECORD}: {@code doInvokeRecordListener(ConsumerRecord, Iterator)} (guard
 *       {@code kafka.process}): a {@code process} root per delivery of a record, parented from the record's trace
 *       headers ({@code span.kind=consumer}), with {@code messaging.kafka.delivery_attempt}; ends with
 *       {@code messaging.process.duration} and, for a failed attempt, {@code failed_attempts}.</li>
 *   <li>{@code SPRING_KAFKA_RECORD_FAIL}: {@code invokeOnMessage(ConsumerRecord)} on error: the listener's failure
 *       ({@code error.type} = root cause, error mark) and the outcome slot of the root.</li>
 *   <li>{@code SPRING_KAFKA_BATCH}, {@code SPRING_KAFKA_BATCH_FAIL}: the same for {@code doInvokeBatchListener} and
 *       {@code invokeBatchOnMessage}: one root per batch without parent and a link per record.</li>
 *   <li>{@code SPRING_KAFKA_DLT}: {@code DeadLetterPublishingRecoverer.accept}: {@code messaging.kafka.dead_letter}
 *       on the current Span and {@code dlt.messages}.</li>
 *   <li>{@code SPRING_KAFKA_REQUEST}: {@code ReplyingKafkaTemplate.sendAndReceive(ProducerRecord, Duration)} at
 *       return: the request's reply topic goes into {@link KafkaReplyTopics}.</li>
 * </ul>
 *
 * <p>The {@code _FAIL} and {@code _DLT} Probes pass the outcome to their root through a per-thread {@link Outcome}
 * that the root resets at entry and clears at its end, so the root counts everything once with the labels it holds.
 * With {@code tracer = no} all six Probes register (metrics, attempts and reply topics only).</p>
 */
final class SpringKafkaProbes {

    static final String GUARD_PROCESS = "kafka.process";

    static final String LISTENER_CONSUMER =
        "org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer";
    static final String DLT_RECOVERER = "org.springframework.kafka.listener.DeadLetterPublishingRecoverer";
    static final String REPLYING_TEMPLATE = "org.springframework.kafka.requestreply.ReplyingKafkaTemplate";
    private static final String CONSUMER_RECORD = "org.apache.kafka.clients.consumer.ConsumerRecord";
    private static final String CONSUMER_RECORDS = "org.apache.kafka.clients.consumer.ConsumerRecords";
    private static final String KAFKA_CONSUMER = "org.apache.kafka.clients.consumer.Consumer";
    private static final String PRODUCER_RECORD = "org.apache.kafka.clients.producer.ProducerRecord";

    static final String REPLY_TOPIC_HEADER = "kafka_replyTopic";
    private static final String OPERATION = "process";
    private static final String ERROR_TYPE_ATTR = "error.type";
    static final String ATTR_ATTEMPT = "messaging.kafka.delivery_attempt";
    static final String ATTR_DEAD_LETTER = "messaging.kafka.dead_letter";
    private static final String ATTR_TEMPORARY = "messaging.destination.temporary";

    /** Most root-cause steps followed. */
    private static final int MAX_CAUSES = 16;
    /** Most records read out of one batch. */
    private static final int MAX_BATCH = 100000;

    private static final String THIS = "THIS";
    private static final String RECORD = "RECORD";
    private static final String RECORDS = "RECORDS";
    private static final String LIST = "LIST";
    private static final String EXC = "EXC";
    private static final String ERR = "ERR";
    private static final String TOPIC = "TOPIC";
    private static final String PARTITION = "PARTITION";
    private static final String OFFSET = "OFFSET";
    private static final String ATTEMPT = "ATTEMPT";
    private static final String ATTEMPT_KEY = "ATTEMPT_KEY";
    private static final String TEMP = "DEST_TEMP";
    private static final String COUNT = "COUNT";
    private static final String LINKS = "LINKS";
    private static final String DEAD = "DEAD";

    private final ModuleContext ctx;
    private final ProbeGroup group;
    private final MessagingMetrics mm;
    private final KafkaReplyTopics replies;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final KafkaHeadersCarrier carrier;
    private final KafkaAttempts attempts = new KafkaAttempts();
    private final CounterMetric failedAttempts;
    private final CounterMetric dltMessages;
    private final ThreadLocal<Outcome> outcome = new ThreadLocal<Outcome>() {
        @Override
        protected Outcome initialValue() {
            return new Outcome();
        }
    };

    /** Spans (tracer on). */
    private boolean trace;
    /** Trace context propagation (tracer and distributed tracing on). */
    private boolean dtrace;
    private int dtraceInputFlags;
    private long traceTime;

    SpringKafkaProbes(ModuleContext ctx, ProbeGroup group, MessagingMetrics mm, KafkaReplyTopics replies) {
        this.ctx = ctx;
        this.group = group;
        this.mm = mm;
        this.replies = replies;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.carrier = new KafkaHeadersCarrier(dyn);
        this.failedAttempts = group.metrics().counter("messaging.kafka.listener.failed_attempts", "{attempt}",
            "messaging.kafka.failed_attempts", MessagingMetrics.DESTINATION, MessagingMetrics.GROUP, ERROR_TYPE_ATTR);
        this.dltMessages = group.metrics().counter("messaging.kafka.dlt.messages", "{message}",
            "messaging.kafka.dlt", MessagingMetrics.DESTINATION, MessagingMetrics.GROUP, ERROR_TYPE_ATTR);
    }

    /** The outcome slot of the calling thread (tests). */
    boolean slotActive() {
        return outcome.get().active;
    }

    /** The attempts kept (tests). */
    KafkaAttempts attempts() {
        return attempts;
    }

    void register() {
        TracerModule tm = ctx.require(TracerModule.class);
        trace = tm.traceEnabled();
        dtrace = trace && tm.dtraceEnabled();
        dtraceInputFlags = tm.dtraceInputFlags();
        traceTime = tm.minTraceTime();

        group.add(
            root("SPRING_KAFKA_RECORD", false,
                spy.byMethod(0, LISTENER_CONSUMER, "doInvokeRecordListener", null, CONSUMER_RECORD,
                    "java.util.Iterator", Spy.SM_NOARGS)),
            fail("SPRING_KAFKA_RECORD_FAIL",
                spy.byMethod(0, LISTENER_CONSUMER, "invokeOnMessage", null, CONSUMER_RECORD, Spy.SM_NOARGS)),
            root("SPRING_KAFKA_BATCH", true,
                spy.byMethod(0, LISTENER_CONSUMER, "doInvokeBatchListener", null, CONSUMER_RECORDS,
                    "java.util.List", Spy.SM_NOARGS)),
            fail("SPRING_KAFKA_BATCH_FAIL",
                spy.byMethod(0, LISTENER_CONSUMER, "invokeBatchOnMessage", null, CONSUMER_RECORDS,
                    "java.util.List", Spy.SM_NOARGS)),
            spy.instrument("SPRING_KAFKA_DLT")
                .include(spy.byMethod(Spy.AC_PUBLIC, DLT_RECOVERER, "accept", null, CONSUMER_RECORD, KAFKA_CONSUMER,
                    "java.lang.Exception", Spy.SM_NOARGS))
                .onEnter(spy.fetchArg(RECORD, 1))
                .onReturn(new DltReturn(), spy.put(DEAD, Boolean.TRUE),
                    trace ? tracer.attr(ATTR_DEAD_LETTER, DEAD) : null)
                .onError(spy.fetchError(ERR), new DltError()),
            spy.instrument("SPRING_KAFKA_REQUEST")
                .include(spy.byMethod(Spy.AC_PUBLIC, REPLYING_TEMPLATE, "sendAndReceive", null, PRODUCER_RECORD,
                    "java.time.Duration", Spy.SM_NOARGS))
                .onEnter(spy.fetchArg(RECORD, 1))
                .onReturn(new RegisterRequest()));
    }

    // ---- the Probes ----

    /**
     * The root of a delivery: {@code process} Span (tracer) and metrics. A batch has no parent and a link per
     * record; a record continues the trace context in its headers.
     */
    private SpyDefinition root(String name, boolean batch, com.jitlogic.zorka.api.SpyMatcher matcher) {
        return spy.instrument(name)
            .include(matcher)
            .guard(GUARD_PROCESS)
            .onEnter(args(spy.fetchArg(THIS, 0), spy.fetchArg(batch ? RECORDS : RECORD, 1),
                batch ? spy.fetchArg(LIST, 2) : null,
                begin(),
                batch ? new BatchEntry() : new RecordEntry(),
                destinationAttrs(),
                trace ? tracer.attr("messaging.consumer.group.name", MessagingMetrics.GROUP) : null,
                trace && !batch ? spy.subchain(
                    tracer.attr("messaging.destination.partition.id", PARTITION),
                    tracer.attr("messaging.kafka.offset", OFFSET),
                    tracer.attr(ATTR_ATTEMPT, ATTEMPT)) : null,
                trace && batch ? tracer.attr("messaging.batch.message_count", COUNT) : null,
                dtrace ? tracer.dtraceInput(dtraceInputFlags, Tracer.DFK_CONSUMER) : null,
                trace && batch ? tracer.linkFrom(LINKS, carrier) : null))
            .onReturn(new RootEnd(false))
            .onError(args(spy.fetchError(ERR), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"),
                trace ? tracer.attr(ERROR_TYPE_ATTR, Spy.ERROR_TYPE) : null,
                trace ? tracer.markError() : null,
                new RootEnd(true)))
            .onSubmit(mm.processStats(spy, "T"));
    }

    /** The failure of the listener inside a root: its outcome and, with the tracer, the error mark of the root. */
    private SpyDefinition fail(String name, com.jitlogic.zorka.api.SpyMatcher matcher) {
        return spy.instrument(name)
            .include(matcher)
            .onError(args(spy.fetchError(ERR), new Failure(),
                trace ? tracer.attr(ERROR_TYPE_ATTR, Spy.ERROR_TYPE) : null,
                trace ? tracer.markError() : null));
    }

    private SpyProcessor begin() {
        return spy.subchain(
            trace ? tracer.begin(TraceTypes.MESSAGING, traceTime) : null,
            trace ? tracer.formatAttrs(ctx.agentAttrs(), "messaging.system", KafkaClientProbes.SYSTEM,
                "messaging.operation.type", OPERATION, "messaging.operation.name", OPERATION) : null,
            spy.put(MessagingMetrics.SYSTEM, KafkaClientProbes.SYSTEM),
            spy.put(MessagingMetrics.OPERATION, OPERATION));
    }

    /** {@code messaging.destination.name} (the real name) and {@code .temporary} of a reply topic. */
    private SpyProcessor destinationAttrs() {
        return trace ? spy.subchain(tracer.attr("messaging.destination.name", TOPIC),
            tracer.attr(ATTR_TEMPORARY, TEMP)) : null;
    }

    private static SpyDefArg[] args(Object... parts) {
        return KafkaClientProbes.args(parts);
    }

    // ---- the per-thread outcome ----

    /** What the {@code _FAIL} and {@code _DLT} Probes tell their root; one per thread, reset by the root. */
    static final class Outcome {
        boolean active;
        boolean failed;
        boolean recovered;
        String errorType;
        String group;
        String attemptKey;

        void reset(String group, String attemptKey) {
            this.active = true;
            this.failed = false;
            this.recovered = false;
            this.errorType = null;
            this.group = group;
            this.attemptKey = attemptKey;
        }

        void clear() {
            active = false;
            failed = false;
            recovered = false;
            errorType = null;
            group = null;
            attemptKey = null;
        }
    }

    /** The class name of the root cause of {@code t}: follows {@code getCause} up to {@link #MAX_CAUSES} steps. */
    static String rootCause(Throwable t) {
        Throwable c = t;
        try {
            for (int i = 0; i < MAX_CAUSES; i++) {
                Throwable n = c.getCause();
                if (n == null || n == c) {
                    break;
                }
                c = n;
            }
        } catch (Throwable e) {
            // the cause found so far
        }
        return c.getClass().getName();
    }

    private static String string(Object o) {
        return o instanceof String ? (String) o : null;
    }

    private String label(String topic) {
        return MessagingDestinations.label(topic, replies.isReply(topic), false);
    }

    // ---- processors; none throws into the application ----

    /** The consumer group of the container's {@code ListenerConsumer} in {@code THIS}. */
    private String groupOf(Object listenerConsumer) {
        return string(dyn.field(listenerConsumer, "consumerGroupId"));
    }

    /** Reads the reply topic header of a record's headers (or a view of them) into the registry. */
    private void registerReplyTopic(Object headers) {
        if (headers != null) {
            replies.register(carrier.get(headers, REPLY_TOPIC_HEADER));
        }
    }

    /** Fields of a delivered record; the outcome slot of the root, the attempt. */
    private final class RecordEntry implements SpyProcessor {
        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            String group = null;
            try {
                group = groupOf(rec.get(THIS));
                if (group != null) {
                    rec.put(MessagingMetrics.GROUP, group);
                }
            } catch (Throwable e) {
                // never into the application
            }
            String key = null;
            try {
                Object r = rec.get(RECORD);
                KafkaRecordView v = r != null ? dyn.as(KafkaRecordView.class, r) : null;
                if (v != null) {
                    String topic = v.topic();
                    long offset = v.offset();
                    int partition = v.partition();
                    KafkaHeadersView headers = dyn.as(KafkaHeadersView.class, v.headers());
                    registerReplyTopic(headers);
                    if (dtrace && headers != null) {
                        contextHeaders(rec, headers);
                    }
                    if (topic != null) {
                        rec.put(TOPIC, topic);
                        rec.put(MessagingMetrics.DESTINATION, label(topic));
                        if (replies.isReply(topic)) {
                            rec.put(TEMP, Boolean.TRUE);
                        }
                    }
                    rec.put(PARTITION, Integer.toString(partition));
                    rec.put(OFFSET, offset);
                    key = KafkaAttempts.key(group, topic, Integer.toString(partition), offset);
                    rec.put(ATTEMPT, attempts.attempt(key));
                }
            } catch (Throwable e) {
                // never into the application
            }
            outcome.get().reset(group, key);
            return rec;
        }
    }

    /** Fields of a delivered batch: the group, the count, a uniform topic and the records' headers (links). */
    private final class BatchEntry implements SpyProcessor {
        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            String group = null;
            try {
                group = groupOf(rec.get(THIS));
                if (group != null) {
                    rec.put(MessagingMetrics.GROUP, group);
                }
            } catch (Throwable e) {
                // never into the application
            }
            List<Object> headers = new ArrayList<Object>();
            int count = 0;
            String topic = null;
            boolean uniform = true;
            try {
                Object src = rec.get(LIST) != null ? rec.get(LIST) : rec.get(RECORDS);
                if (src instanceof Iterable) {
                    for (Object o : (Iterable<?>) src) {
                        if (o == null || count >= MAX_BATCH) {
                            continue;
                        }
                        KafkaRecordView v;
                        try {
                            v = dyn.as(KafkaRecordView.class, o);
                            String t = v.topic();
                            if (count == 0) {
                                topic = t;
                            } else if (t == null || !t.equals(topic)) {
                                uniform = false;
                            }
                            Object h = v.headers();
                            if (h != null) {
                                headers.add(h);
                                registerReplyTopic(h);
                            }
                        } catch (Throwable e) {
                            uniform = false;
                        }
                        count++;
                    }
                }
            } catch (Throwable e) {
                // what was read so far
            }
            rec.put(COUNT, count);
            rec.put(LINKS, headers.toArray());
            if (uniform && topic != null) {
                rec.put(TOPIC, topic);
                rec.put(MessagingMetrics.DESTINATION, label(topic));
                if (replies.isReply(topic)) {
                    rec.put(TEMP, Boolean.TRUE);
                }
            }
            outcome.get().reset(group, null);
            return rec;
        }
    }

    /** The trace context headers of a record into the record's fields, for {@code dtraceInput}. */
    private void contextHeaders(Map<String, Object> rec, KafkaHeadersView headers) {
        for (String name : Tracer.CTX_HEADERS) {
            String v = carrier.get(headers, name);
            if (v != null) {
                rec.put(name, v);
            }
        }
    }

    /** End of a root: reads and clears the outcome, counts a failed attempt, keeps or drops the attempt entry. */
    private final class RootEnd implements SpyProcessor {
        private final boolean error;

        RootEnd(boolean error) {
            this.error = error;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            Outcome o = outcome.get();
            try {
                boolean failed = o.failed || error;
                String type = o.errorType != null ? o.errorType : string(rec.get(Spy.ERROR_TYPE));
                if (failed) {
                    if (type != null) {
                        rec.put(Spy.ERROR_TYPE, type);
                    }
                    spy.markError(rec);
                    failedAttempts.add(1, string(rec.get(MessagingMetrics.DESTINATION)), string(rec.get(MessagingMetrics.GROUP)),
                        type);
                }
                if (failed && !o.recovered) {
                    attempts.fail(o.attemptKey);
                } else {
                    attempts.drop(o.attemptKey);
                }
            } catch (Throwable e) {
                // never into the application
            } finally {
                o.clear();
            }
            return rec;
        }
    }

    /** The listener's exception ({@code ERR}) in the outcome: its root cause is {@code error.type}. */
    private final class Failure implements SpyProcessor {
        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Outcome o = outcome.get();
                Object err = rec.get(ERR);
                if (!o.active || !(err instanceof Throwable)) {
                    return null;
                }
                String type = rootCause((Throwable) err);
                o.failed = true;
                o.errorType = type;
                rec.put(Spy.ERROR_TYPE, type);
            } catch (Throwable e) {
                return null;
            }
            return rec;
        }
    }

    /** A published dead letter: the root is recovered, and the message counts. */
    private final class DltReturn implements SpyProcessor {
        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Outcome o = outcome.get();
                o.recovered = true;
                dltMessages.add(1, topicLabel(rec), o.active ? o.group : null, null);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }
    }

    /** A failed dead-letter publish counts with the type of its failure; the attempt stays failed. */
    private final class DltError implements SpyProcessor {
        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Outcome o = outcome.get();
                Object err = rec.get(ERR);
                dltMessages.add(1, topicLabel(rec), o.active ? o.group : null,
                    err instanceof Throwable ? rootCause((Throwable) err) : null);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }
    }

    /** The label of the topic of the record in {@code RECORD}. */
    private String topicLabel(Map<String, Object> rec) {
        Object r = rec.get(RECORD);
        KafkaRecordView v = r != null ? dyn.as(KafkaRecordView.class, r) : null;
        return v != null ? label(v.topic()) : null;
    }

    /** Return of {@code sendAndReceive}: the request's reply topic header into the registry. */
    private final class RegisterRequest implements SpyProcessor {
        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Object r = rec.get(RECORD);
                registerReplyTopic(r != null ? dyn.call(r, "headers") : null);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }
    }
}
