package org.springframework.ai.retry;

/**
 * Not the Spring AI class: a fixture under its name. Spring AI puts the provider's response body, which quotes the
 * prompt, into the message of this exception.
 */
public class NonTransientAiException extends RuntimeException {

    public NonTransientAiException(String message) {
        super(message);
    }
}
