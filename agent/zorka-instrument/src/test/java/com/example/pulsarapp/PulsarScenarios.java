package com.example.pulsarapp;

import org.apache.pulsar.client.api.Message;
import org.apache.pulsar.client.api.Messages;
import org.apache.pulsar.client.impl.ConsumerBase;
import org.apache.pulsar.client.impl.LegacySendCallback;
import org.apache.pulsar.client.impl.MessageIdImpl;
import org.apache.pulsar.client.impl.MessageImpl;
import org.apache.pulsar.client.impl.MessagesImpl;
import org.apache.pulsar.client.impl.ProducerImpl;
import org.apache.pulsar.client.impl.ProducerImpl.DefaultSendMessageCallback;
import org.apache.pulsar.client.impl.SendCallback;
import org.apache.pulsar.common.api.proto.KeyValue;
import org.apache.pulsar.common.api.proto.MessageMetadata;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pulsar client and Spring Pulsar calls through the fakes, as the client, the container and the application make
 * them; the test reaches them through {@code TransformingLoader.call} with JDK types only. The scenarios play the
 * broker: they complete send callbacks and turn sent messages into received ones.
 */
public final class PulsarScenarios {

    public static final String TOPIC = "persistent://public/default/orders";

    private PulsarScenarios() {
    }

    private static Object opt(Map<String, Object> o, String key, Object def) {
        Object v = o.get(key);
        return v != null ? v : def;
    }

    @SuppressWarnings("unchecked")
    private static MessageImpl<String> message(String topic, Map<String, Object> o, int i) {
        MessageImpl<String> m = new MessageImpl<String>(topic, "m" + i);
        Map<String, String> props = (Map<String, String>) o.get("properties");
        if (props != null) {
            for (Map.Entry<String, String> e : props.entrySet()) {
                m.getMessageBuilder().addProperty().setKey(e.getKey()).setValue(e.getValue());
            }
        }
        String traceId = (String) o.get("traceIdPerMessage");
        if (traceId != null) {
            m.getMessageBuilder().addProperty().setKey("traceparent")
                .setValue("00-" + traceId + "-" + String.format("%016x", i + 1) + "-01");
        }
        return m;
    }

    private static Map<String, String> wire(MessageImpl<?> m) {
        Map<String, String> ret = new LinkedHashMap<String, String>();
        for (KeyValue kv : m.getMessageBuilder().getPropertiesList()) {
            ret.put(kv.getKey(), kv.getValue());
        }
        return ret;
    }

    private static SendCallback callback(String shape) {
        if ("legacy".equals(shape)) {
            return new LegacySendCallback();
        }
        if ("throwingNext".equals(shape)) {
            return new HostileCallbacks.Throwing();
        }
        if ("cyclic".equals(shape)) {
            return new HostileCallbacks.Cyclic();
        }
        if ("foreignNext".equals(shape)) {
            return new HostileCallbacks.ForeignNext();
        }
        return new DefaultSendMessageCallback();
    }

    private static void complete(SendCallback cb, Exception error, String shape) {
        if ("direct".equals(shape)) {
            ProducerImpl.opSendComplete((DefaultSendMessageCallback) cb, error);
        } else if (cb instanceof LegacySendCallback) {
            ((LegacySendCallback) cb).sendComplete(error);
        } else {
            ((DefaultSendMessageCallback) cb).sendComplete(error, null);
        }
    }

