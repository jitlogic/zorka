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
package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.instrument.messaging.MessagingTypes.isA;

/**
 * Record fields and processors of the {@code messaging/rabbit} Probes: every read of an application object is here,
 * through {@link Dyn}, after a check of the object's type by class name (no class loading). What runs per message is
 * read through views ({@link Dyn#as}), which never leave the processor that made them. No processor throws into the
 * application; a getter that throws leaves its field unset.
 */
final class RabbitFacts {

    /** Arguments of the hooked methods. */
    static final String THIS = "THIS";
    static final String CHANNEL = "CHANNEL";
    static final String EXCH = "EXCH";
    static final String RKEY = "RKEY";
    static final String MSG = "MSG";
    static final String PROPS = "PROPS";
    static final String BODY = "BODY";
    static final String ENV = "ENV";
    /** The data of {@code executeListener}: a message or a list of them. */
    static final String DATA = "DATA";

    /** The {@code Consumer.Context} of an AMQP 1.0 delivery. */
    static final String CTX = "CTX";
    /** An AMQP 1.0 address: the message's {@code to}, else the publisher's. */
    static final String ADDRESS = "ADDRESS";

    /** Derived fields. */
    static final String QUEUE = "QUEUE";
    static final String BATCH = "BATCH";
    static final String BATCH_SIZE = "BATCH_SIZE";
    static final String HEADERS = "HEADERS";
    static final String DEST_NAME = "DEST_NAME";
    static final String DEST_TEMP = "DEST_TEMP";
    static final String DEST_ANON = "DEST_ANON";
    /** The routing key when not empty ({@code messaging.rabbitmq.destination.routing_key}). */
    static final String RKEY_ATTR = "RKEY_ATTR";
    static final String MSG_ID = "MSG_ID";
    static final String CORR_ID = "CORR_ID";
    static final String BODY_SIZE = "BODY_SIZE";
    static final String DELIVERY_TAG = "DELIVERY_TAG";
    static final String CONTENT_TYPE = "CONTENT_TYPE";
    static final String PRIORITY = "PRIORITY";
    static final String DELIVERY_MODE = "DELIVERY_MODE";
    static final String SERVER_ADDR = "SERVER_ADDR";
    static final String SERVER_PORT = "SERVER_PORT";
    static final String CLIENT_ID = "CLIENT_ID";

    static final TypeCheck CHANNEL_TYPE = TypeCheck.of("com.rabbitmq.client.Channel");
    static final TypeCheck CONNECTION_TYPE = TypeCheck.of("com.rabbitmq.client.Connection");
    static final TypeCheck ENVELOPE_TYPE = TypeCheck.of("com.rabbitmq.client.Envelope");
    static final TypeCheck DEFAULT_CONSUMER = TypeCheck.of("com.rabbitmq.client.DefaultConsumer");
    static final TypeCheck TEMPLATE_TYPE =
        TypeCheck.of("org.springframework.amqp.rabbit.core.RabbitTemplate");
    static final String AMQP1_PUBLISHER = "com.rabbitmq.client.amqp.Publisher";

    /**
     * Class name prefixes of {@code Consumer}s whose deliveries are not traced by {@code RABBIT_CLIENT_CONSUMER}:
     * Spring's internal consumers (their messages are traced at {@code executeListener}), the enqueue-only RPC
     * consumers and the client's Micrometer wrapper.
     */
    static final String[] INTERNAL_CONSUMERS = {"org.springframework.amqp.rabbit.", "com.rabbitmq.client.RpcClient",
        "com.rabbitmq.client.RpcServer", "com.rabbitmq.client.observation."};

    private RabbitFacts() {
    }

    static String string(Object v) {
        try {
            return v != null ? v.toString() : null;
        } catch (Throwable e) {
            return null;
        }
    }

    static void put(Map<String, Object> rec, String field, Object value) {
        if (value != null) {
            rec.put(field, value);
        } else {
            rec.remove(field);
        }
    }

    /** The size of a body: a {@code byte[]}'s length, a {@code ByteBuffer}'s remaining bytes; else null. */
    static Integer bodySize(Object body) {
        if (body instanceof byte[]) {
            return ((byte[]) body).length;
        }
        if (body instanceof ByteBuffer) {
            return ((ByteBuffer) body).remaining();
        }
        return null;
    }

