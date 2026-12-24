package org.springframework.core.retry;

/**
 * Fake of the loop of Framework 7's {@code execute}: the first attempt, then one call of
 * {@code MutableRetryState.increaseRetryCount} before each retry; success returns, exhaustion throws.
 */
public class RetryTemplate {

    private final int maxRetries;

    public RetryTemplate(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public <R> R execute(Retryable<? extends R> retryable) throws RetryException {
        MutableRetryState state = new MutableRetryState();
        Throwable last;
        try {
            return retryable.execute();
        } catch (Throwable e) {
            last = e;
        }
        while (state.getRetryCount() < maxRetries) {
            state.increaseRetryCount();
            try {
                return retryable.execute();
            } catch (Throwable e) {
                last = e;
            }
        }
        throw new RetryException(last);
    }

    private static class MutableRetryState {

        private int retryCount;

        public void increaseRetryCount() {
            retryCount++;
        }

        public int getRetryCount() {
            return retryCount;
        }
    }
}
