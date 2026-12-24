package io.lettuce.core;

public class RedisCommandTimeoutException extends RuntimeException {

    public RedisCommandTimeoutException(String message) {
        super(message);
    }
}
