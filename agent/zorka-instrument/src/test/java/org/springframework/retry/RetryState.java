package org.springframework.retry;

/** Fake of the key of a stateful retry. */
public interface RetryState {

    Object getKey();
}
