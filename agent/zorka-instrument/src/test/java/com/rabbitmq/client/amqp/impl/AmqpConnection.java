package com.rabbitmq.client.amqp.impl;

import com.rabbitmq.client.amqp.Consumer;
import com.rabbitmq.client.amqp.Message;
import com.rabbitmq.client.amqp.Publisher;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * The tests' broker and connection: publishers and consumers per address, queues routed by {@code /queues/<q>},
 * the outcome of every publish set by {@link #outcome}, {@link #failure} (a failed send, {@code REJECTED} with the
 * cause) or {@link #sendFailure} (thrown out of {@code publish}). Outcomes run on {@link #executorService}, a thread
 * of its own; deliveries run on the thread calling {@link #drain}.
 */
public final class AmqpConnection implements AutoCloseable {

    final ExecutorService executorService = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "amqp1-outcome");
        t.setDaemon(true);
        return t;
    });

    public volatile Publisher.Status outcome = Publisher.Status.ACCEPTED;
    public volatile Throwable failure;
    public volatile RuntimeException sendFailure;
    /** When set, outcomes wait until it is counted down. */
    public volatile java.util.concurrent.CountDownLatch gate;

    /** The application properties of every encoded message. */
    public final List<Map<String, Object>> wire = Collections.synchronizedList(new ArrayList<Map<String, Object>>());
    /** Every outcome context the client constructed, in order. */
    public final List<Publisher.Context> contexts = Collections.synchronizedList(new ArrayList<Publisher.Context>());
    /** The disposition of every settle that counted. */
    public final List<String> settled = Collections.synchronizedList(new ArrayList<String>());

    private final Map<String, Deque<AmqpMessage>> queues = new HashMap<String, Deque<AmqpMessage>>();
    private final Map<String, AmqpConsumer> consumers = new HashMap<String, AmqpConsumer>();

    public Publisher publisher(String address) {
        return new AmqpPublisher(this, address);
    }

    public Consumer consumer(String queue, Consumer.MessageHandler handler, boolean preSettled) {
        AmqpConsumer c = new AmqpConsumer(this, queue, handler, preSettled);
        synchronized (this) {
            consumers.put(queue, c);
        }
        return c;
    }

    /** A message that throws from {@code property}, {@code to} and {@code messageId}. */
    public Message hostileMessage() {
        return new AmqpMessage(new byte[0], true);
    }

    /** Puts a message as the broker received it into {@code queue} (a hostile one as it is). */
    public void enqueue(String queue, Message message) {
        AmqpMessage m = (AmqpMessage) message;
        route("/queues/" + queue, m.hostile() ? m : m.decoded());
    }

    void awaitGate() {
        java.util.concurrent.CountDownLatch g = gate;
        if (g != null) {
            try {
                g.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    synchronized void route(String address, AmqpMessage message) {
        if (address != null && address.startsWith("/queues/")) {
            String q = address.substring("/queues/".length());
            Deque<AmqpMessage> d = queues.get(q);
            if (d == null) {
                d = new ArrayDeque<AmqpMessage>();
                queues.put(q, d);
            }
            d.add(message);
        }
    }

    /** Waits until every outcome handed to the executor so far has run. */
    public void awaitOutcomes() {
        try {
            executorService.submit(() -> null).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Delivers the messages of {@code queue} (requeued ones too) to its consumer on this thread; their number. */
    public int drain(String queue) {
        int n = 0;
        while (true) {
            AmqpMessage m;
            AmqpConsumer c;
            synchronized (this) {
                Deque<AmqpMessage> d = queues.get(queue);
                m = d != null ? d.poll() : null;
                c = consumers.get(queue);
            }
            if (m == null || c == null) {
                return n;
            }
            n++;
            c.deliver(m);
        }
    }

    @Override
    public void close() {
        executorService.shutdownNow();
    }
}
