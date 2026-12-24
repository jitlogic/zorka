package org.springframework.retry;

/** Fake of one attempt. */
public interface RetryCallback<T> {

    T doWithRetry(RetryContext context) throws Exception;
}
