package org.springframework.core.retry;

/** Fake of a retryable operation of Spring Framework 7. */
public interface Retryable<R> {

    R execute() throws Throwable;

    default String getName() {
        return getClass().getName();
    }
}
