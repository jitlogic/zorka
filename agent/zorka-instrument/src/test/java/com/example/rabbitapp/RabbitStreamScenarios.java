package com.example.rabbitapp;

import com.rabbitmq.stream.ConfirmationHandler;
import com.rabbitmq.stream.ConfirmationStatus;
import com.rabbitmq.stream.Message;
import com.rabbitmq.stream.MessageHandler;
import com.rabbitmq.stream.Producer;
import com.rabbitmq.stream.codec.QpidProtonCodec;
import com.rabbitmq.stream.codec.WrapperMessageBuilder;
import com.rabbitmq.stream.impl.ConsumersCoordinator;
import com.rabbitmq.stream.impl.StreamProducer;
import com.rabbitmq.stream.impl.SuperStreamProducer;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.rabbit.stream.producer.RabbitStreamTemplate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An application of the RabbitMQ stream-client and spring-rabbit-stream, through the fakes; the test reaches it
 * through {@code TransformingLoader.call} with JDK types only. Handlers are named classes (lambdas are hidden
 * classes the agent does not transform).
 */
public final class RabbitStreamScenarios {

    private RabbitStreamScenarios() {
    }

    static boolean on(Map<String, Object> opts, String key) {
        return Boolean.TRUE.equals(opts.get(key));
    }

    static int count(Map<String, Object> opts) {
        return opts.get("count") != null ? (Integer) opts.get("count") : 1;
    }

    /** The application's confirmation handler. */
    static final class Recorder implements ConfirmationHandler {
        final List<Boolean> confirmed = java.util.Collections.synchronizedList(new ArrayList<Boolean>());
        final List<Short> codes = java.util.Collections.synchronizedList(new ArrayList<Short>());
        final List<String> threads = java.util.Collections.synchronizedList(new ArrayList<String>());

        @Override
        public void handle(ConfirmationStatus status) {
            confirmed.add(status.isConfirmed());
            codes.add(status.getCode());
            threads.add(Thread.currentThread().getName());
        }
    }

    /** A stream message with the application properties and id the options ask for. */
    static Message message(Map<String, Object> opts, int i) {
        if (on(opts, "hostile")) {
            return WrapperMessageBuilder.hostile();
        }
        Map<String, Object> props = null;
        if (!on(opts, "noProps")) {
            props = new LinkedHashMap<String, Object>();
            props.put("e2e_seq", i);
            if (opts.get("traceparent") != null) {
                props.put("traceparent", opts.get("traceparent"));
            }
        }
        Object id = opts.get("messageId") != null ? opts.get("messageId") + "-" + i : null;
        return "simple".equals(opts.get("codec")) ? WrapperMessageBuilder.simple(props, id)
            : QpidProtonCodec.wrap(props, id);
    }

    static Map<String, Object> encoded(Message m) {
        return m.getClass().getName().contains("QpidProton") ? QpidProtonCodec.encoded(m)
            : WrapperMessageBuilder.encoded(m);
    }

