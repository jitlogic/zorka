package org.springframework.data.redis.stream;

import org.springframework.data.redis.connection.stream.Record;

/** Fake: generic as the library's, so that javac makes the same bridge methods. */
public interface StreamListener<K, V extends Record<K, ?>> {
    void onMessage(V message);
}
