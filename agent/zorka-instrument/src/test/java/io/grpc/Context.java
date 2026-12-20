package io.grpc;

/** Fake of {@code io.grpc.Context}: only the deadline. */
public class Context {

    public static final Context ROOT = new Context(null);

    private final Deadline deadline;

    private Context(Deadline deadline) {
        this.deadline = deadline;
    }

    public Context withDeadline(Deadline deadline) {
        return new Context(deadline);
    }

    public Deadline getDeadline() {
        return deadline;
    }

    /** Fake of {@code io.grpc.Context.CancellableContext}: the deadline of the context it was made from. */
    public static final class CancellableContext extends Context {
        public CancellableContext(Context parent) {
            super(parent != null ? parent.getDeadline() : null);
        }
    }
}
