package io.github.resilience4j.retry.internal;

import io.github.resilience4j.retry.Retry;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fake with the counting of the real one: an {@code IllegalArgumentException} is not retried, the result
 * {@code "again"} is, and {@code onSuccess} stands for an event consumer told of a success after retries.
 */
public class RetryImpl implements Retry {

    private final String name;
    private final int maxAttempts;
    private final boolean failAfterMaxAttempts;
    private final Runnable onSuccess;

    public RetryImpl(String name, int maxAttempts, boolean failAfterMaxAttempts, Runnable onSuccess) {
        this.name = name;
        this.maxAttempts = maxAttempts;
        this.failAfterMaxAttempts = failAfterMaxAttempts;
        this.onSuccess = onSuccess;
    }

    public String getName() {
        return name;
    }

    @Override
    public Context context() {
        return new ContextImpl();
    }

    public final class ContextImpl implements Context {

        private final AtomicInteger numOfAttempts = new AtomicInteger(0);

        private ContextImpl() {
        }

        @Override
        public void onComplete() {
            int attempts = numOfAttempts.get();
            if (attempts > 0 && attempts < maxAttempts) {
                onSuccess.run();
            } else if (attempts >= maxAttempts && failAfterMaxAttempts) {
                throw new IllegalStateException("Retry '" + name + "' has exhausted all attempts");
            }
        }

        @Override
        public boolean onResult(Object result) {
            return "again".equals(result) && numOfAttempts.incrementAndGet() < maxAttempts;
        }

        @Override
        public void onError(Exception exception) throws Exception {
            if (exception instanceof IllegalArgumentException || numOfAttempts.incrementAndGet() >= maxAttempts) {
                throw exception;
            }
        }

        @Override
        public void onRuntimeError(RuntimeException exception) {
            if (exception instanceof IllegalArgumentException || numOfAttempts.incrementAndGet() >= maxAttempts) {
                throw exception;
            }
        }
    }
}
