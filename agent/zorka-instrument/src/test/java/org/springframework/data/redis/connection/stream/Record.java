package org.springframework.data.redis.connection.stream;

/** Fake: one record of a stream. */
public interface Record<S, V> {
    S getStream();

    V getValue();
}
