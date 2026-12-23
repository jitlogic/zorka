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
package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.messaging.MessagingDestinations;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * JMS destinations without vendor glue: whether a destination is a queue or a topic, and temporary, comes from the
 * names of its runtime class's supertypes ({@code javax.jms} and {@code jakarta.jms} {@code Queue}, {@code Topic},
 * {@code TemporaryQueue}, {@code TemporaryTopic}), walked once per class and kept in a {@link ClassValue}; the name
 * is {@code getQueueName()} or {@code getTopicName()}. No class is loaded.
 */
public final class JmsDestinations {

    /** Kind bit: a queue. */
    static final int QUEUE = 1;
    /** Kind bit: a topic. */
    static final int TOPIC = 2;
    /** Kind bit: a temporary queue or topic. */
    static final int TEMPORARY = 4;

    /** Record field of the destination name. */
    static final String DEST_NAME = "DEST_NAME";
    /** Record field of the temporary flag ({@code Boolean}). */
    static final String DEST_TEMP = "DEST_TEMP";

    private static final Map<String, Integer> KIND_NAMES = kindNames();

    private static final ClassValue<Integer> KINDS = new ClassValue<Integer>() {
        @Override
        protected Integer computeValue(Class<?> type) {
            return kindOf(type);
        }
    };

    private JmsDestinations() {
    }

    private static Map<String, Integer> kindNames() {
        Map<String, Integer> m = new HashMap<String, Integer>();
        for (String ns : new String[]{"javax.jms.", "jakarta.jms."}) {
            m.put(ns + "Queue", QUEUE);
            m.put(ns + "Topic", TOPIC);
            m.put(ns + "TemporaryQueue", QUEUE | TEMPORARY);
            m.put(ns + "TemporaryTopic", TOPIC | TEMPORARY);
        }
        return m;
    }

    private static int kindOf(Class<?> type) {
        int kind = 0;
        Deque<Class<?>> todo = new ArrayDeque<Class<?>>();
        Set<Class<?>> seen = new HashSet<Class<?>>();
        todo.add(type);
        while (!todo.isEmpty()) {
            Class<?> c = todo.poll();
            if (!seen.add(c)) {
                continue;
            }
            Integer k = KIND_NAMES.get(c.getName());
            if (k != null) {
                kind |= k;
            }
            if (c.getSuperclass() != null) {
                todo.add(c.getSuperclass());
            }
            for (Class<?> i : c.getInterfaces()) {
                todo.add(i);
            }
        }
        return kind;
    }

    /** @return the kind bits of a destination object; 0 for null or anything that is no queue or topic */
    static int kind(Object dest) {
        return dest != null ? KINDS.get(dest.getClass()) : 0;
    }

    /** @return the queue or topic name of a destination, or null */
    static String name(Dyn dyn, Object dest) {
        int kind = kind(dest);
        Object name = (kind & QUEUE) != 0 ? dyn.as(JmsQueueView.class, dest).getQueueName()
            : (kind & TOPIC) != 0 ? dyn.as(JmsTopicView.class, dest).getTopicName() : null;
        return name != null ? name.toString() : null;
    }

    /**
     * @return for the destination in {@code destField}: its name in {@link #DEST_NAME}, its temporary flag in
     *         {@link #DEST_TEMP} and the metric label in {@link MessagingMetrics#DESTINATION} ({@code (temporary)}
     *         for a temporary destination); nothing without a destination; never throws
     */
    static SpyProcessor into(final Dyn dyn, final String destField) {
        return rec -> {
            try {
                Object dest = rec.get(destField);
                if (dest != null) {
                    boolean temporary = (kind(dest) & TEMPORARY) != 0;
                    String name = name(dyn, dest);
                    rec.put(DEST_NAME, name);
                    rec.put(DEST_TEMP, temporary);
                    rec.put(MessagingMetrics.DESTINATION, MessagingDestinations.label(name, temporary, false));
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }
}
