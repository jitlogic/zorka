package com.example.springkafkaapp;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;
import org.springframework.kafka.requestreply.ReplyingKafkaTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * spring-kafka listener containers, the dead-letter recoverer and the replying template through the fakes, as an
 * application makes them; the tests reach them through {@code TransformingLoader.call} with JDK types only. Every
 * scenario takes its options in one map (see each method).
 */
public final class SpringKafkaScenarios {

    public static final String TRACE_ID = "0af7651916cd43dd8448eb211c80319c";

    private SpringKafkaScenarios() {
    }

    private static String str(Map<String, Object> o, String key, String def) {
        Object v = o.get(key);
        return v != null ? (String) v : def;
    }

    private static int num(Map<String, Object> o, String key, int def) {
        Object v = o.get(key);
        return v != null ? ((Number) v).intValue() : def;
    }

    private static boolean flag(Map<String, Object> o, String key) {
        return Boolean.TRUE.equals(o.get(key));
    }

    /** {@code traceparent} of the span id {@code n}: {@code 00-<TRACE_ID>-<n as 16 hex digits>-01}. */
    public static String traceparent(long n) {
        return "00-" + TRACE_ID + "-" + String.format("%016x", n) + "-01";
    }

    private static ConsumerRecord<String, String> record(Map<String, Object> o, int i) {
        ConsumerRecord<String, String> r = new ConsumerRecord<String, String>(str(o, "topic", "orders"),
            num(o, "partition", 0), num(o, "offset", 7) + i);
        if (o.get("traceparent") != null) {
            r.headers().add("traceparent", ((String) o.get("traceparent")).getBytes(StandardCharsets.UTF_8));
        }
        if (o.get("replyTopic") != null) {
            r.headers().add("kafka_replyTopic", ((String) o.get("replyTopic")).getBytes(StandardCharsets.UTF_8));
        }
        return r;
    }

    private static KafkaMessageListenerContainer<String, String> container(Map<String, Object> o,
                                                                           KafkaProducer<Object, Object> dltProducer) {
        KafkaMessageListenerContainer<String, String> c =
            new KafkaMessageListenerContainer<String, String>(str(o, "group", "billing"));
        c.maxAttempts = num(o, "maxAttempts", 3);
        String dlt = str(o, "dlt", "none");
        if (!"none".equals(dlt)) {
            c.recoverer = new DeadLetterPublishingRecoverer(dltProducer);
            c.recoverer.failing = "fail".equals(dlt);
        }
        return c;
    }

    /**
     * Records through a record listener container: {@code count} records (default 1) of {@code topic}/{@code
     * partition} from {@code offset}, each delivered until the error handler stops redelivering (or once, with
     * {@code once}, or {@code limit} deliveries, default 20). The listener throws an {@code IllegalStateException("boom")} for its first {@code failures}
     * calls (-1: always). {@code dlt}: {@code none}, {@code ok} or {@code fail} recoverer; {@code maxAttempts}
     * (3); headers {@code traceparent} and {@code replyTopic} (as {@code kafka_replyTopic}).
     * Returns {@code deliveries}, {@code listenerCalls} and {@code dltSent} (records the DLT producer sent).
     */
    public static Map<String, Object> deliver(Map<String, Object> o) {
        KafkaProducer<Object, Object> dltProducer = new KafkaProducer<Object, Object>("dlt-producer",
            KafkaProducer.APPEND, true);
        KafkaMessageListenerContainer<String, String> c = container(o, dltProducer);
        final int failures = num(o, "failures", 0);
        final int[] calls = new int[1];
        c.recordListener = r -> {
            calls[0]++;
            if (failures < 0 || calls[0] <= failures) {
                if (flag(o, "error")) {
                    throw new AssertionError("fatal");
                }
                throw new IllegalStateException("boom");
            }
        };
        int deliveries = 0;
        for (int i = 0; i < num(o, "count", 1); i++) {
            ConsumerRecord<String, String> r = record(o, i);
            boolean again;
            do {
                deliveries++;
                again = c.deliver(r) && !flag(o, "once") && deliveries < num(o, "limit", 20);
            } while (again);
        }
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("deliveries", deliveries);
        ret.put("listenerCalls", calls[0]);
        ret.put("dltSent", dltProducer.complete(0, 11L, null));
        return ret;
    }

    /**
     * One record of {@code orders} with the headers of {@code headers} ({@code String[][]} of name and value, a null
     * value allowed), delivered once.
     */
    public static Map<String, Object> deliverHeaders(Map<String, Object> o) {
        KafkaMessageListenerContainer<String, String> c =
            new KafkaMessageListenerContainer<String, String>(str(o, "group", "billing"));
        c.recordListener = r -> {
        };
        ConsumerRecord<String, String> r = new ConsumerRecord<String, String>("orders", 0, 7L);
        for (String[] h : (String[][]) o.get("headers")) {
            r.headers().add(h[0], h[1] != null ? h[1].getBytes(StandardCharsets.UTF_8) : null);
        }
        c.deliver(r);
        return new LinkedHashMap<String, Object>();
    }

