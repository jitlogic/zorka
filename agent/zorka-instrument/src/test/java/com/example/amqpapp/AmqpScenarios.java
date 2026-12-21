package com.example.amqpapp;

import org.apache.qpid.protonj2.client.Delivery;
import org.apache.qpid.protonj2.client.DeliveryState;
import org.apache.qpid.protonj2.client.Message;
import org.apache.qpid.protonj2.client.Receiver;
import org.apache.qpid.protonj2.client.Sender;
import org.apache.qpid.protonj2.client.Tracker;
import org.apache.qpid.protonj2.client.exceptions.ClientException;
import org.apache.qpid.protonj2.client.impl.ClientConnection;
import org.apache.qpid.protonj2.client.impl.ClientDelivery;
import org.apache.qpid.protonj2.client.impl.ClientReceiver;
import org.apache.qpid.protonj2.client.impl.ClientDeliveryState;
import org.apache.qpid.protonj2.client.impl.ClientMessage;
import org.apache.qpid.protonj2.client.impl.ClientSender;
import org.apache.qpid.protonj2.client.impl.ClientTracker;
import org.springframework.amqp.client.listener.AmqpMessageListenerContainer;
import org.springframework.amqp.client.listener.AmqpMessagingListenerAdapter;
import org.springframework.amqp.client.listener.ProtonDeliveryListener;
import org.springframework.amqp.core.MessageListener;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An application of the ProtonJ2 client and the Spring AMQP client listener container, through the fakes; the test
 * reaches it through {@code TransformingLoader.call} with JDK types only.
 */
public final class AmqpScenarios {

    public static final String HOST = "broker.local";
    public static final int PORT = 5672;

    private AmqpScenarios() {
    }

    static ClientConnection connection() {
        return new ClientConnection(HOST, PORT);
    }

    static DeliveryState state(Object name) {
        return name != null ? new ClientDeliveryState(DeliveryState.Type.valueOf(name.toString())) : null;
    }

    static boolean on(Map<String, Object> opts, String key) {
        return Boolean.TRUE.equals(opts.get(key));
    }

    /** Runs a task on a thread of its own and waits for it (the client's event loop). */
    static void onOtherThread(final Runnable task) throws InterruptedException {
        Thread t = new Thread(task, "amqp-event-loop");
        t.start();
        t.join(10000);
    }

