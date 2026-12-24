package org.springframework.resilience;

import java.util.concurrent.RejectedExecutionException;

/** Fake of the exception of a rejected call. */
public class InvocationRejectedException extends RejectedExecutionException {

    private final transient Object target;

    public InvocationRejectedException(String msg, Object target) {
        super(msg);
        this.target = target;
    }

    public Object getTarget() {
        return target;
    }
}