    /**
     * Sends {@code count} messages (default 1) through one producer of {@code topic}, chained behind the first
     * callback as a batch, and completes the chain through its head with {@code error} (null: the broker's receipt),
     * {@code completions} times (default 1). Options: {@code shape} ({@code legacy}: 3.1,
     * {@code direct}: 4.2 through the private completion, else 4.0/4.1, or a hostile one), {@code properties} set by the application, {@code resendFailing} (a continuation of the first
     * send sends again and that send fails synchronously with this error), {@code traceIdPerMessage} (a {@code traceparent} of that trace
     * with span id {@code i + 1} per message), {@code failAddProperty}.
     *
     * @return {@code properties}: the properties of each message as sent; {@code completed}: futures done;
     * {@code failed}: futures failed
     */
    public static Map<String, Object> send(Map<String, Object> o) {
        String topic = (String) opt(o, "topic", TOPIC);
        int count = (Integer) opt(o, "count", 1);
        String shape = (String) opt(o, "shape", "default");
        Exception error = (Exception) o.get("error");
        RuntimeException failAdd = (RuntimeException) o.get("failAddProperty");
        ProducerImpl<String> producer = new ProducerImpl<String>(topic);
        SendCallback head = null;
        MessageMetadata.failAddProperty = failAdd;
        try {
            for (int i = 0; i < count; i++) {
                MessageImpl<String> m = message(topic, o, i);
                SendCallback cb = callback(shape);
                if (head == null) {
                    head = cb;
                } else {
                    head.addCallback(m, cb);
                }
                producer.sendAsync(m, cb);
            }
        } finally {
            MessageMetadata.failAddProperty = null;
        }
        final Exception resend = (Exception) o.get("resendFailing");
        if (resend != null) {
            resendOnCompletion(producer, topic, o, head, resend, shape);
        }
        for (int i = (Integer) opt(o, "completions", 1); i > 0; i--) {
            complete(head, error, shape);
        }
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        List<Object> props = new ArrayList<Object>();
        int completed = 0;
        int failed = 0;
        for (int i = 0; i < producer.sent.size(); i++) {
            props.add(wire(producer.sent.get(i)));
            SendCallback cb = producer.callbacks.get(i);
            if (cb.getFuture().isDone()) {
                completed++;
                if (cb.getFuture().isCompletedExceptionally()) {
                    failed++;
                }
            }
        }
        ret.put("properties", props);
        ret.put("completed", completed);
        ret.put("failed", failed);
        return ret;
    }

    /**
     * A continuation of the head's future that sends again, a send the client fails synchronously in
     * {@code sendAsync} ({@code canEnqueueRequest}, {@code isValidProducerState}): its {@code sendComplete} runs
     * inside the completion of the first send.
     */
    private static void resendOnCompletion(final ProducerImpl<String> producer, final String topic,
                                           final Map<String, Object> o, SendCallback head, final Exception error,
                                           final String shape) {
        head.getFuture().whenComplete((id, e) -> {
            SendCallback cb = callback(shape);
            producer.sendAsync(message(topic, o, producer.sent.size()), cb);
            complete(cb, error, shape);
        });
    }

    /** Received messages: {@code count} (default 1) of {@code topic}, {@code properties}, {@code redelivery}. */
    private static List<Message<String>> received(Map<String, Object> o) {
        String topic = (String) opt(o, "topic", TOPIC + "-partition-1");
        int redelivery = (Integer) opt(o, "redelivery", 0);
        List<Message<String>> ret = new ArrayList<Message<String>>();
        for (int i = 0, n = (Integer) opt(o, "count", 1); i < n; i++) {
            ret.add(message(topic, o, i).received(topic, new MessageIdImpl(7, i), redelivery));
        }
        return ret;
    }

    private static ConsumerBase<String> consumer(Map<String, Object> o) {
        return new ConsumerBase<String>((String) opt(o, "topic", TOPIC), (String) opt(o, "subscription", "billing"));
    }

