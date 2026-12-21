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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Failed deliveries per record, for {@code messaging.kafka.delivery_attempt}: the attempt of a record is 1 plus the
 * failures seen for (group, topic, partition, offset) in this process. A failed attempt adds one; a successful
 * attempt or a dead-letter publish drops the entry. Bounded: beyond {@link #MAX} entries the oldest is evicted.
 * Independent of the container's own delivery counting, so it needs no error handler internals; a record redelivered
 * to another process starts again at 1. Lookups take no lock while nothing is kept.
 */
final class KafkaAttempts {

    /** The most records kept. */
    static final int MAX = 1024;

    private final Map<String, Integer> failures = new LinkedHashMap<String, Integer>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
            return size() > MAX;
        }
    };

    private volatile int size;

    /** The key of a record. */
    static String key(String group, String topic, String partition, long offset) {
        return group + '\u0000' + topic + '\u0000' + partition + '\u0000' + offset;
    }

    /** @return the attempt the next delivery of the record is: 1 plus its failures */
    int attempt(String key) {
        if (size == 0 || key == null) {
            return 1;
        }
        synchronized (this) {
            Integer n = failures.get(key);
            return n == null ? 1 : n + 1;
        }
    }

    /** One more failed attempt of the record. */
    void fail(String key) {
        if (key == null) {
            return;
        }
        synchronized (this) {
            Integer n = failures.get(key);
            failures.put(key, n == null ? 1 : n + 1);
            size = failures.size();
        }
    }

    /** The record is done (delivered, or published to a dead-letter topic). */
    void drop(String key) {
        if (size == 0 || key == null) {
            return;
        }
        synchronized (this) {
            failures.remove(key);
            size = failures.size();
        }
    }
}
