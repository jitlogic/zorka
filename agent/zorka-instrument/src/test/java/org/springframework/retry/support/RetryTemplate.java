package org.springframework.retry.support;

import org.springframework.retry.RecoveryCallback;
import org.springframework.retry.RetryCallback;
import org.springframework.retry.RetryContext;
import org.springframework.retry.RetryPolicy;
import org.springframework.retry.RetryState;

import java.lang.reflect.UndeclaredThrowableException;

/**
 * Fake of the loop of spring-retry's {@code doExecute}, which closes every operation exactly once. It takes the
 * shape of 2.0.4 or, with {@code current}, of 2.0.13.
 */
public class RetryTemplate {

    private final RetryPolicy retryPolicy;
    private final boolean current;
    private final Runnable backOff;

    public RetryTemplate(RetryPolicy retryPolicy, boolean current, Runnable backOff) {
        this.retryPolicy = retryPolicy;
        this.current = current;
        this.backOff = backOff;
    }

    public final <T> T execute(RetryCallback<T> callback, RecoveryCallback<T> recovery, RetryState state)
            throws Exception {
        return doExecute(callback, recovery, state);
    }

    protected <T> T doExecute(RetryCallback<T> callback, RecoveryCallback<T> recovery, RetryState state)
            throws Exception {
        RetryContext context = retryPolicy.open();
        Throwable lastException = null;
        boolean exhausted = false;
        try {
            if (current && !context.hasAttribute(RetryContext.MAX_ATTEMPTS)) {
                context.setAttribute(RetryContext.MAX_ATTEMPTS, retryPolicy.getMaxAttempts());
            }
            while (retryPolicy.canRetry(context)) {
                try {
                    lastException = null;
                    return callback.doWithRetry(context);
                } catch (Throwable e) {
                    lastException = e;
                    retryPolicy.registerThrowable(context, e);
                    if (retryPolicy.canRetry(context)) {
                        backOff.run();
                    }
                    if (state != null) {
                        throw rethrow(e);
                    }
                }
            }
            exhausted = true;
            return handleRetryExhausted(recovery, context);
        } finally {
            close(retryPolicy, context, state, lastException == null || exhausted);
        }
    }

    protected void close(RetryPolicy policy, RetryContext context, RetryState state, boolean succeeded) {
        policy.close(context);
    }

    private <T> T handleRetryExhausted(RecoveryCallback<T> recovery, RetryContext context) throws Exception {
        context.setAttribute(RetryContext.EXHAUSTED, true);
        if (recovery != null) {
            try {
                T recovered = recovery.recover(context);
                context.setAttribute(RetryContext.RECOVERED, true);
                return recovered;
            } catch (UndeclaredThrowableException e) {
                if (current) {
                    throw rethrow(e.getUndeclaredThrowable());
                }
                throw e;
            }
        }
        throw rethrow(context.getLastThrowable());
    }

    private static Exception rethrow(Throwable e) {
        if (e instanceof Error) {
            throw (Error) e;
        }
        return e instanceof Exception ? (Exception) e : new UndeclaredThrowableException(e);
    }
}
