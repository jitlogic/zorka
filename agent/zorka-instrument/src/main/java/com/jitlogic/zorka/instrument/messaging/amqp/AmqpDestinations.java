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
package com.jitlogic.zorka.instrument.messaging.amqp;

import com.jitlogic.zorka.instrument.messaging.AmqpAddress;
import com.jitlogic.zorka.instrument.messaging.MessagingDestinations;

/**
 * Destination names and flags of AMQP 1.0 addresses. RabbitMQ 4's address v2 form names a queue
 * ({@code /queues/<q>}) or an exchange ({@code /exchanges/<e>[/<routing key>]}), percent-encoded; the Span's
 * destination is that queue or exchange. Addresses of other brokers are kept as given.
 * <p>
 * A node is temporary when its link was opened dynamically (the broker named it) or when it is RabbitMQ's direct
 * reply-to queue ({@code amq.rabbitmq.reply-to.*}); it is anonymous when the sender is anonymous (no address of its
 * own) or when it is a server-named queue ({@code amq.gen-*}). A temporary node and a server-named queue label
 * metrics {@link MessagingDestinations#TEMPORARY}; an anonymous sender writing to a named queue keeps the queue's
 * name as its label (the name is stable, only the link has no address).
 */
public final class AmqpDestinations {

    private static final String REPLY_TO = "amq.rabbitmq.reply-to";
    private static final String SERVER_NAMED = "amq.gen-";

    /** A resolved destination: Span name, flags and metric label. */
    public static final class Destination {
        private final String name;
        private final boolean temporary;
        private final boolean anonymous;

        Destination(String name, boolean temporary, boolean anonymous) {
            this.name = name;
            this.temporary = temporary;
            this.anonymous = anonymous;
        }

        /** @return the destination name of the Span (null when unknown) */
        public String name() {
            return name;
        }

        /** @return true for a dynamic node or RabbitMQ's direct reply-to */
        public boolean temporary() {
            return temporary;
        }

        /** @return true for an anonymous sender or a server-named queue */
        public boolean anonymous() {
            return anonymous;
        }

        /** @return the value of the metric label {@code messaging.destination.name} */
        public String label() {
            return AmqpDestinations.label(name, temporary);
        }
    }

    private AmqpDestinations() {
    }

    /**
     * @param messageTo       the message's {@code to} address (wins when set)
     * @param linkAddress     the address of the link
     * @param anonymousSender the link is an anonymous sender
     * @param dynamicLink     the link was opened dynamically
     */
    public static Destination of(String messageTo, String linkAddress, boolean anonymousSender, boolean dynamicLink) {
        String n = name(messageTo != null ? messageTo : linkAddress);
        return new Destination(n, temporary(dynamicLink, n), anonymous(anonymousSender, n));
    }

    /** @return the queue or exchange of a RabbitMQ v2 address, percent-decoded; any other address as given */
    public static String name(String address) {
        return AmqpAddress.parse(address).name();
    }

    /** @return true for a dynamic link or RabbitMQ's direct reply-to queue */
    public static boolean temporary(boolean dynamicLink, String name) {
        return dynamicLink || (name != null && name.startsWith(REPLY_TO));
    }

    /**
     * @return the metric label of a destination: {@link MessagingDestinations#TEMPORARY} for a temporary node or a
     * server-named queue, else the name
     */
    public static String label(String name, boolean temporary) {
        return MessagingDestinations.label(name, temporary, anonymous(false, name));
    }

    /** @return true for an anonymous sender or a server-named queue */
    public static boolean anonymous(boolean anonymousSender, String name) {
        return anonymousSender || (name != null && name.startsWith(SERVER_NAMED));
    }
}