    /**
     * Sends {@code count} messages and completes them from a thread of its own.
     * <ul>
     *   <li>{@code path}: {@code template} (a {@code RabbitStreamTemplate} sending Spring messages), {@code client}
     *       (a {@code StreamProducer}) or {@code super} (a {@code SuperStreamProducer} over two partitions
     *       {@code <stream>-0}, {@code <stream>-1}); {@code stream}; {@code codec}: {@code qpid} (default) or
     *       {@code simple}.</li>
     *   <li>{@code messageId}, {@code traceparent} (the application's own, as a Spring header or an application
     *       property), {@code noProps} (client paths: messages built without application properties),
     *       {@code hostile} (messages whose getters throw), {@code sameMessage} (the first message again).</li>
     *   <li>{@code confirm}: {@code ok} (default), {@code fail} (with {@code code}, default 6), {@code none}
     *       (never completed); {@code extraStatus}: one more {@code ConfirmationStatus} for each message after its
     *       completion; {@code sendFails}: {@code send} throws; {@code templateFails}: the template's send fails through its future; {@code beforeConfirm}: a {@code Consumer<List>} run
     *       before the completion with the queued stream messages.</li>
     * </ul>
     * Result: {@code thrown} (class names), {@code publishThread}, {@code confirmThreads}, {@code confirmed},
     * {@code codes}, {@code wire} (application properties of the last message, the template's converted one included, as Strings), {@code traceparents}
     * (each message's, after the send), {@code springHeaders} ({@code template}: the Spring message's headers).
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> publish(Map<String, Object> opts) {
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        String path = opts.get("path") != null ? (String) opts.get("path") : "template";
        String stream = opts.get("stream") != null ? (String) opts.get("stream") : "orders";
        List<StreamProducer> producers = new ArrayList<StreamProducer>();
        Producer producer;
        if ("super".equals(path)) {
            producers.add(new StreamProducer(stream + "-0"));
            producers.add(new StreamProducer(stream + "-1"));
            producer = new SuperStreamProducer(stream, producers);
        } else {
            StreamProducer p = new StreamProducer(stream);
            producers.add(p);
            producer = p;
        }
        try {
            if (on(opts, "sendFails")) {
                for (StreamProducer p : producers) {
                    p.sendFailure = new IllegalArgumentException("cannot encode");
                }
            }
            Recorder cb = new Recorder();
            RabbitStreamTemplate template = new RabbitStreamTemplate(stream, producer,
                !"simple".equals(opts.get("codec")));
            if (on(opts, "templateFails")) {
                template.failure = new IllegalStateException("locator not available");
            }
            List<String> thrown = new ArrayList<String>();
            List<Message> sent = new ArrayList<Message>();
            List<org.springframework.amqp.core.Message> springSent = new ArrayList<org.springframework.amqp.core.Message>();
            Message first = null;
            for (int i = 0; i < count(opts); i++) {
                try {
                    if ("template".equals(path)) {
                        MessageProperties mp = new MessageProperties();
                        if (opts.get("messageId") != null) {
                            mp.setMessageId(opts.get("messageId") + "-" + i);
                        }
                        if (opts.get("traceparent") != null) {
                            mp.setHeader("traceparent", opts.get("traceparent"));
                        }
                        mp.setHeader("e2e_seq", i);
                        org.springframework.amqp.core.Message sm = new org.springframework.amqp.core.Message(
                            ("hello " + i).getBytes(StandardCharsets.UTF_8), mp);
                        springSent.add(sm);
                        template.send(sm);
                    } else {
                        Message m = first != null && on(opts, "sameMessage") ? first : message(opts, i);
                        first = first != null ? first : m;
                        sent.add(m);
                        producer.send(m, cb);
                    }
                } catch (RuntimeException e) {
                    thrown.add(e.getClass().getName());
                }
            }
            List<Object> queued = new ArrayList<Object>();
            for (StreamProducer p : producers) {
                queued.addAll(p.queued());
            }
            if ("template".equals(path)) {
                for (Object m : queued) {
                    sent.add((Message) m);
                }
            }
            java.util.function.Consumer<List<Object>> before =
                (java.util.function.Consumer<List<Object>>) opts.get("beforeConfirm");
            if (before != null) {
                before.accept(queued);
            }
            List<String> confirmThreads = new ArrayList<String>();
            if (!"none".equals(opts.get("confirm"))) {
                boolean ok = !"fail".equals(opts.get("confirm"));
                short code = opts.get("code") != null ? ((Number) opts.get("code")).shortValue() : (short) 6;
                for (StreamProducer p : producers) {
                    confirmThreads.add(p.complete(ok, ok ? (short) 1 : code));
                }
                if (on(opts, "extraStatus")) {
                    for (Message m : sent) {
                        new ConfirmationStatus(m, true, (short) 1);
                    }
                }
            }
            r.put("thrown", thrown);
            r.put("publishThread", Thread.currentThread().getName());
            r.put("confirmThreads", confirmThreads);
            r.put("confirmed", new ArrayList<Boolean>(cb.confirmed));
            r.put("codes", new ArrayList<Short>(cb.codes));
            Map<String, Object> wire = new LinkedHashMap<String, Object>();
            Map<String, Object> lastProps = sent.isEmpty() || on(opts, "hostile") ? null
                : encoded(sent.get(sent.size() - 1));
            if (lastProps != null) {
                for (Map.Entry<String, Object> e : lastProps.entrySet()) {
                    wire.put(e.getKey(), String.valueOf(e.getValue()));
                }
            }
            r.put("wire", wire);
            List<String> tps = new ArrayList<String>();
            for (Message m : sent) {
                Map<String, Object> e = on(opts, "hostile") ? null : encoded(m);
                tps.add(e != null && e.get("traceparent") != null ? String.valueOf(e.get("traceparent")) : null);
            }
            r.put("traceparents", tps);
            List<Object> spring = new ArrayList<Object>();
            for (org.springframework.amqp.core.Message sm : springSent) {
                spring.add(new LinkedHashMap<String, Object>(sm.getMessageProperties().getHeaders()));
            }
            r.put("springHeaders", spring);
        } finally {
            for (StreamProducer p : producers) {
                p.close();
            }
        }
        return r;
    }

    /** A {@code ConfirmationStatus} for a message that was never sent. */
    public static Map<String, Object> orphanStatus(Map<String, Object> opts) {
        new ConfirmationStatus(message(opts, 0), true, (short) 1);
        return new LinkedHashMap<String, Object>();
    }