    /**
     * Delivers received messages to a listener: {@code listener} {@code client} (a named {@code MessageListener}),
     * {@code spring} / {@code apache} (the record adapter called with 2 arguments, which calls its 3-argument form),
     * {@code batch} / {@code batchApache} (the batch adapter with the whole list). {@code fail}: the listener throws.
     * {@code receive}: the client listener, called once, receives from a second consumer holding the messages.
     *
     * @return {@code received}: values the listener saw; {@code thrown}: the class of a listener exception
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Map<String, Object> listen(Map<String, Object> o) {
        final List<Message<String>> msgs = received(o);
        final ConsumerBase<String> consumer = consumer(o);
        final List<Object> seen = new ArrayList<Object>();
        final boolean fail = Boolean.TRUE.equals(o.get("fail"));
        final String receive = (String) o.get("receive");
        java.util.function.Consumer<Object> handler = v -> {
            if (v instanceof List) {
                for (Object m : (List<?>) v) {
                    seen.add(((Message<?>) m).getValue());
                }
            } else {
                seen.add(((Message<?>) v).getValue());
            }
            if (fail) {
                throw new IllegalArgumentException("listener failed");
            }
        };
        String listener = (String) opt(o, "listener", "client");
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        try {
            boolean once = receive != null || "batch".equals(listener) || "batchApache".equals(listener);
            for (Message<String> m : once ? msgs.subList(0, 1) : msgs) {
                if ("client".equals(listener)) {
                    final Map<String, Object> received = ret;
                    new ClientListener(msg -> {
                        if (receive != null) {
                            received.put("receive", receive(o, receive, msgs));
                        }
                        handler.accept(msg);
                    }).received(consumer, m);
                } else if ("spring".equals(listener)) {
                    new org.springframework.pulsar.listener.adapter.PulsarRecordMessageToSpringMessageListenerAdapter(
                        handler).received(consumer, m);
                } else if ("apache".equals(listener)) {
                    new org.apache.pulsar.spring.listener.adapter.PulsarRecordMessageToSpringMessageListenerAdapter(
                        handler).received(consumer, m);
                } else if ("batch".equals(listener)) {
                    new org.springframework.pulsar.listener.adapter.PulsarBatchMessagesToSpringMessageListenerAdapter(
                        handler).received(consumer, (List) msgs);
                } else {
                    new org.apache.pulsar.spring.listener.adapter.PulsarBatchMessagesToSpringMessageListenerAdapter(
                        handler).received(consumer, (List) msgs);
                }
            }
        } catch (RuntimeException e) {
            ret.put("thrown", e.getClass().getName());
        }
        ret.put("received", seen);
        return ret;
    }

    /**
     * A receive of a consumer holding the messages: {@code receive}, {@code receiveTimeout}, {@code batchReceive},
     * {@code hostileBatch} (a {@code Messages} that cannot be iterated), {@code empty} (nothing to receive).
     *
     * @return the number of messages received, -1 for null
     */
    public static int receive(Map<String, Object> o, String kind, List<Message<String>> msgs) {
        ConsumerBase<String> c = consumer(o);
        if (!"empty".equals(kind)) {
            c.queue.addAll(msgs);
        }
        try {
            if ("receive".equals(kind) || "empty".equals(kind)) {
                return c.receive() != null ? 1 : -1;
            }
            if ("receiveTimeout".equals(kind)) {
                return c.receive(1, java.util.concurrent.TimeUnit.SECONDS) != null ? 1 : -1;
            }
            if ("hostileBatch".equals(kind)) {
                return new HostileConsumer(c).batchReceive().size();
            }
            return c.batchReceive().size();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A receive outside any trace; see {@link #receive(Map, String, List)}. */
    public static int receiveOutside(Map<String, Object> o) {
        return receive(o, (String) opt(o, "receive", "receive"), received(o));
    }

    /**
     * Negative acknowledgements: {@code nack} {@code messages} (a batch of {@code count}, which the consumer
     * delegates per message), {@code message}, {@code id}, {@code hostile} (a batch that cannot be iterated).
     *
     * @return the number of message ids the consumer saw
     */
    public static int nack(Map<String, Object> o) {
        List<Message<String>> msgs = received(o);
        ConsumerBase<String> c = consumer(o);
        String kind = (String) opt(o, "nack", "messages");
        if ("message".equals(kind)) {
            c.negativeAcknowledge(msgs.get(0));
        } else if ("id".equals(kind)) {
            c.negativeAcknowledge(msgs.get(0).getMessageId());
        } else if ("hostile".equals(kind)) {
            try {
                c.negativeAcknowledge(new HostileMessages());
            } catch (IllegalStateException e) {
                return -1;
            }
        } else {
            MessagesImpl<String> batch = new MessagesImpl<String>();
            for (Message<String> m : msgs) {
                batch.add(m);
            }
            c.negativeAcknowledge((Messages<String>) batch);
        }
        return c.nacked.size();
    }
}
