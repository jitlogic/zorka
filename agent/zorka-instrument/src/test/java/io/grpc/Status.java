package io.grpc;

/** Fake of {@code io.grpc.Status}: a code and a description. */
public final class Status {

    /** Fake of {@code io.grpc.Status.Code}, with the values of grpc-java. */
    public enum Code {
        OK(0), CANCELLED(1), UNKNOWN(2), INVALID_ARGUMENT(3), DEADLINE_EXCEEDED(4), NOT_FOUND(5), ALREADY_EXISTS(6),
        PERMISSION_DENIED(7), RESOURCE_EXHAUSTED(8), FAILED_PRECONDITION(9), ABORTED(10), OUT_OF_RANGE(11),
        UNIMPLEMENTED(12), INTERNAL(13), UNAVAILABLE(14), DATA_LOSS(15), UNAUTHENTICATED(16);

        private final int value;

        Code(int value) {
            this.value = value;
        }

        public int value() {
            return value;
        }

        public Status toStatus() {
            return new Status(this, null);
        }
    }

    public static final Status OK = Code.OK.toStatus();
    public static final Status CANCELLED = Code.CANCELLED.toStatus();
    public static final Status DEADLINE_EXCEEDED = Code.DEADLINE_EXCEEDED.toStatus();
    public static final Status NOT_FOUND = Code.NOT_FOUND.toStatus();
    public static final Status INTERNAL = Code.INTERNAL.toStatus();
    public static final Status UNAVAILABLE = Code.UNAVAILABLE.toStatus();

    private final Code code;
    private final String description;

    private Status(Code code, String description) {
        this.code = code;
        this.description = description;
    }

    public static Status fromCode(Code code) {
        return code.toStatus();
    }

    public Status withDescription(String description) {
        return new Status(code, description);
    }

    /** Not in grpc-java: a status whose {@code getCode} throws, for the fault tests. */
    public static Status hostile() {
        return new Status(null, null);
    }

    public Code getCode() {
        if (code == null) {
            throw new IllegalStateException("hostile status");
        }
        return code;
    }

    public String getDescription() {
        return description;
    }

    public boolean isOk() {
        return code == Code.OK;
    }
}
