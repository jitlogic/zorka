package com.example.kafkaapp;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.TimeoutException;
import org.apache.kafka.common.header.internals.RecordHeaders;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

/**
 * Producer and consumer calls through the kafka-clients fakes, as an application makes them; the tests reach them
 * through {@code TransformingLoader.call} with JDK types only.
 */
public final class KafkaScenarios {

    public static final String TOPIC = "orders";
    public static final String CLIENT_ID = "producer-1";

    private KafkaScenarios() {
    }

    private static ProducerRecord<String, String> record(Integer partition, String traceparent) {
        ProducerRecord<String, String> r = new ProducerRecord<String, String>(TOPIC, partition, "k", "v");
        if (traceparent != null) {
            r.headers().add("traceparent", traceparent.getBytes(StandardCharsets.UTF_8));
        }
        return r;
    }

    private static RecordHeaders headers(ProducerRecord<?, ?> r) {
        return (RecordHeaders) r.headers();
    }

    /**
     * One record through {@code send(r)} ({@code oneArg}, which calls {@code send(r, null)}) or {@code send(r, cb)},
     * then completed by the sender thread with an ack or, for a non-null {@code ackError}, a
     * {@code TimeoutException} of that message.
     */
    public static Map<String, Object> sendAndComplete(boolean bridge, boolean oneArg, String traceparent,
                                                      Integer recordPartition, int ackPartition, long ackOffset,
                                                      String ackError) throws Exception {
        KafkaProducer<String, String> p = new KafkaProducer<String, String>(CLIENT_ID, KafkaProducer.APPEND, bridge);
        ProducerRecord<String, String> r = record(recordPartition, traceparent);
        final Exception[] callback = new Exception[1];
        Future<RecordMetadata> f = oneArg ? p.send(r) : p.send(r, (m, e) -> callback[0] = e);
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("traceparent", headers(r).all("traceparent"));
        ret.put("completed", p.complete(ackPartition, ackOffset, ackError != null ? new TimeoutException(ackError)
            : null));
        ret.put("done", f.isDone());
        ret.put("callbackError", callback[0] != null ? callback[0].getMessage() : null);
        return ret;
    }