    /**
     * One batch of {@code count} records (default 50), record {@code i} on {@code topics[i % topics.length]}
     * (default {@code orders}) with offset {@code i}; with {@code withContext} each carries
     * {@code traceparent(i + 1)}, with {@code replyTopic} a {@code kafka_replyTopic} header. {@code viaRecords}: the container passes no list (a {@code ConsumerRecords}
     * listener). The listener throws {@code boom} when {@code fail}. Returns {@code seen}, the size of the list the
     * listener got.
     */
    public static Map<String, Object> deliverBatch(Map<String, Object> o) {
        String[] topics = o.get("topics") != null ? (String[]) o.get("topics") : new String[]{"orders"};
        List<ConsumerRecord<String, String>> list = new ArrayList<ConsumerRecord<String, String>>();
        Map<TopicPartition, List<ConsumerRecord<String, String>>> map =
            new LinkedHashMap<TopicPartition, List<ConsumerRecord<String, String>>>();
        for (int i = 0; i < num(o, "count", 50); i++) {
            String topic = topics[i % topics.length];
            ConsumerRecord<String, String> r = new ConsumerRecord<String, String>(topic, 0, i);
            if (flag(o, "withContext")) {
                r.headers().add("traceparent", traceparent(i + 1).getBytes(StandardCharsets.UTF_8));
            }
            if (o.get("replyTopic") != null) {
                r.headers().add("kafka_replyTopic", ((String) o.get("replyTopic")).getBytes(StandardCharsets.UTF_8));
            }
            list.add(r);
            TopicPartition tp = new TopicPartition(topic, 0);
            if (!map.containsKey(tp)) {
                map.put(tp, new ArrayList<ConsumerRecord<String, String>>());
            }
            map.get(tp).add(r);
        }
        KafkaMessageListenerContainer<String, String> c =
            new KafkaMessageListenerContainer<String, String>(str(o, "group", "billing"));
        final int[] seen = new int[1];
        final boolean fail = flag(o, "fail");
        c.batchListener = l -> {
            seen[0] = l != null ? l.size() : -1;
            if (fail) {
                throw new IllegalStateException("boom");
            }
        };
        c.deliverBatch(new ConsumerRecords<String, String>(map), flag(o, "viaRecords") ? null : list);
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("seen", seen[0]);
        return ret;
    }

    /**
     * A request through the replying template ({@code replyTopic}, default {@code replies}) to {@code topic}
     * (default {@code request}), acked. Returns the request's {@code kafka_replyTopic} values.
     */
    public static Map<String, Object> request(Map<String, Object> o) {
        KafkaProducer<String, String> p = new KafkaProducer<String, String>("requester", KafkaProducer.APPEND, true);
        ReplyingKafkaTemplate<String, String, String> t =
            new ReplyingKafkaTemplate<String, String, String>(p, str(o, "replyTopic", "replies"));
        ProducerRecord<String, String> r =
            new ProducerRecord<String, String>(str(o, "topic", "request"), null, "k", "v");
        t.sendAndReceive(r, Duration.ofSeconds(5));
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("completed", p.complete(0, 3L, null));
        ret.put("replyTopic", ((org.apache.kafka.common.header.internals.RecordHeaders) r.headers())
            .all("kafka_replyTopic"));
        return ret;
    }

    /** A record whose accessors throw, as a hostile or broken class might. */
    public static final class HostileRecord extends ConsumerRecord<String, String> {

        private final boolean nullTopic;

        HostileRecord(boolean nullTopic) {
            super("orders", 0, 1L);
            this.nullTopic = nullTopic;
        }

        @Override
        public String topic() {
            if (nullTopic) {
                return null;
            }
            throw new IllegalStateException("hostile topic");
        }

        @Override
        public org.apache.kafka.common.header.Headers headers() {
            throw new IllegalStateException("hostile headers");
        }

        @Override
        public long offset() {
            throw new IllegalStateException("hostile offset");
        }
    }

    /** An exception whose {@code getCause} throws. */
    private static final class HostileCause extends RuntimeException {
        @Override
        public synchronized Throwable getCause() {
            throw new IllegalStateException("hostile cause");
        }
    }

    /** An exception that is its own cause's cause. */
    private static final class Cyclic extends RuntimeException {
        private Cyclic other;

        @Override
        public synchronized Throwable getCause() {
            return other;
        }
    }

    /**
     * Deliveries of objects the Probes cannot make sense of; the application's own behaviour is what counts. {@code
     * kind}: {@code nullRecord}, {@code hostileRecord}, {@code nullTopic}, {@code hostileCause}, {@code cyclicCause},
     * {@code mixedBatch} (a list of null, a foreign object and hostile records) or {@code nullBatch} (no list, no
     * records). Returns {@code listenerCalls} and what the delivery threw ({@code thrown}).
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Map<String, Object> hostile(Map<String, Object> o) {
        String kind = str(o, "kind", "nullRecord");
        final int[] calls = new int[1];
        KafkaMessageListenerContainer c = new KafkaMessageListenerContainer("billing");
        c.recordListener = r -> {
            calls[0]++;
            if ("hostileCause".equals(kind)) {
                throw new HostileCause();
            }
            if ("cyclicCause".equals(kind)) {
                Cyclic a = new Cyclic();
                Cyclic b = new Cyclic();
                a.other = b;
                b.other = a;
                throw a;
            }
        };
        c.batchListener = l -> calls[0]++;
        c.maxAttempts = 1;
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        try {
            switch (kind) {
                case "hostileRecord":
                    c.deliver(new HostileRecord(false));
                    break;
                case "nullTopic":
                    c.deliver(new HostileRecord(true));
                    break;
                case "mixedBatch": {
                    List list = new ArrayList();
                    list.add(null);
                    list.add(new Object());
                    list.add(new HostileRecord(false));
                    list.add(new ConsumerRecord<String, String>("orders", 0, 3L));
                    c.deliverBatch(new ConsumerRecords(new LinkedHashMap()), list);
                    break;
                }
                case "nullBatch":
                    c.deliverBatch(null, null);
                    break;
                case "nullRecord":
                    c.deliver(null);
                    break;
                default:
                    c.deliver(new ConsumerRecord<String, String>("orders", 0, 5L));
            }
        } catch (RuntimeException e) {
            ret.put("thrown", e.getClass().getName());
        }
        ret.put("listenerCalls", calls[0]);
        return ret;
    }
}
