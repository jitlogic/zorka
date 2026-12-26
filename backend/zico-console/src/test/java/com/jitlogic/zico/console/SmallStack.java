package com.jitlogic.zico.console;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/** Runs code on a thread with a stack of 256 kB, where code that calls itself once per level cannot go deep. */
final class SmallStack {

    private SmallStack() {
    }

    /** What {@code body} returns; what it throws there is the cause of the {@link AssertionError} thrown here. */
    static <T> T call(Callable<T> body) throws InterruptedException {
        FutureTask<T> task = new FutureTask<>(body);
        new Thread(null, task, "small-stack", 256 << 10).start();
        try {
            return task.get();
        } catch (ExecutionException e) {
            throw new AssertionError(e.getCause());
        }
    }
}
