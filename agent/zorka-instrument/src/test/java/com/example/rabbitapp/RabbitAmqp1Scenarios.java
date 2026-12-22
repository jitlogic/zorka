package com.example.rabbitapp;

import com.rabbitmq.client.amqp.Consumer;
import com.rabbitmq.client.amqp.Message;
import com.rabbitmq.client.amqp.Publisher;
import com.rabbitmq.client.amqp.impl.AmqpConnection;
import org.springframework.amqp.rabbitmq.client.listener.RabbitAmqpListenerContainer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An application of the RabbitMQ AMQP 1.0 client and spring-rabbitmq-client, through the fakes; the test reaches it
 * through {@code TransformingLoader.call} with JDK types only. Handlers are named classes (lambdas are hidden
 * classes the agent does not transform).
 */
public final class RabbitAmqp1Scenarios {

    private RabbitAmqp1Scenarios() {
    }

    static boolean on(Map<String, Object> opts, String key) {
        return Boolean.TRUE.equals(opts.get(key));
    }

    static int count(Map<String, Object> opts) {
        return opts.get("count") != null ? (Integer) opts.get("count") : 1;
    }

    /** The outcome callback of the application: keeps every context and the thread it ran on. */
    static final class Recorder implements Publisher.Callback {
        final List<Publisher.Context> contexts = Collections.synchronizedList(new ArrayList<Publisher.Context>());
        final List<String> threads = Collections.synchronizedList(new ArrayList<String>());

        @Override
        public void handle(Publisher.Context context) {
            contexts.add(context);
            threads.add(Thread.currentThread().getName());
        }
    }

    static void configure(AmqpConnection c, Map<String, Object> opts) {
        if (opts.get("outcome") != null) {
            c.outcome = Publisher.Status.valueOf((String) opts.get("outcome"));
        }
        if (on(opts, "failure")) {
            c.failure = new IllegalStateException("send failed");
        }
        if (on(opts, "sendFails")) {
            c.sendFailure = new IllegalArgumentException("cannot encode");
        }
    }

    static Message message(AmqpConnection c, Publisher p, Map<String, Object> opts, int i) {
        if (on(opts, "hostile")) {
            return c.hostileMessage();
        }
        Message m = p.message(("hello " + i).getBytes(StandardCharsets.UTF_8));
        if (opts.get("to") != null) {
            m.to((String) opts.get("to"));
        }
        if (opts.get("messageId") != null) {
            m.messageId(opts.get("messageId") + "-" + i);
        }
        if (opts.get("traceparent") != null) {
            m.property("traceparent", (String) opts.get("traceparent"));
        }
        return m;
    }

    /**
     * Publishes {@code count} messages with a {@code Publisher} of {@code address} and waits for their outcomes.
     * <ul>
     *   <li>{@code to}, {@code messageId}, {@code traceparent}: of each message; {@code hostile}: messages whose
     *       getters throw.</li>
     *   <li>{@code outcome} ({@code ACCEPTED}, {@code REJECTED}, {@code RELEASED}), {@code failure} (a failed send),
     *       {@code sendFails} ({@code publish} throws).</li>
     *   <li>{@code sameMessage}: publishes the first message {@code count} times. With {@code beforeOutcomes} all
     *       publishes happen while the first Async Span is open; without it an outcome may come between them.</li>
     *   <li>{@code beforeOutcomes}: a {@code Runnable} run after the publishes, before any outcome.</li>
     * </ul>
     * Result: {@code thrown} (class names), {@code callbacks}, {@code sameContexts} (each callback got the context the
     * client constructed), {@code callbackThreads}, {@code publishThread}, {@code wire} (properties of the last
     * encoded message, as Strings), {@code traceparents} (each message's after {@code publish}).
     */
    public static Map<String, Object> publish(Map<String, Object> opts) {
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        AmqpConnection c = new AmqpConnection();
        try {
            configure(c, opts);
            Publisher p = c.publisher((String) opts.get("address"));
            Recorder cb = new Recorder();
            List<String> thrown = new ArrayList<String>();
            List<Message> sent = new ArrayList<Message>();
            Message first = null;
            Runnable beforeOutcomes = (Runnable) opts.get("beforeOutcomes");
            if (beforeOutcomes != null) {
                c.gate = new java.util.concurrent.CountDownLatch(1);
            }
            for (int i = 0; i < count(opts); i++) {
                Message m = first != null && on(opts, "sameMessage") ? first : message(c, p, opts, i);
                first = first != null ? first : m;
                sent.add(m);
                try {
                    p.publish(m, cb);
                } catch (RuntimeException e) {
                    thrown.add(e.getClass().getName() + (e == c.sendFailure ? "" : " (changed)"));
                }
            }
            if (beforeOutcomes != null) {
                try {
                    beforeOutcomes.run();
                } finally {
                    c.gate.countDown();
                }
            }
            c.awaitOutcomes();
            r.put("thrown", thrown);
            r.put("callbacks", cb.contexts.size());
            boolean same = cb.contexts.size() == c.contexts.size();
            for (int i = 0; same && i < cb.contexts.size(); i++) {
                same = cb.contexts.get(i) == c.contexts.get(i) && cb.contexts.get(i).message() == sent.get(i);
            }
            r.put("sameContexts", same);
            r.put("callbackThreads", new ArrayList<String>(cb.threads));
            r.put("publishThread", Thread.currentThread().getName());
            Map<String, Object> wire = new LinkedHashMap<String, Object>();
            if (!c.wire.isEmpty()) {
                for (Map.Entry<String, Object> e : c.wire.get(c.wire.size() - 1).entrySet()) {
                    wire.put(e.getKey(), String.valueOf(e.getValue()));
                }
            }
            r.put("wire", wire);
            List<String> tps = new ArrayList<String>();
            for (Message m : sent) {
                if (!on(opts, "hostile")) {
                    tps.add((String) m.property("traceparent"));
                }
            }
            r.put("traceparents", tps);
        } finally {
            c.close();
        }
        return r;
    }

