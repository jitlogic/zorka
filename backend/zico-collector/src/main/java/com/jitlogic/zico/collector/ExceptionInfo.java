package com.jitlogic.zico.collector;

import java.util.List;

/**
 * An exception recorded in trace data.
 *
 * @param stack frames, innermost first, each {@code "cls.method (file:line)"}
 * @param cause may be null
 */
public record ExceptionInfo(String className, String message, List<String> stack, ExceptionInfo cause) {

    public ExceptionInfo {
        stack = stack == null ? List.of() : List.copyOf(stack);
    }

    /** Characters of every string here and in the causes. */
    long textLength() {
        long n = len(className) + len(message);
        for (String s : stack) {
            n += s.length();
        }
        return n + (cause != null ? cause.textLength() : 0);
    }

    /** Number of strings here and in the causes (for per-object overheads). */
    long stringCount() {
        return 2 + stack.size() + (cause != null ? cause.stringCount() : 0);
    }

    /** Approximate heap size in bytes of this exception and its causes (Span's size model). */
    public long sizeEstimate() {
        return Span.PER_EXCEPTION * depth() + Span.PER_STRING * stringCount() + textLength();
    }

    long depth() {
        return 1 + (cause != null ? cause.depth() : 0);
    }

    private static int len(String s) {
        return s != null ? s.length() : 0;
    }
}
