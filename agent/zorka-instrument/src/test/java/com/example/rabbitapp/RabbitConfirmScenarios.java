package com.example.rabbitapp;

import com.rabbitmq.client.Return;
import com.rabbitmq.client.impl.AMQConnection;
import com.rabbitmq.client.impl.ChannelN;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.connection.PendingConfirm;
import org.springframework.amqp.rabbit.connection.PublisherCallbackChannelImpl;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.example.rabbitapp.RabbitScenarios.on;

/**
 * An application of spring-rabbit with correlated publisher confirms, through the fakes: a {@code RabbitTemplate} on
 * a {@code PublisherCallbackChannelImpl}, one {@code CorrelationData} per message; the broker's returns and
 * confirms arrive on another thread (the connection thread), after the publishes returned.
 */
public final class RabbitConfirmScenarios {

    private RabbitConfirmScenarios() {
    }

    /**
     * Publishes {@code count} messages (default 1) with confirms, then the broker answers on another thread.
     * <ul>
     *   <li>{@code exchange} (default empty), {@code routingKey} (default {@code q}); {@code via}: {@code send}
     *       (default) or {@code sendAndReceive}; {@code brokerDown}: the template cannot get a channel</li>
     *   <li>{@code outcome}: {@code ack} (default, one multiple ack), {@code nack} (channel shutdown: every pending
     *       confirm nacked with {@code cause}), {@code returned} (a basic.return of each message with reply code
     *       312, then the ack), {@code none} (no confirm ever)</li>
     *   <li>{@code confirmCallback}: the template has a {@code ConfirmCallback}; {@code pendingOnly}: the application
     *       adds a pending confirm itself, outside any template publish; {@code faults}: before the outcome the
     *       channel gets a confirm without a pending confirm and a null return</li>
     * </ul>
     *
     * @return {@code published}, {@code wire} (headers of the last publish), {@code callbacks} (confirm callback calls), {@code acks}, {@code nacks} and
     *     {@code returned} (from the futures and the correlation data), {@code returns} (returns the template got),
     *     {@code thrown} (class name of what the publish threw), {@code pending} (confirms still pending),
     *     {@code channel} (the {@code PublisherCallbackChannelImpl}, which holds them)
     */
    public static Map<String, Object> confirm(Map<String, Object> opts) throws Exception {
        AMQConnection c = RabbitScenarios.connection();
        final PublisherCallbackChannelImpl pcc = new PublisherCallbackChannelImpl(new ChannelN(c));
        final RabbitTemplate t = new RabbitTemplate(pcc);
        final AtomicInteger callbacks = new AtomicInteger();
        if (on(opts, "confirmCallback")) {
            t.confirmCallback = (cd, ack, cause) -> callbacks.incrementAndGet();
        }
        t.brokerDown = on(opts, "brokerDown");
        String ex = opts.containsKey("exchange") ? (String) opts.get("exchange") : "";
        String rk = opts.containsKey("routingKey") ? (String) opts.get("routingKey") : "q";
        int count = opts.get("count") != null ? (Integer) opts.get("count") : 1;
        final List<CorrelationData> cds = new ArrayList<CorrelationData>();
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        for (int i = 0; i < count; i++) {
            CorrelationData cd = new CorrelationData("cd-" + i);
            cds.add(cd);
            Message m = RabbitScenarios.message(opts);
            try {
                if (on(opts, "pendingOnly")) {
                    pcc.addPendingConfirm(t, pcc.getNextPublishSeqNo(), new PendingConfirm(cd,
                        System.currentTimeMillis()));
                    pcc.basicPublish(ex, rk, null, "hello".getBytes("UTF-8"));
                } else if ("sendAndReceive".equals(opts.get("via"))) {
                    t.sendAndReceive(ex, rk, m);
                } else {
                    t.send(ex, rk, m, cd);
                }
            } catch (RuntimeException e) {
                r.put("thrown", e.getClass().getName());
            }
        }
        final Object outcome = opts.containsKey("outcome") ? opts.get("outcome") : "ack";
        final String cause = (String) opts.get("cause");
        final boolean faults = on(opts, "faults");
        final List<AMQConnection.Wire> wires = new ArrayList<AMQConnection.Wire>(c.published);
        final Throwable[] failed = {null};
        Thread broker = new Thread(() -> {
            try {
                if (faults) {
                    pcc.confirmNothing(true, t);
                    pcc.handle(null);
                }
                List<Long> seqs = pcc.pendingSeqs();
                if (seqs.isEmpty() || "none".equals(outcome)) {
                    return;
                }
                if ("nack".equals(outcome)) {
                    pcc.generateNacksForPendingAcks(cause);
                    return;
                }
                if ("returned".equals(outcome)) {
                    for (AMQConnection.Wire w : wires) {
                        pcc.handle(new Return(312, "NO_ROUTE", w.exchange, w.routingKey, w.props, w.body));
                    }
                }
                pcc.processAck(seqs.get(seqs.size() - 1), true, true);
            } catch (Throwable e) {
                failed[0] = e;
            }
        }, "amqp-connection");
        broker.start();
        broker.join();
        if (failed[0] != null) {
            throw new IllegalStateException(failed[0]);
        }
        int acks = 0;
        int nacks = 0;
        int returned = 0;
        for (CorrelationData cd : cds) {
            if (cd.getFuture().isDone()) {
                if (cd.getFuture().get(1, TimeUnit.SECONDS).isAck()) {
                    acks++;
                } else {
                    nacks++;
                }
            }
            if (cd.getReturned() != null) {
                returned++;
            }
        }
        r.put("published", c.published.size());
        if (!c.published.isEmpty()) {
            r.put("wire", c.published.get(c.published.size() - 1).headers());
        }
        r.put("callbacks", callbacks.get());
        r.put("acks", acks);
        r.put("nacks", nacks);
        r.put("returned", returned);
        r.put("returns", t.returns.size());
        r.put("pending", pcc.pendingSeqs().size());
        r.put("channel", pcc);
        return r;
    }
}
