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

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.messaging.AmqpAddress;
import com.jitlogic.zorka.instrument.messaging.MessagingDestinations;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;


/**
 * Destinations of RabbitMQ (AMQP 0-9-1) messages, as the Spans and the metric labels of {@code messaging/rabbit}
 * name them (OpenTelemetry semantic conventions v1.37):
 * <ul>
 *   <li>Span name: publish {@code {exchange}:{routing key}}, one part when the other is empty, {@value #DEFAULT}
 *       for the default exchange without routing key; consume {@code {exchange}:{routing key}:{queue}} without
 *       empty parts.</li>
 *   <li>AMQP 1.0 client: the queue or exchange of the address v2 ({@code /queues/<q>},
 *       {@code /exchanges/<e>[/<routing key>]}, percent-decoded; any other address as given), the routing key
 *       apart; a consumer's destination is its queue.</li>
 *   <li>Flags: temporary when the routing key or the queue starts with {@value #REPLY_TO} (direct reply-to);
 *       anonymous when it starts with {@code amq.gen-}, {@code spring.gen-} or {@code client.gen-} (server-,
 *       Spring- or AMQP 1.0 client-named queues). For AMQP 1.0 the flags come from the parsed name only.</li>
 *   <li>Metric label (bounded: routing keys of topic exchanges may carry ids): the queue where it is known (Spring
 *       listener, AMQP 1.0 address or consumer), else the exchange, or the routing key for the default exchange
 *       (= the queue); temporary and
 *       anonymous destinations are {@link MessagingDestinations#TEMPORARY}.</li>
 * </ul>
 * Pure functions, and a processor that never throws.
 */
public final class RabbitDestinations {

    /** Name of the default exchange without a routing key. */
    public static final String DEFAULT = "amq.default";

    static final String REPLY_TO = "amq.rabbitmq.reply-to";

    /** What the processor of {@link #into} reads. */
    public enum Kind {
        /** A publish: exchange and routing key. */
        PUBLISH,
        /** A Spring listener: exchange, routing key and queue; labelled by the queue. */
        LISTENER,
        /** An amqp-client consumer: exchange and routing key of the envelope (no queue name). */
        CONSUMER,
        /** An AMQP 1.0 client publish: the address ({@link RabbitFacts#ADDRESS}). */
        AMQP1_PUBLISH,
        /** An AMQP 1.0 client consumer: its queue ({@link RabbitFacts#QUEUE}). */
        AMQP1_CONSUMER
    }

    /** A destination: name, flags, metric label and (AMQP 1.0 exchange addresses) the routing key. */
    public static final class Destination {
        private final String name;
        private final boolean temporary;
        private final boolean anonymous;
        private final String label;
        private final String routingKey;

        Destination(String name, boolean temporary, boolean anonymous, String label) {
            this(name, temporary, anonymous, label, null);
        }

        Destination(String name, boolean temporary, boolean anonymous, String label, String routingKey) {
            this.name = name;
            this.temporary = temporary;
            this.anonymous = anonymous;
            this.label = MessagingDestinations.label(label, temporary, anonymous);
            this.routingKey = routingKey;
        }

        public String name() {
            return name;
        }

        public boolean temporary() {
            return temporary;
        }

        public boolean anonymous() {
            return anonymous;
        }

        public String label() {
            return label;
        }

        /** @return the routing key of an AMQP 1.0 exchange address, else null */
        public String routingKey() {
            return routingKey;
        }
    }

    private RabbitDestinations() {
    }

    /** The destination of a publish to {@code exchange} with {@code routingKey} (null counts as empty). */
    public static Destination publish(String exchange, String routingKey) {
        String ex = nn(exchange);
        String rk = nn(routingKey);
        String name;
        if (ex.isEmpty()) {
            name = rk.isEmpty() ? DEFAULT : rk;
        } else {
            name = rk.isEmpty() ? ex : ex + ':' + rk;
        }
        return new Destination(name, temporary(rk), anonymous(rk), exchangeLabel(ex, rk));
    }

