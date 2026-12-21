package org.springframework.kafka.listener;

/** As spring-kafka: the listener's exception comes out of {@code invokeOnMessage} wrapped. */
public class ListenerExecutionFailedException extends RuntimeException {

    public ListenerExecutionFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
