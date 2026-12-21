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
package com.jitlogic.zorka.instrument.messaging.pulsar;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Record fields and small glue of the {@code messaging/pulsar} Probes. No method throws into the application. */
final class PulsarFields {

    static final String THIS = "THIS";
    /** The message of a send or of a single-message listener call. */
    static final String MSG = "MSG";
    /** The send callback: key of the send Async Span. */
    static final String CB = "CB";
    static final String ERR = "ERR";
    static final String CONSUMER = "CONSUMER";
    /** The argument of a batch listener ({@code List}) or of a negative acknowledgement. */
    static final String ARG = "ARG";
    /** The value a receive returned. */
    static final String RET = "RET";
    /** Agent-owned copy ({@code Object[]}) of the messages of a call: one, a batch or a received batch. */
    static final String MSGS = "MSGS";
    /** Number of messages of the call ({@code Integer}). */
    static final String COUNT = "COUNT";
    static final String PARTITION = "PARTITION";
    static final String MSG_ID = "MSG_ID";
    static final String REDELIVERY = "REDELIVERY";

    static final String SYSTEM = "pulsar";

    static final String ATTR_PARTITION = "messaging.destination.partition.id";
    static final String ATTR_REDELIVERY = "messaging.pulsar.message.redelivery_count";
    static final String ATTR_BATCH_COUNT = "messaging.batch.message_count";

    private static final String PARTITION_SUFFIX = "-partition-";

    /** At most this many messages are copied out of a batch. */
    static final int MAX_MESSAGES = 100000;

    private PulsarFields() {
    }

    /**
     * Puts the destination ({@link MessagingMetrics#DESTINATION}: the full topic name without a
     * {@code -partition-<n>} suffix) and {@link #PARTITION} ({@code <n>}) of a topic name; nothing for null.
     */
    static void topic(Map<String, Object> rec, String name) {
        String topic = fullName(name);
        String dest = destination(topic);
        if (dest == null) {
            return;
        }
        rec.put(MessagingMetrics.DESTINATION, dest);
        if (dest.length() < topic.length()) {
            rec.put(PARTITION, topic.substring(dest.length() + PARTITION_SUFFIX.length()));
        }
    }

    /**
     * The full name of a topic as the client completes a short one ({@code TopicName}): {@code t} is
     * {@code persistent://public/default/t}, {@code tenant/ns/t} is {@code persistent://tenant/ns/t}; other names as
     * they are.
     */
    static String fullName(String topic) {
        if (topic == null || topic.indexOf("://") >= 0) {
            return topic;
        }
        int slashes = 0;
        for (int i = 0; i < topic.length(); i++) {
            if (topic.charAt(i) == '/') {
                slashes++;
            }
        }
        return slashes == 0 ? "persistent://public/default/" + topic
            : slashes == 2 ? "persistent://" + topic : topic;
    }

    /** The destination of a topic name: its {@linkplain #fullName full name} without partition suffix. */
    static String destination(String name) {
        String topic = fullName(name);
        if (topic == null) {
            return null;
        }
        int i = topic.lastIndexOf(PARTITION_SUFFIX);
        return i > 0 && i + PARTITION_SUFFIX.length() < topic.length()
            && digits(topic, i + PARTITION_SUFFIX.length()) ? topic.substring(0, i) : topic;
    }

    private static boolean digits(String s, int from) {
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * An agent-owned copy of the elements of an {@code Iterable} (a {@code List} or a {@code Messages}); what was
     * copied before a failing iteration, or an empty array.
     */
    static Object[] copy(Object iterable) {
        List<Object> ret = new ArrayList<Object>();
        if (iterable instanceof Iterable) {
            try {
                for (Object o : (Iterable<?>) iterable) {
                    if (ret.size() >= MAX_MESSAGES) {
                        break;
                    }
                    if (o != null) {
                        ret.add(o);
                    }
                }
            } catch (Throwable e) {
                // what was copied so far
            }
        }
        return ret.toArray();
    }

    /** True when the class or one of its supertypes implements an interface of this name (no class loading). */
    static boolean implementsInterface(Class<?> c, String name) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            if (hasInterface(k, name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasInterface(Class<?> c, String name) {
        for (Class<?> i : c.getInterfaces()) {
            if (name.equals(i.getName()) || hasInterface(i, name)) {
                return true;
            }
        }
        return false;
    }

    /** The message view of an object, or null. */
    static PulsarMessage message(Dyn dyn, Object o) {
        return o != null ? dyn.as(PulsarMessage.class, o) : null;
    }

    static String string(Object o) {
        return o instanceof String ? (String) o : null;
    }

    /** The trace context headers among the properties of a received message, into the record. */
    static void contextHeaders(Map<String, Object> rec, PulsarMessage m) {
        for (String name : Tracer.CTX_HEADERS) {
            String v = m.getProperty(name);
            if (v != null) {
                rec.put(name, v);
            }
        }
    }
}
