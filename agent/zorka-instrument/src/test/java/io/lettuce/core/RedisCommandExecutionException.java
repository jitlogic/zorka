package io.lettuce.core;

public class RedisCommandExecutionException extends RuntimeException {

    public RedisCommandExecutionException(String message) {
        super(message);
    }
}