    /**
     * An application handler: accepts, or settles the first delivery of each body as {@code settle} says (a
     * redelivery is accepted), or fails.
     */
    static final class AppHandler implements Consumer.MessageHandler {
        final Map<String, Object> opts;
        final List<Consumer.Context> kept = new ArrayList<Consumer.Context>();
        final Set<String> seen = new HashSet<String>();

        AppHandler(Map<String, Object> opts) {
            this.opts = opts;
        }

        @Override
        public void handle(Consumer.Context context, Message message) {
            if (on(opts, "fails")) {
                throw new IllegalStateException("handler failed");
            }
            boolean first = seen.add(new String(message.body(), StandardCharsets.UTF_8));
            String settle = first && opts.get("settle") != null ? (String) opts.get("settle") : "accept";
            for (String s : settle.split(",")) {
                if ("accept".equals(s)) {
                    context.accept();
                } else if ("discard".equals(s)) {
                    context.discard();
                } else if ("requeue".equals(s)) {
                    context.requeue();
                } else if ("later".equals(s)) {
                    kept.add(context);
                }
            }
        }
    }

    /** A Spring listener: fails on the first delivery of each body ({@code failFirst}) or always ({@code fails}). */
    static final class SpringListener implements java.util.function.Consumer<Message> {
        final Map<String, Object> opts;
        final Set<String> seen = new HashSet<String>();
        final List<String> received = new ArrayList<String>();

        SpringListener(Map<String, Object> opts) {
            this.opts = opts;
        }

        @Override
        public void accept(Message message) {
            String body = new String(message.body(), StandardCharsets.UTF_8);
            if (on(opts, "fails") || (on(opts, "failFirst") && seen.add(body))) {
                throw new IllegalStateException("listener failed");
            }
            received.add(body);
        }
    }

    /**
     * Consumes {@code count} messages of queue {@code queue}: published through a {@code Publisher} of
     * {@code /queues/<queue>} ({@code published}), else put into the queue directly (with {@code traceparent}).
     * <ul>
     *   <li>{@code handler}: {@code app} ({@link AppHandler}: {@code settle} = comma-separated {@code accept},
     *       {@code discard}, {@code requeue}, {@code later} (settled after {@code handle}, outside the trace);
     *       {@code fails}) or {@code spring} ({@link SpringListener} in a {@code RabbitAmqpListenerContainer};
     *       {@code failFirst}, {@code fails}, {@code requeue} = {@code defaultRequeue}, default true).</li>
     *   <li>{@code preSettled}: the consumer's deliveries are pre-settled (no {@code settle}).</li>
     * </ul>
     * Result: {@code delivered}, {@code received} (Spring), {@code settled} (dispositions that counted).
     */
    public static Map<String, Object> consume(Map<String, Object> opts) {
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        AmqpConnection c = new AmqpConnection();
        try {
            String queue = (String) opts.get("queue");
            AppHandler app = new AppHandler(opts);
            SpringListener listener = new SpringListener(opts);
            Consumer.MessageHandler h = "spring".equals(opts.get("handler"))
                ? new RabbitAmqpListenerContainer(listener, !Boolean.FALSE.equals(opts.get("requeue")), true).handler()
                : app;
            c.consumer(queue, h, on(opts, "preSettled"));
            Publisher p = c.publisher("/queues/" + queue);
            Recorder cb = new Recorder();
            for (int i = 0; i < count(opts); i++) {
                Message m = message(c, p, opts, i);
                if (on(opts, "published")) {
                    p.publish(m, cb);
                } else {
                    c.enqueue(queue, m);
                }
            }
            c.awaitOutcomes();
            r.put("delivered", c.drain(queue));
            for (Consumer.Context ctx : app.kept) {
                ctx.accept();
            }
            r.put("received", listener.received);
            r.put("settled", new ArrayList<String>(c.settled));
        } finally {
            c.close();
        }
        return r;
    }
}
