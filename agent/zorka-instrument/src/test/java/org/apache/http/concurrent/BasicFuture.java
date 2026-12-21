package org.apache.http.concurrent;

/** Test stub under httpcore 4's name. */
public class BasicFuture {
    private boolean done;

    public synchronized boolean completed(Object result) {
        boolean first = !done;
        done = true;
        return first;
    }

    public synchronized boolean failed(Exception ex) {
        boolean first = !done;
        done = true;
        return first;
    }

    public synchronized boolean cancel(boolean mayInterruptIfRunning) {
        boolean first = !done;
        done = true;
        return first;
    }
}
