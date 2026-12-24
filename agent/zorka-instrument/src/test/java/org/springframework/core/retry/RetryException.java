package org.springframework.core.retry;

/** Fake of the failure of an exhausted operation; its cause is the last attempt's. */
public class RetryException extends Exception {

    public RetryException(Throwable cause) {
        super("exhausted", cause);
    }
}
