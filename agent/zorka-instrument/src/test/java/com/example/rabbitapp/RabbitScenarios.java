package com.example.rabbitapp;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Consumer;
import com.rabbitmq.client.DefaultConsumer;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.RpcClient;
import com.rabbitmq.client.impl.AMQConnection;
import com.rabbitmq.client.impl.ChannelN;
import com.rabbitmq.client.impl.LongStringHelper;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.BlockingQueueConsumer;
import org.springframework.amqp.rabbit.listener.DirectMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An application of spring-rabbit and amqp-client, through the fakes; the test reaches it through
 * {@code TransformingLoader.call} with JDK types only. The broker is {@code 10.0.0.5:5672}.
 */
public final class RabbitScenarios {

    public static final int PORT = 5672;

    private RabbitScenarios() {
    }

    static AMQConnection connection() {
        try {
            return new AMQConnection(InetAddress.getByAddress(new byte[]{10, 0, 0, 5}), PORT);
        } catch (UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean on(Map<String, Object> opts, String key) {
        return Boolean.TRUE.equals(opts.get(key));
    }

    static Message message(Map<String, Object> opts) {
        MessageProperties p = new MessageProperties();
        p.setMessageId((String) opts.get("messageId"));
        p.setCorrelationId((String) opts.get("correlationId"));
        if (opts.get("traceparent") != null) {
            p.setHeader("traceparent", opts.get("traceparent"));
        }
        return new Message("hello".getBytes(StandardCharsets.UTF_8), p);
    }

    static Map<String, Object> result(AMQConnection c) {
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("published", c.published.size());
        if (!c.published.isEmpty()) {
            r.put("wire", c.published.get(c.published.size() - 1).headers());
        }
        return r;
    }

    /**
     * Sends one message with a {@code RabbitTemplate}.
     * <ul>
     *   <li>{@code exchange}, {@code routingKey}: arguments (absent: null); {@code templateExchange},
     *       {@code templateRoutingKey}: the template's defaults</li>
     *   <li>{@code via}: {@code send} (default: the 4-argument send), {@code send1} ({@code send(Message)}),
     *       {@code sendAndReceive} (the request/reply path: {@code doSend} without {@code send})</li>
     *   <li>{@code brokerDown}: the template cannot get a channel; {@code messageId}, {@code correlationId},
     *       {@code traceparent} (set by the application); {@code observation}: a header written before
     *       {@code sendToRabbit}; {@code observationTraceparent}: a {@code traceparent} written there;
     *       {@code modern}: the channel is amqp-client 5.37; {@code beforePublishFails}: the code that runs before
     *       {@code sendToRabbit} throws an {@code IllegalStateException}; {@code publishFails}: {@code basicPublish}
     *       throws after {@code sendToRabbit} wrote the context, and the template rethrows it as an
     *       {@code IllegalStateException}</li>
     * </ul>
     *
     * @return {@code published} (count) and {@code wire} (the headers as the broker got them)
     */
    public static Map<String, Object> templateSend(Map<String, Object> opts) {
        AMQConnection c = connection();
        c.publishFails = on(opts, "publishFails");
        ChannelN ch = new ChannelN(c);
        ch.modern = on(opts, "modern");
        RabbitTemplate t = new RabbitTemplate(ch);
        if (opts.containsKey("templateExchange")) {
            t.setExchange((String) opts.get("templateExchange"));
        }
        if (opts.containsKey("templateRoutingKey")) {
            t.setRoutingKey((String) opts.get("templateRoutingKey"));
        }
        t.brokerDown = on(opts, "brokerDown");
        if (on(opts, "observation")) {
            t.beforePublish = m -> m.getMessageProperties().setHeader("observation", "yes");
        }
        if (opts.containsKey("observationTraceparent")) {
            final Object tp = opts.get("observationTraceparent");
            t.beforePublish = m -> m.getMessageProperties().setHeader("traceparent", tp);
        }
        if (on(opts, "beforePublishFails")) {
            t.beforePublish = m -> {
                throw new IllegalStateException("post-processor failed");
            };
        }
        Message m = message(opts);
        String ex = (String) opts.get("exchange");
        String rk = (String) opts.get("routingKey");
        Object via = opts.get("via");
        if ("send1".equals(via)) {
            t.send(m);
        } else if ("sendAndReceive".equals(via)) {
            t.sendAndReceive(ex, rk, m);
        } else {
            t.send(ex, rk, m, null);
        }
        return result(c);
    }

    /**
     * Publishes with amqp-client's {@code Channel.basicPublish}.
     * <ul>
     *   <li>{@code exchange} (default empty), {@code routingKey} (default {@code raw})</li>
     *   <li>{@code headers}: {@code none} (null map), {@code readOnly} (unmodifiable), else a mutable map;
     *       {@code traceparent} (set by the application, as a {@code LongString} with {@code longString})</li>
     *   <li>{@code arity}: 4 (default), 5 or 6; {@code byteBuffer}: the 7-argument 5.37 form directly;
     *       {@code modern}: the channel is amqp-client 5.37 (6 → 7)</li>
     * </ul>
     *
     * @return {@code published}, {@code wire}, {@code appHeaders} (the application's map after the call)
     */
    public static Map<String, Object> rawPublish(Map<String, Object> opts) throws IOException {
        AMQConnection c = connection();
        ChannelN ch = new ChannelN(c);
        ch.modern = on(opts, "modern");
        Map<String, Object> h = "none".equals(opts.get("headers")) ? null : new HashMap<String, Object>();
        if (h != null && opts.get("traceparent") != null) {
            String tp = (String) opts.get("traceparent");
            h.put("traceparent", on(opts, "longString") ? LongStringHelper.asLongString(tp) : tp);
        }
        Map<String, Object> appHeaders = h;
        if (h != null && "readOnly".equals(opts.get("headers"))) {
            h = Collections.unmodifiableMap(h);
        }
        AMQP.BasicProperties props = new AMQP.BasicProperties(h, (String) opts.get("messageId"), null, null);
        String ex = opts.containsKey("exchange") ? (String) opts.get("exchange") : "";
        String rk = opts.containsKey("routingKey") ? (String) opts.get("routingKey") : "raw";
        byte[] body = "hello".getBytes(StandardCharsets.UTF_8);
        Object arity = opts.get("arity");
        if (on(opts, "byteBuffer")) {
            ch.basicPublish(ex, rk, false, false, props, java.nio.ByteBuffer.wrap(body), null);
        } else if (Integer.valueOf(6).equals(arity)) {
            ch.basicPublish(ex, rk, false, false, props, body);
        } else if (Integer.valueOf(5).equals(arity)) {
            ch.basicPublish(ex, rk, false, props, body);
        } else {
            ch.basicPublish(ex, rk, props, body);
        }
        Map<String, Object> r = result(c);
        r.put("appHeaders", appHeaders != null ? new HashMap<String, Object>(appHeaders) : null);
        return r;
    }

    static Message received(String body, Map<String, Object> headers, String exchange, String routingKey,
                            String queue, long tag) {
        MessageProperties p = new MessageProperties();
        if (headers != null) {
            for (Map.Entry<String, Object> e : headers.entrySet()) {
                p.setHeader(e.getKey(), e.getValue());
            }
        }
        p.setReceivedExchange(exchange);
        p.setReceivedRoutingKey(routingKey);
        p.setConsumerQueue(queue);
        p.setDeliveryTag(tag);
        p.setMessageId("m-" + tag);
        p.setContentType("text/plain");
        p.setPriority(4);
        return new Message(body.getBytes(StandardCharsets.UTF_8), p);
    }

    /**
     * A Spring listener container ({@code SimpleMessageListenerContainer}) runs {@code executeListener} with messages
     * received from {@code exchange}/{@code routingKey} on {@code queue}, each with the headers {@code headers}
     * (a map of Strings, may be null).
     * <ul>
     *   <li>{@code batch}: the number of messages delivered as one {@code List} (absent: one {@code Message}); with
     *       {@code batchTrace} (a trace id) message i has the context {@code 00-<trace>-<i+1 as 16 hex>-01}</li>
     *   <li>{@code fails}: the listener throws an {@code IllegalStateException}</li>
     * </ul>
     *
     * @return {@code received}: number of messages the listener got
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> listener(Map<String, Object> opts) {
        final int[] got = {0};
        final boolean fails = on(opts, "fails");
        SimpleMessageListenerContainer smlc = new SimpleMessageListenerContainer();
        smlc.listener = data -> {
            got[0] += data instanceof List ? ((List<?>) data).size() : 1;
            if (fails) {
                throw new IllegalStateException("listener failed");
            }
        };
        Map<String, Object> headers = (Map<String, Object>) opts.get("headers");
        String ex = (String) opts.get("exchange");
        String rk = (String) opts.get("routingKey");
        String q = (String) opts.get("queue");
        ChannelN ch = new ChannelN(connection());
        Object batch = opts.get("batch");
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        try {
            if (batch != null) {
                List<Message> msgs = new ArrayList<Message>();
                for (int i = 0; i < (Integer) batch; i++) {
                    Map<String, Object> h = headers;
                    if (opts.get("batchTrace") != null) {
                        h = new HashMap<String, Object>();
                        h.put("traceparent", "00-" + opts.get("batchTrace") + "-" + String.format("%016x", i + 1)
                            + "-01");
                    }
                    msgs.add(received("m" + i, h, ex, rk, q, i + 1));
                }
                smlc.receiveAndExecute(ch, msgs);
            } else {
                smlc.receiveAndExecute(ch, received("m", headers, ex, rk, q, 1));
            }
        } catch (IllegalStateException e) {
            r.put("error", e.getMessage());
        }
        r.put("received", got[0]);
        return r;
    }

    /**
     * Publishes {@code count} messages (default 1) with a {@code RabbitTemplate} to the default exchange, routing key
     * {@code queue}, while a consumer of that queue receives them on the publishing thread (the fake broker):
     * <ul>
     *   <li>{@code consumer}: {@code dmlc} (Spring's {@code DirectMessageListenerContainer$SimpleConsumer}, which
     *       calls {@code executeListener}), {@code smlc} (Spring's {@code BlockingQueueConsumer$InternalConsumer},
     *       which only enqueues), {@code app} (an application {@code DefaultConsumer}), {@code callback} (a
     *       {@code DeliverCallback} lambda, wrapped by {@code ChannelN}), {@code rpc} ({@code RpcClient}'s reply
     *       consumer), {@code appFails} (an application consumer that throws)</li>
     *   <li>{@code raw}: publish with {@code basicPublish} instead of the template; {@code traceparent}: set by the
     *       application</li>
     * </ul>
     * Each delivery reaches the consumer outside the publish Span: the fake broker delivers after the publish
     * returned (it queues while publishing).
     *
     * @return {@code received}: deliveries the consumer got; {@code wire}: headers of the last publish
     */
    public static Map<String, Object> roundTrip(Map<String, Object> opts) throws IOException {
        final AMQConnection c = connection();
        final ChannelN ch = new ChannelN(c);
        final String queue = (String) opts.get("queue");
        final int[] got = {0};
        BlockingQueueConsumer.InternalConsumer internal = null;
        Object kind = opts.get("consumer");
        if ("dmlc".equals(kind)) {
            DirectMessageListenerContainer dmlc = new DirectMessageListenerContainer();
            dmlc.listener = data -> got[0]++;
            ch.basicConsume(queue, false, dmlc.consumer(ch, queue));
        } else if ("smlc".equals(kind)) {
            internal = new BlockingQueueConsumer.InternalConsumer(ch);
            ch.basicConsume(queue, false, internal);
        } else if ("app".equals(kind)) {
            ch.basicConsume(queue, false, new DefaultConsumer(ch) {
                @Override
                public void handleDelivery(String consumerTag, Envelope envelope, AMQP.BasicProperties properties,
                                           byte[] body) {
                    got[0]++;
                }
            });
        } else if ("appFails".equals(kind)) {
            ch.basicConsume(queue, false, new DefaultConsumer(ch) {
                @Override
                public void handleDelivery(String consumerTag, Envelope envelope, AMQP.BasicProperties properties,
                                           byte[] body) {
                    throw new IllegalStateException("consumer failed");
                }
            });
        } else if ("callback".equals(kind)) {
            ch.basicConsume(queue, false, (tag, delivery) -> got[0]++);
        } else if ("rpc".equals(kind)) {
            final RpcClient rpc = new RpcClient();
            final Consumer inner = rpc.consumer(ch);
            ch.basicConsume(queue, false, inner);
        }
        int count = opts.get("count") != null ? (Integer) opts.get("count") : 1;
        c.deferDeliveries(true);
        for (int i = 0; i < count; i++) {
            if (on(opts, "raw")) {
                Map<String, Object> h = new HashMap<String, Object>();
                if (opts.get("traceparent") != null) {
                    h.put("traceparent", opts.get("traceparent"));
                }
                ch.basicPublish("", queue, new AMQP.BasicProperties(h, "m-" + i, null, null),
                    "hello".getBytes(StandardCharsets.UTF_8));
            } else {
                new RabbitTemplate(ch).send("", queue, message(opts), null);
            }
        }
        c.deferDeliveries(false);
        Map<String, Object> r = result(c);
        r.put("received", internal != null ? internal.queue.size() : got[0]);
        return r;
    }
}
