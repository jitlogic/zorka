package org.springframework.data.redis.connection;

/** Fake: a pub/sub listener; the container hands over the channel where there is no pattern. */
public interface MessageListener {
    void onMessage(Message message, byte[] pattern);
}