    /**
     * One record whose {@code doSend} fails synchronously: {@code mode} {@code failure} returns a
     * {@code FutureFailure}, {@code throw} throws.
     */
    public static Map<String, Object> sendFailing(String mode, boolean oneArg) {
        KafkaProducer<String, String> p = new KafkaProducer<String, String>(CLIENT_ID, mode, true);
        ProducerRecord<String, String> r = record(null, null);
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        try {
            Future<RecordMetadata> f = oneArg ? p.send(r) : p.send(r, null);
            ret.put("returned", f.getClass().getName());
            try {
                f.get();
            } catch (ExecutionException e) {
                ret.put("cause", e.getCause().getClass().getName());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        } catch (RuntimeException e) {
            ret.put("thrown", e.getClass().getName() + ": " + e.getMessage());
        }
        ret.put("traceparent", headers(r).all("traceparent"));
        return ret;
    }

    /**
     * A record whose {@code doSend} returns a {@code FutureFailure}, and whose callback (run synchronously in the
     * sending thread, as kafka-clients does) sends another record on {@code orders-dlq}; the inner one is acked after.
     */
    public static Map<String, Object> nestedSendInFailureCallback() {
        final KafkaProducer<String, String> inner =
            new KafkaProducer<String, String>("producer-2", KafkaProducer.APPEND, true);
        KafkaProducer<String, String> outer = new KafkaProducer<String, String>(CLIENT_ID, KafkaProducer.FAILURE, true);
        outer.send(record(null, null), (m, e) ->
            inner.send(new ProducerRecord<String, String>("orders-dlq", null, "k", "v"), null));
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("completed", inner.complete(0, 9L, null));
        return ret;
    }

    /** One record (header {@code e2e_seq=0}) sent twice; the first send made its headers read-only. */
    public static Map<String, Object> resend(boolean bridge) {
        KafkaProducer<String, String> p = new KafkaProducer<String, String>(CLIENT_ID, KafkaProducer.APPEND, bridge);
        ProducerRecord<String, String> r = record(null, null);
        r.headers().add("e2e_seq", "0".getBytes(StandardCharsets.UTF_8));
        p.send(r, null);
        p.send(r, null);
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("completed", p.complete(0, 7L, null));
        ret.put("traceparent", headers(r).all("traceparent"));
        ret.put("writes", headers(r).writes);
        return ret;
    }

    /** One record whose headers are read-only before the send (no trace context in them). */
    public static Map<String, Object> sendReadOnly() {
        KafkaProducer<String, String> p = new KafkaProducer<String, String>(CLIENT_ID, KafkaProducer.APPEND, true);
        ProducerRecord<String, String> r = record(null, null);
        headers(r).setReadOnly();
        p.send(r, null);
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("completed", p.complete(0, 1L, null));
        ret.put("traceparent", headers(r).all("traceparent"));
        ret.put("writes", headers(r).writes);
        return ret;
    }

    /**
     * Records of {@code counts[i]} messages on partition {@code i} of {@code topics[i]}; the first records carry the
     * {@code traceparents} given, one each.
     */
    private static ConsumerRecords<String, String> records(String[] topics, int[] counts, String[] traceparents) {
        Map<TopicPartition, List<ConsumerRecord<String, String>>> map =
            new LinkedHashMap<TopicPartition, List<ConsumerRecord<String, String>>>();
        int tp = 0;
        for (int i = 0; i < topics.length; i++) {
            List<ConsumerRecord<String, String>> recs = new ArrayList<ConsumerRecord<String, String>>();
            for (int j = 0; j < counts[i]; j++) {
                ConsumerRecord<String, String> r = new ConsumerRecord<String, String>(topics[i], i);
                if (traceparents != null && tp < traceparents.length) {
                    r.headers().add("traceparent", traceparents[tp++].getBytes(StandardCharsets.UTF_8));
                }
                recs.add(r);
            }
            map.put(new TopicPartition(topics[i], i), recs);
        }
        return new ConsumerRecords<String, String>(map);
    }

    private static Map<String, Object> poll(KafkaConsumer<String, String> c, ConsumerRecords<String, String> recs,
                                            boolean viaLong) {
        c.willReturn(recs);
        ConsumerRecords<String, String> got = viaLong ? c.poll(100L) : c.poll(Duration.ofMillis(100));
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("same", got == recs);
        try {
            ret.put("count", got.count());
        } catch (RuntimeException e) {
            ret.put("count", -1);
        }
        return ret;
    }

    /** One {@code poll} on a consumer of the shape given ({@code legacy}, {@code classic}, {@code async}). */
    public static Map<String, Object> poll(String shape, String group, boolean viaLong, String[] topics, int[] counts,
                                           String[] traceparents) {
        KafkaConsumer<String, String> c = KafkaConsumer.create(shape, group);
        return poll(c, records(topics, counts, traceparents), viaLong);
    }

    /** As {@link #poll}, inside a trace the test opens on this method. */
    public static Map<String, Object> inTrace(String shape, String group, String[] topics, int[] counts,
                                              String[] traceparents) {
        KafkaConsumer<String, String> c = KafkaConsumer.create(shape, group);
        return poll(c, records(topics, counts, traceparents), false);
    }

    /** A {@code poll} whose records map cannot be read: every view of it throws. */
    public static Map<String, Object> pollHostile() {
        Map<TopicPartition, List<ConsumerRecord<String, String>>> map =
            new HashMap<TopicPartition, List<ConsumerRecord<String, String>>>() {
                @Override
                public Set<Entry<TopicPartition, List<ConsumerRecord<String, String>>>> entrySet() {
                    throw new IllegalStateException("hostile");
                }

                @Override
                public Collection<List<ConsumerRecord<String, String>>> values() {
                    throw new IllegalStateException("hostile");
                }

                @Override
                public Set<TopicPartition> keySet() {
                    throw new IllegalStateException("hostile");
                }
            };
        map.put(new TopicPartition(TOPIC, 0), Collections.singletonList(new ConsumerRecord<String, String>(TOPIC, 0)));
        return poll(KafkaConsumer.<String, String>create("legacy", "billing"),
            new ConsumerRecords<String, String>(map), false);
    }

    /**
     * One {@code commitSync} overload ({@code none}, {@code duration}, {@code map}, {@code mapDuration}); a non-null
     * {@code error} makes it throw a {@code TimeoutException} of that message.
     */
    public static Map<String, Object> commit(String shape, String group, String overload, String error) {
        KafkaConsumer<String, String> c = KafkaConsumer.create(shape, group);
        if (error != null) {
            c.willFail(new TimeoutException(error));
        }
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        try {
            if ("duration".equals(overload)) {
                c.commitSync(Duration.ofSeconds(1));
            } else if ("map".equals(overload)) {
                c.commitSync(Collections.emptyMap());
            } else if ("mapDuration".equals(overload)) {
                c.commitSync(Collections.emptyMap(), Duration.ofSeconds(1));
            } else {
                c.commitSync();
            }
        } catch (RuntimeException e) {
            ret.put("thrown", e.getClass().getName());
        }
        return ret;
    }
}
