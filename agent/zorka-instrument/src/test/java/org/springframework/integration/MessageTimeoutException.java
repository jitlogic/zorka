package org.springframework.integration;

/** Fake of Spring Integration's exception, with its real name. */
public class MessageTimeoutException extends RuntimeException {

    public MessageTimeoutException(String message) {
        super(message);
    }
}
