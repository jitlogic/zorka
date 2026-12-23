package org.springframework.core.task;

import java.util.concurrent.RejectedExecutionException;

/** Fake of Spring's exception; remembers the last one made, for tests that compare the instance the caller gets. */
public class TaskRejectedException extends RejectedExecutionException {

    private static final long serialVersionUID = 1L;

    public static volatile TaskRejectedException last;

    public TaskRejectedException(String msg) {
        this(msg, null);
    }

    public TaskRejectedException(String msg, Throwable cause) {
        super(msg, cause);
        last = this;
    }
}