    /**
     * Sends one message with a sender, then lets the fake broker answer.
     * <ul>
     *   <li>sender: {@code address} (default {@code /queues/orders}), {@code anonymous}, {@code dynamic},
     *       {@code presettled}, {@code noCredit}, {@code outcomeInSend} (a state name: the outcome arrives before
     *       {@code send} returns), {@code fails} (the send throws a {@code ClientException}),
     *       {@code addressFails}</li>
     *   <li>message: {@code to}, {@code messageId}, {@code traceparent} (set by the application),
     *       {@code readOnly}</li>
     *   <li>{@code trySend}: send with {@code trySend}; {@code annotations}: the two-argument form</li>
     *   <li>after the return: {@code localSettle} (the application settles the tracker),
     *       {@code localDisposition} (a state name: {@code disposition(state, settle)} with {@code settle} =
     *       {@code dispositionSettles}), {@code remoteStateFails} (before the outcome); then, on another thread (the
     *       client's event loop), the queued local settlement reaches the engine delivery, and {@code remote} (a state
     *       name; {@code UNSETTLED}: an update that does not settle) arrives</li>
     * </ul>
     *
     * @return {@code wire}: the application properties of the message as the broker got it; {@code tracker}: the
     *         returned tracker's class name (null for none); {@code settled}, {@code remoteSettled}
     */
    public static Map<String, Object> publish(Map<String, Object> opts) throws Exception {
        ClientConnection c = connection();
        ClientSender s;
        if (on(opts, "anonymous")) {
            s = c.openAnonymousSender();
        } else if (on(opts, "dynamic")) {
            s = c.openDynamicSender();
        } else {
            s = c.openSender(opts.containsKey("address") ? (String) opts.get("address") : "/queues/orders");
        }
        s.presettled = on(opts, "presettled");
        s.noCredit = on(opts, "noCredit");
        s.outcomeInSend = state(opts.get("outcomeInSend"));
        s.fails = on(opts, "fails") ? new ClientException("connection lost") : null;
        s.addressFails = on(opts, "addressFails");

        ClientMessage<Object> m = new ClientMessage<Object>("hello");
        if (opts.get("to") != null) {
            m.to((String) opts.get("to"));
        }
        if (opts.get("messageId") != null) {
            m.messageId(opts.get("messageId"));
        }
        if (opts.get("traceparent") != null) {
            m.property("traceparent", opts.get("traceparent"));
        }
        m.readOnly = on(opts, "readOnly");

        Map<String, Object> annotations = on(opts, "annotations") ? new LinkedHashMap<String, Object>() : null;
        final Tracker t;
        if (on(opts, "trySend")) {
            t = annotations != null ? s.trySend(m, annotations) : s.trySend(m);
        } else {
            t = annotations != null ? s.send(m, annotations) : s.send(m);
        }

        if (t instanceof ClientTracker) {
            ClientTracker ct = (ClientTracker) t;
            ct.remoteStateFails = on(opts, "remoteStateFails");
            if (on(opts, "localSettle")) {
                t.settle();
            }
            if (opts.get("localDisposition") != null) {
                t.disposition(state(opts.get("localDisposition")), on(opts, "dispositionSettles"));
            }
            final Object remote = opts.get("remote");
            final ClientSender sender = s;
            onOtherThread(() -> {
                // the event loop: the local settlement reaches the engine delivery, then the peer's outcome
                sender.runEventLoop();
                if (remote == null) {
                    return;
                }
                if ("UNSETTLED".equals(remote)) {
                    ct.outgoing().remotelyUpdated(null, false);
                } else {
                    ct.outgoing().remotelyUpdated(state(remote), true);
                }
            });
        }

        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        s.addressFails = false;
        String dst = s.address() != null ? s.address() : (String) opts.get("to");
        Delivery d = dst != null ? c.openReceiver(dst).tryReceive() : null;
        ret.put("wire", d != null ? ((ClientMessage<?>) d.message()).headers() : null);
        ret.put("tracker", t != null ? t.getClass().getSimpleName() : null);
        ret.put("settled", t != null ? t.settled() : null);
        ret.put("remoteSettled", t != null ? t.remoteSettled() : null);
        return ret;
    }

    /**
     * Sends one message to {@code /queues/orders} and lets a container with a plain {@code MessageListener} consume
     * it.
     *
     * @return {@code received}: the bodies the listener got
     */
    public static Map<String, Object> roundTrip() throws Exception {
        ClientConnection c = connection();
        Sender s = c.openSender("/queues/orders");
        s.send(Message.create("hello"));
        final List<Object> received = new ArrayList<Object>();
        AmqpMessageListenerContainer container = new AmqpMessageListenerContainer();
        container.setupMessageListener(m -> received.add(m.getBody()));
        Receiver r = c.openReceiver("/queues/orders");
        Delivery d = container.poll(r);
        ((ClientReceiver) r).runEventLoop();
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("received", received);
        ret.put("state", d.state() != null ? d.state().getType().name() : null);
        return ret;
    }

