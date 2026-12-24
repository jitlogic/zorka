package org.springframework.retry;

/** Fake of spring-retry's policy. */
public interface RetryPolicy {

    int getMaxAttempts();

    RetryContext open();

    boolean canRetry(RetryContext context);

    void registerThrowable(RetryContext context, Throwable thrown);

    void close(RetryContext context);
}
