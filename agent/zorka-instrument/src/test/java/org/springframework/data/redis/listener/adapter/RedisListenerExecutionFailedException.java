package org.springframework.data.redis.listener.adapter;

/** Fake: Spring's wrapper of what a listener method threw. */
public class RedisListenerExecutionFailedException extends RuntimeException {

    public RedisListenerExecutionFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
