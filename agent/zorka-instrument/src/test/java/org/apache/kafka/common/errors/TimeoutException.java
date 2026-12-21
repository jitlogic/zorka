package org.apache.kafka.common.errors;

/** In kafka-clients an {@code ApiException} (a {@code RuntimeException}). */
public class TimeoutException extends RuntimeException {

    public TimeoutException(String message) {
        super(message);
    }
}
