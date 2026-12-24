package io.asyncer.r2dbc.mysql.client;

import java.util.ArrayDeque;
import java.util.Queue;

/** Fake of the queue of the exchanges of a connection. */
final class RequestQueue implements Runnable {

    private final Queue<RequestTask<?>> queue = new ArrayDeque<RequestTask<?>>();
    private boolean active;

    @Override
    public void run() {
        for (;;) {
            RequestTask<?> task = queue.poll();
            if (task == null) {
                active = false;
                return;
            }
            task.run();
            if (!task.isCancelled()) {
                return;
            }
        }
    }

    <T> void submit(RequestTask<T> task) {
        queue.add(task);
        if (!active) {
            active = true;
            run();
        }
    }

    void dispose() {
        RequestTask<?> task;
        while ((task = queue.poll()) != null) {
            task.cancel(new IllegalStateException("Request queue was disposed"));
        }
    }
}
