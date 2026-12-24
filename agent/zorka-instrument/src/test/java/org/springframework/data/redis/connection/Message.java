package org.springframework.data.redis.connection;

/** Fake: one pub/sub message. */
public interface Message {
    byte[] getBody();

    byte[] getChannel();
}