    /**
     * Sends one message to {@code /queues/orders} (a traced send; {@code traceparent}: set by the application first)
     * and lets a listener container consume it.
     * <ul>
     *   <li>{@code listener}: {@code message} (a plain {@code MessageListener}, Spring decodes), {@code delivery}
     *       (a raw {@code ProtonDeliveryListener}) or {@code adapter} (an {@code AmqpMessagingListenerAdapter}, as
     *       {@code @AmqpListener} gives)</li>
     *   <li>{@code autoAccept} (default true); {@code fails}: the listener throws; {@code release}: a
     *       {@code delivery} listener releases the delivery; {@code ack}: the listener acknowledges (manual
     *       ack); {@code pull}: the listener receives one message from {@code /queues/work} with
     *       {@code receive()}; {@code dynamic}: the container's receiver is a dynamic one</li>
     * </ul>
     *
     * @return {@code received} (bodies), {@code messageCalls} ({@code delivery.message()} calls), {@code state}
     *         (the delivery's final state), {@code pulled} (body pulled by the listener), {@code error}
     */
    public static Map<String, Object> consume(Map<String, Object> opts) throws Exception {
        final ClientConnection c = connection();
        final ClientReceiver r = on(opts, "dynamic") ? c.openDynamicReceiver() : c.openReceiver("/queues/orders");
        Sender s = c.openSender(r.address());
        ClientMessage<Object> m = new ClientMessage<Object>("hello");
        if (opts.get("traceparent") != null) {
            m.property("traceparent", opts.get("traceparent"));
        }
        s.send(m);
        if (on(opts, "pull")) {
            c.openSender("/queues/work").send(Message.create("work"));
        }

        final List<Object> received = new ArrayList<Object>();
        final List<Object> pulled = new ArrayList<Object>();
        final boolean fails = on(opts, "fails");
        final boolean release = on(opts, "release");
        final boolean ack = on(opts, "ack");
        final boolean pull = on(opts, "pull");
        final MessageListener handler = msg -> {
            received.add(msg.getBody());
            if (pull) {
                pullWork(c, pulled);
            }
            if (ack) {
                msg.getAmqpAcknowledgment().acknowledge();
            }
            if (fails) {
                throw new IllegalStateException("boom");
            }
        };
        AmqpMessageListenerContainer container = new AmqpMessageListenerContainer();
        Object kind = opts.get("listener");
        if ("delivery".equals(kind)) {
            container.setupMessageListener((ProtonDeliveryListener) d -> {
                received.add("raw");
                if (pull) {
                    pullWork(c, pulled);
                }
                if (release) {
                    d.release();
                }
                if (fails) {
                    throw new IllegalStateException("boom");
                }
            });
        } else if ("adapter".equals(kind)) {
            container.setupMessageListener(new AmqpMessagingListenerAdapter(handler));
        } else {
            container.setupMessageListener(handler);
        }
        if (opts.containsKey("autoAccept")) {
            container.setAutoAccept(on(opts, "autoAccept"));
        }

        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        try {
            container.poll(r);
        } catch (Exception e) {
            ret.put("error", e.getMessage());
        }
        ((ClientReceiver) r).runEventLoop();
        Delivery d = container.lastDelivery();
        ret.put("received", received);
        ret.put("pulled", pulled);
        ClientDelivery cd = (ClientDelivery) d;
        ret.put("messageCalls", cd != null ? cd.messageCalls.get() : null);
        ret.put("state", cd != null && cd.state() != null ? cd.state().getType().name() : null);
        return ret;
    }

    private static void pullWork(ClientConnection c, List<Object> pulled) {
        try {
            Delivery w = c.openReceiver("/queues/work").receive();
            pulled.add(w != null ? w.message().body() : null);
        } catch (ClientException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Pull receives from {@code /queues/orders} outside any trace: {@code count} messages sent first (traced sends),
     * then received with {@code receive()}.
     *
     * @return {@code pulled}: bodies
     */
    public static Map<String, Object> pullOutsideTrace(int count) throws Exception {
        ClientConnection c = connection();
        Sender s = c.openSender("/queues/orders");
        for (int i = 0; i < count; i++) {
            s.send(Message.create("m" + i));
        }
        Receiver r = c.openReceiver("/queues/orders");
        List<Object> pulled = new ArrayList<Object>();
        for (int i = 0; i < count; i++) {
            pulled.add(r.receive().message().body());
        }
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("pulled", pulled);
        return ret;
    }

    /**
     * Hostile objects of the client: a message whose every accessor throws (the agent can neither read nor write its
     * properties), a sender whose {@code address()} throws, a tracker whose {@code remoteState()} throws when the
     * outcome arrives, and a delivery whose disposition throws inside a listener.
     *
     * @return {@code tracker} (class name of the tracker returned), {@code settled} (its remote settlement),
     *         {@code listenerError} (the message of the listener's exception)
     */
    public static Map<String, Object> hostile() throws Exception {
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        o.put("readOnly", true);
        o.put("addressFails", true);
        o.put("remoteStateFails", true);
        o.put("remote", "ACCEPTED");
        Map<String, Object> ret = new LinkedHashMap<String, Object>(publish(o));

        ClientConnection c = connection();
        c.openSender("/queues/orders").send(Message.create("x"));
        ClientReceiver r = c.openReceiver("/queues/orders");
        r.autoAccept = false;
        AmqpMessageListenerContainer container = new AmqpMessageListenerContainer();
        container.setAutoAccept(false);
        container.setupMessageListener((ProtonDeliveryListener) d -> {
            ((ClientDelivery) d).dispositionFails = true;
            d.release();
        });
        try {
            container.poll(r);
        } catch (Exception e) {
            ret.put("listenerError", e.getMessage());
        }
        return ret;
    }
}