    /**
     * The destination of a consumed message.
     *
     * @param queueLabel label by the queue (when it is known), else by the exchange rule of {@link #publish}
     */
    public static Destination consume(String exchange, String routingKey, String queue, boolean queueLabel) {
        String ex = nn(exchange);
        String rk = nn(routingKey);
        String q = nn(queue);
        StringBuilder sb = new StringBuilder();
        for (String part : new String[]{ex, rk, q}) {
            if (!part.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append(':');
                }
                sb.append(part);
            }
        }
        String name = sb.length() > 0 ? sb.toString() : DEFAULT;
        String label = queueLabel && !q.isEmpty() ? q : exchangeLabel(ex, rk);
        return new Destination(name, temporary(rk) || temporary(q), anonymous(rk) || anonymous(q), label);
    }

    /**
     * The destination of an AMQP 1.0 address (a message's {@code to}, a publisher's address): the queue or exchange
     * it names, with the routing key of an exchange address; flags and label by that name.
     */
    public static Destination amqp1(String address) {
        AmqpAddress a = AmqpAddress.parse(address);
        String n = a.name();
        return new Destination(n, temporary(n), anonymous(n), n, a.routingKey());
    }

    /** The destination of an AMQP 1.0 consumer of {@code queue}. */
    public static Destination amqp1Queue(String queue) {
        return new Destination(queue, temporary(queue), anonymous(queue), queue);
    }

    /** True for a direct reply-to pseudo queue ({@value #REPLY_TO}...). */
    public static boolean temporary(String s) {
        return s != null && s.startsWith(REPLY_TO);
    }

    /**
     * True for a server-named ({@code amq.gen-}), Spring-named ({@code spring.gen-}) or AMQP 1.0 client-named
     * ({@code client.gen-}) queue.
     */
    public static boolean anonymous(String s) {
        return s != null && (s.startsWith("amq.gen-") || s.startsWith("spring.gen-") || s.startsWith("client.gen-"));
    }

    private static String exchangeLabel(String ex, String rk) {
        if (!ex.isEmpty()) {
            return ex;
        }
        return rk.isEmpty() ? DEFAULT : rk;
    }

    private static String nn(String s) {
        return s != null ? s : "";
    }

    /**
     * Puts the destination of the record's {@link RabbitFacts#EXCH}, {@link RabbitFacts#RKEY} and (for
     * {@link Kind#LISTENER}) {@link RabbitFacts#QUEUE} (AMQP 1.0: {@link RabbitFacts#ADDRESS} of a publish, the
     * {@link RabbitFacts#QUEUE} of a consumer) into {@link RabbitFacts#DEST_NAME},
     * {@link RabbitFacts#DEST_TEMP} and {@link RabbitFacts#DEST_ANON} ({@code Boolean.TRUE} or absent) and the
     * metric label {@link MessagingMetrics#DESTINATION}. Never throws.
     */
    public static SpyProcessor into(final Kind kind) {
        return rec -> {
            try {
                Destination d;
                String rk;
                if (kind == Kind.AMQP1_PUBLISH) {
                    d = amqp1(RabbitFacts.string(rec.get(RabbitFacts.ADDRESS)));
                    rk = d.routingKey();
                } else if (kind == Kind.AMQP1_CONSUMER) {
                    d = amqp1Queue(RabbitFacts.string(rec.get(RabbitFacts.QUEUE)));
                    rk = null;
                } else {
                    String ex = RabbitFacts.string(rec.get(RabbitFacts.EXCH));
                    rk = RabbitFacts.string(rec.get(RabbitFacts.RKEY));
                    d = kind == Kind.PUBLISH ? publish(ex, rk)
                        : consume(ex, rk, RabbitFacts.string(rec.get(RabbitFacts.QUEUE)), kind == Kind.LISTENER);
                }
                RabbitFacts.put(rec, RabbitFacts.DEST_NAME, d.name());
                RabbitFacts.put(rec, RabbitFacts.DEST_TEMP, d.temporary() ? Boolean.TRUE : null);
                RabbitFacts.put(rec, RabbitFacts.DEST_ANON, d.anonymous() ? Boolean.TRUE : null);
                RabbitFacts.put(rec, RabbitFacts.RKEY_ATTR, rk != null && !rk.isEmpty() ? rk : null);
                RabbitFacts.put(rec, MessagingMetrics.DESTINATION, d.label());
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }
}
