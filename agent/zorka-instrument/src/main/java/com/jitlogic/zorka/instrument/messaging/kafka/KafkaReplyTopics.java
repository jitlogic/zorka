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
package com.jitlogic.zorka.instrument.messaging.kafka;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The names of the reply topics of request/reply over Kafka ({@code ReplyingKafkaTemplate}) this process knows: fed
 * by the requester's {@code sendAndReceive} and by the replying side's consumed records (their {@code kafka_replyTopic}
 * header). A reply topic is a per-requester destination, so metrics label it
 * {@link com.jitlogic.zorka.instrument.messaging.MessagingDestinations#TEMPORARY}; Spans keep its name and are flagged
 * {@code messaging.destination.temporary}. One instance per Module instance, bounded: beyond {@link #MAX} names new
 * ones are not added.
 */
final class KafkaReplyTopics {

    /** The most names kept. */
    static final int MAX = 256;

    private final Set<String> names = ConcurrentHashMap.newKeySet();

    /** Remembers a reply topic; null, empty names and names beyond {@link #MAX} are ignored. */
    void register(String topic) {
        if (topic == null || topic.isEmpty() || names.contains(topic)) {
            return;
        }
        synchronized (names) {
            if (names.size() < MAX) {
                names.add(topic);
            }
        }
    }

    /** True for a topic registered as a reply topic. Lock-free; false while nothing is registered. */
    boolean isReply(String topic) {
        return topic != null && !names.isEmpty() && names.contains(topic);
    }
}
