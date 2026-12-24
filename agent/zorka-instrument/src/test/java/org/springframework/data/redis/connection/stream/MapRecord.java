package org.springframework.data.redis.connection.stream;

import java.util.Map;

/** Fake: a record of fields. */
public interface MapRecord<S, K, V> extends Record<S, Map<K, V>> {
}
