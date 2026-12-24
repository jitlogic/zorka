package org.springframework.retry;

/** Fake of the recovery of an exhausted operation. */
public interface RecoveryCallback<T> {

    T recover(RetryContext context) throws Exception;
}
