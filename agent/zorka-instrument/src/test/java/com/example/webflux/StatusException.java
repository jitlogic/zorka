package com.example.webflux;

/** Like Spring's {@code ResponseStatusException}: {@code getStatusCode().value()}. */
public class StatusException extends RuntimeException {

    /** Like Spring's {@code HttpStatusCode}. */
    public static final class Code {
        private final int value;

        Code(int value) {
            this.value = value;
        }

        public int value() {
            return value;
        }
    }

    private final Code code;

    public StatusException(int code) {
        super("status " + code);
        this.code = new Code(code);
    }

    public Code getStatusCode() {
        return code;
    }
}
