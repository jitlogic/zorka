package com.jitlogic.zorka.common.util;

/**
 * Reads an application exception without ever throwing. Its accessors are application code, which may throw
 * (a recursive one gives a {@link StackOverflowError}), and the tracer must not lose a record or leave its own
 * state broken because of that.
 */
public final class ThrowableUtil {

    private static final StackTraceElement[] NO_STACK = new StackTraceElement[0];

    private ThrowableUtil() {
    }

    /** @return the message of {@code t}, {@code null} when it cannot be read */
    public static String message(Throwable t) {
        try {
            return t.getMessage();
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * @return the stack trace of {@code t}, empty when it cannot be read; a {@code null} array or element makes the
     * whole trace unreadable, as a partial one would mislead
     */
    public static StackTraceElement[] stackTrace(Throwable t) {
        try {
            StackTraceElement[] ret = t.getStackTrace();
            if (ret == null) {
                return NO_STACK;
            }
            for (StackTraceElement element : ret) {
                if (element == null) {
                    return NO_STACK;
                }
            }
            return ret;
        } catch (Throwable e) {
            return NO_STACK;
        }
    }

    /** @return the cause of {@code t}, {@code null} when it has none or it cannot be read */
    public static Throwable cause(Throwable t) {
        try {
            return t.getCause();
        } catch (Throwable e) {
            return null;
        }
    }
}
