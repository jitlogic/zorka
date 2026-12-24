package org.springframework.retry.policy;

import org.springframework.retry.RetryContext;
import org.springframework.retry.RetryPolicy;
import org.springframework.retry.context.RetryContextSupport;

/** Fake of spring-retry's policy of a number of attempts; its context class is private, as the real one's. */
public class SimpleRetryPolicy implements RetryPolicy {

    private final int maxAttempts;

    public SimpleRetryPolicy(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    @Override
    public int getMaxAttempts() {
        return maxAttempts;
    }

    @Override
    public RetryContext open() {
        return new SimpleRetryContext();
    }

    @Override
    public boolean canRetry(RetryContext context) {
        return context.getRetryCount() < maxAttempts;
    }

    @Override
    public void registerThrowable(RetryContext context, Throwable thrown) {
        ((SimpleRetryContext) context).registerThrowable(thrown);
    }

    @Override
    public void close(RetryContext context) {
    }

    private static final class SimpleRetryContext extends RetryContextSupport {
    }
}
