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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.util.Locale;
import java.util.Map;

/**
 * Record fields and processors shared by the Probes of {@code messaging/amqp}. Every processor reads application
 * objects through {@link Dyn} only and never throws into the application.
 */
final class AmqpFields {

    /** The instance of the hooked method. */
    static final String THIS = "THIS";
    /** The message of a send. */
    static final String MSG = "MSG";
    /** The Tracker of a send: key of the settle Async Span. */
    static final String TRACKER = "TRACKER";
    /** A delivery (listener, receive, disposition). */
    static final String DELIVERY = "DELIVERY";
    /** The link of a destination (sender, receiver). */
    static final String LINK = "LINK";

    /** Destination name of the Span and its flags ({@code Boolean.TRUE} or absent). */
    static final String DEST = "DEST";
    static final String DEST_TEMP = "DEST_TEMP";
    static final String DEST_ANON = "DEST_ANON";
    static final String MSG_ID = "MSG_ID";
    static final String SERVER_ADDR = "SERVER_ADDR";
    static final String SERVER_PORT = "SERVER_PORT";

    /** Value of {@code messaging.amqp.disposition}. */
    static final String DISPOSITION = "DISPOSITION";

    static final String ATTR_DISPOSITION = "messaging.amqp.disposition";

    private AmqpFields() {
    }

    /**
     * The destination of a link (and of a message, for a send) into {@link #DEST}, {@link #DEST_TEMP},
     * {@link #DEST_ANON} and the metric label {@link MessagingMetrics#DESTINATION}; for a sender also the message id
     * and the server address and port of the connection (read from the client's objects, without I/O). A getter that
     * throws (a closed link) leaves its part unset.
     */
    static final class Target implements SpyProcessor {

        private final Dyn dyn;
        private final String linkField;
        private final String msgField;
        private final boolean sender;

        /**
         * @param linkField field of the sender or receiver
         * @param msgField  field of the message whose {@code to} wins over the link's address, or null
         * @param sender    the link is a sender: no address means an anonymous sender; reads id and server too
         */
        Target(Dyn dyn, String linkField, String msgField, boolean sender) {
            this.dyn = dyn;
            this.linkField = linkField;
            this.msgField = msgField;
            this.sender = sender;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> rec) {
            try {
                Object link = rec.get(linkField);
                Object msg = msgField != null ? rec.get(msgField) : null;
                String to = msg != null ? string(callOrNull(msg, "to")) : null;
                boolean addressRead = true;
                String address = null;
                try {
                    address = link != null ? string(dyn.callOrThrow(link, "address")) : null;
                } catch (Throwable e) {
                    addressRead = false;
                }
                boolean anonymous = sender && link != null && addressRead && address == null;
                boolean dynamic = link != null && Boolean.TRUE.equals(dyn.call(link, "isDynamic"));
                AmqpDestinations.Destination d = AmqpDestinations.of(to, address, anonymous, dynamic);
                put(rec, DEST, d.name());
                put(rec, DEST_TEMP, d.temporary() ? Boolean.TRUE : null);
                put(rec, DEST_ANON, d.anonymous() ? Boolean.TRUE : null);
                put(rec, MessagingMetrics.DESTINATION, d.name() != null ? d.label() : null);
                if (sender) {
                    if (msg != null) {
                        put(rec, MSG_ID, string(callOrNull(msg, "messageId")));
                    }
                    put(rec, SERVER_ADDR, string(dyn.get(link, "connection", "transport", "host")));
                    Object port = dyn.get(link, "connection", "transport", "port");
                    put(rec, SERVER_PORT, port instanceof Number && ((Number) port).intValue() > 0 ? port : null);
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        }

        private Object callOrNull(Object obj, String method) {
            try {
                return dyn.callOrThrow(obj, method);
            } catch (Throwable e) {
                return null;
            }
        }
    }

    /**
     * Puts the disposition of a settled tracker or delivery into {@link #DISPOSITION}: the lower-case name of the
     * state's type ({@code accepted}, {@code rejected}, {@code released}, {@code modified}, {@code transactional}),
     * {@code settled} for one without a state.
     */
    static String disposition(Dyn dyn, Object state) {
        if (state == null) {
            return "settled";
        }
        Object type = dyn.call(state, "getType");
        if (type instanceof Enum) {
            return ((Enum<?>) type).name().toLowerCase(Locale.ROOT);
        }
        return type != null ? type.toString().toLowerCase(Locale.ROOT) : "settled";
    }

    /**
     * True for an outcome that is a failure of the delivery: {@code rejected}, {@code released}, {@code modified}.
     * Not {@code transactional} (the outcome of a send inside a transaction is inside that state, which the Module
     * does not read: transactions are not covered) and not {@code settled} (no outcome).
     */
    static boolean failed(String disposition) {
        return "rejected".equals(disposition) || "released".equals(disposition) || "modified".equals(disposition);
    }

    /**
     * Puts the metric label {@link MessagingMetrics#DESTINATION} from the destination name in {@link #DEST} and the
     * temporary flag in {@link #DEST_TEMP} (a {@code Boolean}, or the String {@code "true"} as read back from an
     * Async Span); see {@link AmqpDestinations#label}. Never throws.
     */
    static SpyProcessor labelFromSpan() {
        return rec -> {
            try {
                Object name = rec.get(DEST);
                Object temp = rec.get(DEST_TEMP);
                if (name != null) {
                    rec.put(MessagingMetrics.DESTINATION, AmqpDestinations.label(name.toString(),
                        Boolean.TRUE.equals(temp) || "true".equals(temp)));
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** Passes records whose field holds a value (by reference: an application object's {@code equals} is never called). */
    static SpyProcessor present(final String field) {
        return rec -> rec.get(field) != null ? rec : null;
    }

    static void put(Map<String, Object> rec, String field, Object value) {
        if (value != null) {
            rec.put(field, value);
        } else {
            rec.remove(field);
        }
    }

    static String string(Object v) {
        return v != null ? v.toString() : null;
    }

    /**
     * Runs a chain on a copy of the record and passes the record on unchanged: for an end chain that runs inside the
     * Probe of another operation (its error marking and labels stay out of that operation's record).
     */
    static SpyProcessor isolated(final SpyProcessor... chain) {
        return rec -> {
            try {
                Map<String, Object> r = new java.util.HashMap<String, Object>(rec);
                for (SpyProcessor p : chain) {
                    if (p != null && (r = p.process(r)) == null) {
                        break;
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }
}
