package io.grpc;

import java.util.concurrent.TimeUnit;

/** Fake of {@code io.grpc.Deadline}. */
public final class Deadline {

    private final long deadlineNanos;

    private Deadline(long deadlineNanos) {
        this.deadlineNanos = deadlineNanos;
    }

    public static Deadline after(long duration, TimeUnit units) {
        return new Deadline(System.nanoTime() + units.toNanos(duration));
    }

    public boolean isExpired() {
        return System.nanoTime() - deadlineNanos >= 0;
    }
}