    /** An application's stream consumer: records the stream of each context and the message ids. */
    static final class AppHandler implements MessageHandler {
        final Map<String, Object> opts;
        final List<String> streams = new ArrayList<String>();

        AppHandler(Map<String, Object> opts) {
            this.opts = opts;
        }

        @Override
        public void handle(Context context, Message message) {
            streams.add(context.stream());
            if (on(opts, "fails")) {
                throw new IllegalStateException("handler failed");
            }
        }
    }

    /**
     * Dispatches {@code count} messages through the coordinator's manager.
     * <ul>
     *   <li>{@code version}: the dispatch method of that client version ({@code 0.8}, {@code 0.14}, {@code 0.15},
     *       {@code 0.23}, {@code 1.12}; default {@code 1.12}); {@code streams}: the streams of the trackers
     *       (default {@code s0}, {@code s1}; {@code null} elements are empty slots, an explicit null: no tracker
     *       list); {@code id}: the subscription id (default 1).</li>
     *   <li>{@code messageId}, {@code traceparent} (application property), {@code noProps}, {@code hostile},
     *       {@code fails} (the handler throws).</li>
     * </ul>
     * Result: {@code delivered} (handler calls), {@code streams} (the contexts' streams), {@code thrown}.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> consume(Map<String, Object> opts) {
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        AppHandler h = new AppHandler(opts);
        List<String> streams = opts.containsKey("streams") ? (List<String>) opts.get("streams")
            : Arrays.asList("s0", "s1");
        Object manager = ConsumersCoordinator.manager(streams, h);
        String version = opts.get("version") != null ? (String) opts.get("version") : "1.12";
        int id = opts.get("id") != null ? (Integer) opts.get("id") : 1;
        List<String> thrown = new ArrayList<String>();
        for (int i = 0; i < count(opts); i++) {
            try {
                ConsumersCoordinator.dispatch(manager, version, id, message(opts, i));
            } catch (RuntimeException e) {
                thrown.add(e.getClass().getName());
            }
        }
        r.put("delivered", h.streams.size());
        r.put("streams", h.streams);
        r.put("thrown", thrown);
        return r;
    }
}
