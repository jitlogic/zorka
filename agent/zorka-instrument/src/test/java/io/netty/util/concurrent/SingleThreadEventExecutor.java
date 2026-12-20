package io.netty.util.concurrent;

/** Test stub under Netty's name: {@code pendingTasks()} and the private {@code thread} field of the real class. */
public class SingleThreadEventExecutor implements EventExecutor {

    private volatile Thread thread;
    private volatile int pending;

    public SingleThreadEventExecutor(Thread thread, int pending) {
        this.thread = thread;
        this.pending = pending;
    }

    public int pendingTasks() {
        return pending;
    }

    public void pending(int pending) {
        this.pending = pending;
    }
}