    /**
     * {@link #EXCH} and {@link #RKEY} that are null take the template's ({@link #THIS}) {@code exchange} and
     * {@code routingKey}, as {@code RabbitTemplate.nullSafeExchange/RoutingKey} do.
     */
    static SpyProcessor templateDefaults(final Dyn dyn) {
        return rec -> {
            try {
                Object t = rec.get(THIS);
                if (TEMPLATE_TYPE.is(t)) {
                    if (rec.get(EXCH) == null) {
                        put(rec, EXCH, string(dyn.field(t, "exchange")));
                    }
                    if (rec.get(RKEY) == null) {
                        put(rec, RKEY, string(dyn.field(t, "routingKey")));
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * Facts of the Spring {@code Message} in {@link #MSG}: {@link #HEADERS}, {@link #MSG_ID}, {@link #CORR_ID},
     * {@link #BODY_SIZE}, {@link #CONTENT_TYPE}, {@link #PRIORITY}, {@link #DELIVERY_MODE}; for a received message
     * also {@link #EXCH}, {@link #RKEY}, {@link #QUEUE} and {@link #DELIVERY_TAG}.
     */
    static SpyProcessor springMessage(Dyn dyn, final boolean received) {
        final DynView<RabbitMessageView> message = dyn.view(RabbitMessageView.class);
        final DynView<RabbitPropertiesView> properties = dyn.view(RabbitPropertiesView.class);
        return rec -> {
            try {
                Object m = rec.get(MSG);
                if (!RabbitCarrier.SPRING_MESSAGE.is(m)) {
                    return rec;
                }
                RabbitMessageView mv = message.of(m);
                put(rec, BODY_SIZE, bodySize(mv.getBody()));
                Object p = mv.getMessageProperties();
                if (!RabbitCarrier.SPRING_PROPERTIES.is(p)) {
                    return rec;
                }
                RabbitPropertiesView pv = properties.of(p);
                messageFacts(rec, pv);
                put(rec, CONTENT_TYPE, string(pv.getContentType()));
                Object prio = pv.getPriority();
                put(rec, PRIORITY, prio instanceof Number ? prio : null);
                put(rec, DELIVERY_MODE, string(pv.getDeliveryMode()));
                if (received) {
                    put(rec, EXCH, string(pv.getReceivedExchange()));
                    put(rec, RKEY, string(pv.getReceivedRoutingKey()));
                    put(rec, QUEUE, string(pv.getConsumerQueue()));
                    Object tag = pv.getDeliveryTag();
                    put(rec, DELIVERY_TAG, tag instanceof Number && ((Number) tag).longValue() > 0 ? tag : null);
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** {@link #HEADERS}, {@link #MSG_ID} and {@link #CORR_ID} of message properties. */
    private static void messageFacts(Map<String, Object> rec, RabbitHeadersView p) {
        Object h = p.getHeaders();
        put(rec, HEADERS, h instanceof Map ? h : null);
        put(rec, MSG_ID, string(p.getMessageId()));
        put(rec, CORR_ID, string(p.getCorrelationId()));
    }

    /** {@link #HEADERS}: the headers map of the Spring {@code Message} in {@link #MSG}. */
    static SpyProcessor springHeaders(Dyn dyn) {
        final DynView<RabbitMessageView> message = dyn.view(RabbitMessageView.class);
        final DynView<RabbitHeadersView> headers = dyn.view(RabbitHeadersView.class);
        return rec -> {
            try {
                Object m = rec.get(MSG);
                Object p = RabbitCarrier.SPRING_MESSAGE.is(m)
                    ? message.of(m).getMessageProperties() : null;
                Object h = RabbitCarrier.SPRING_PROPERTIES.is(p)
                    ? headers.of(p).getHeaders() : null;
                put(rec, HEADERS, h instanceof Map ? h : null);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * Facts of an amqp-client message: {@code BasicProperties} in {@link #PROPS} ({@link #HEADERS},
     * {@link #MSG_ID}, {@link #CORR_ID}) and the body in {@link #BODY} ({@link #BODY_SIZE}).
     */
    static SpyProcessor clientMessage(Dyn dyn) {
        final DynView<RabbitHeadersView> properties = dyn.view(RabbitHeadersView.class);
        return rec -> {
            try {
                put(rec, BODY_SIZE, bodySize(rec.get(BODY)));
                Object p = rec.get(PROPS);
                if (RabbitCarrier.BASIC_PROPERTIES.is(p)) {
                    messageFacts(rec, properties.of(p));
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * Facts of an AMQP 1.0 client publish: {@link #ADDRESS} = the {@code Message}'s ({@link #MSG}) {@code to()}, else
     * the publisher's ({@link #THIS}) {@code address} field; {@link #MSG_ID}.
     */
    static SpyProcessor amqp1Publish(final Dyn dyn) {
        return rec -> {
            try {
                Object m = rec.get(MSG);
                String to = null;
                if (isA(m, Amqp1Carrier.MESSAGE)) {
                    to = string(dyn.call(m, "to"));
                    put(rec, MSG_ID, string(dyn.call(m, "messageId")));
                }
                if (to == null) {
                    Object p = rec.get(THIS);
                    to = isA(p, AMQP1_PUBLISHER) ? string(dyn.field(p, "address")) : null;
                }
                put(rec, ADDRESS, to);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * Facts of an AMQP 1.0 client delivery: {@link #QUEUE} = {@code consumer.queue} of the {@code Consumer.Context}
     * in {@link #CTX} (absent for a pre-settled context), {@link #MSG_ID} of the {@code Message} in {@link #MSG}.
     */
    static SpyProcessor amqp1Delivery(final Dyn dyn) {
        return rec -> {
            try {
                Object c = rec.get(CTX);
                put(rec, QUEUE, c != null ? string(dyn.get(c, "consumer", "queue")) : null);
                Object m = rec.get(MSG);
                put(rec, MSG_ID, isA(m, Amqp1Carrier.MESSAGE) ? string(dyn.call(m, "messageId")) : null);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** The {@code Envelope} in {@link #ENV}: {@link #EXCH}, {@link #RKEY}, {@link #DELIVERY_TAG}. */
    static SpyProcessor envelope(Dyn dyn) {
        final DynView<RabbitEnvelopeView> envelope = dyn.view(RabbitEnvelopeView.class);
        return rec -> {
            try {
                Object env = rec.get(ENV);
                if (ENVELOPE_TYPE.is(env)) {
                    RabbitEnvelopeView v = envelope.of(env);
                    put(rec, EXCH, string(v.getExchange()));
                    put(rec, RKEY, string(v.getRoutingKey()));
                    Object tag = v.getDeliveryTag();
                    put(rec, DELIVERY_TAG, tag instanceof Number ? tag : null);
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * {@link #SERVER_ADDR} ({@code InetAddress.getHostAddress()}: no lookup), {@link #SERVER_PORT} and
     * {@link #CLIENT_ID} of the connection of the channel in {@link #CHANNEL}.
     */
    static SpyProcessor server(Dyn dyn) {
        final DynView<RabbitChannelView> channel = dyn.view(RabbitChannelView.class);
        final DynView<RabbitConnectionView> connection = dyn.view(RabbitConnectionView.class);
        return rec -> {
            try {
                Object ch = rec.get(CHANNEL);
                Object conn = CHANNEL_TYPE.is(ch) ? channel.of(ch).getConnection() : null;
                if (CONNECTION_TYPE.is(conn)) {
                    RabbitConnectionView v = connection.of(conn);
                    Object addr = v.getAddress();
                    put(rec, SERVER_ADDR, addr instanceof InetAddress ? ((InetAddress) addr).getHostAddress() : null);
                    Object port = v.getPort();
                    put(rec, SERVER_PORT, port instanceof Number && ((Number) port).intValue() > 0 ? port : null);
                    put(rec, CLIENT_ID, string(v.getId()));
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** {@link #CHANNEL} of the consumer in {@link #THIS} when it is a {@code DefaultConsumer}. */
    static SpyProcessor consumerChannel(final Dyn dyn) {
        return rec -> {
            try {
                Object c = rec.get(THIS);
                if (DEFAULT_CONSUMER.is(c)) {
                    put(rec, CHANNEL, dyn.call(c, "getChannel"));
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * Drops the record (returns null) when the runtime class of the consumer in {@link #THIS} is one of
     * {@link #INTERNAL_CONSUMERS}; by class name only.
     */
    static SpyProcessor consumerFilter() {
        return rec -> {
            try {
                Object c = rec.get(THIS);
                if (c != null) {
                    String name = c.getClass().getName();
                    for (String p : INTERNAL_CONSUMERS) {
                        if (name.startsWith(p)) {
                            return null;
                        }
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * The data of {@code executeListener} in {@link #DATA}: a {@code List} goes to {@link #BATCH} with its size in
     * {@link #BATCH_SIZE} and its first element in {@link #MSG}; anything else is the message ({@link #MSG}).
     */
    static SpyProcessor listenerData() {
        return rec -> {
            try {
                Object d = rec.get(DATA);
                if (d instanceof List) {
                    List<?> l = (List<?>) d;
                    int n = l.size();
                    rec.put(BATCH, l);
                    rec.put(BATCH_SIZE, n);
                    put(rec, MSG, n > 0 ? l.get(0) : null);
                } else {
                    put(rec, MSG, d);
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * Adds the consumed messages of a consumer root to {@code messaging.client.consumed.messages}: the batch size
     * ({@link #BATCH_SIZE}), else one; labels from the record. Never throws.
     */
    static SpyProcessor countConsumed(final MessagingMetrics mm) {
        return rec -> {
            try {
                Object n = rec.get(BATCH_SIZE);
                long delta = n instanceof Number ? ((Number) n).longValue() : 1L;
                if (delta > 0) {
                    mm.consumed().add(delta, string(rec.get(MessagingMetrics.SYSTEM)),
                        string(rec.get(MessagingMetrics.OPERATION)), string(rec.get(MessagingMetrics.DESTINATION)),
                        string(rec.get(MessagingMetrics.GROUP)));
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }
}
