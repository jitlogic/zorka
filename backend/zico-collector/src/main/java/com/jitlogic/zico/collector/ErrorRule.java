package com.jitlogic.zico.collector;

/**
 * Whether a Method Call is in error, for both tracer modes. The one implementation, used by the indexer and by
 * Call Tree extraction.
 *
 * <p>With {@code SENT_MARK} (0x2000, Local Tracer) TRACE_END flags are Span-level: every Method Call carries the
 * Span's marker, so {@code ERROR_MARK} (0x1000) marks only the Method Call that begins the Span. Without
 * {@code SENT_MARK} (Streaming Tracer) 0x1000 and 0x08 apply per Method Call.
 *
 * <p>{@code EXPECTED_ERROR} (0x4000, Local Tracer) leaves out the exception of the Method Call that begins the Span;
 * other Method Calls carry the flag too, and their exceptions count. It also tells the Local Tracer apart where
 * {@code SENT_MARK} is missing: on a nested Span too short to be sent on its own, whose 0x08 is not an error.
 */
public final class ErrorRule {

    public static final int ERROR_FLAG = 0x08;
    public static final int ERROR_MARK = 0x1000;
    public static final int SENT_MARK = 0x2000;
    public static final int EXPECTED_ERROR = 0x4000;

    private ErrorRule() {
    }

    /**
     * @param flags          TRACE_END flags of the Method Call
     * @param holdsException the Method Call directly holds an EXCEPTION or EXCEPTION_REF
     * @param beginsSpan     the Method Call holds a TRACE_BEGIN
     */
    public static boolean inError(int flags, boolean holdsException, boolean beginsSpan) {
        boolean expected = (flags & EXPECTED_ERROR) != 0;
        boolean local = expected || (flags & SENT_MARK) != 0;
        return (holdsException && !(expected && beginsSpan))
                || ((flags & ERROR_MARK) != 0 && (beginsSpan || !local))
                || (!local && (flags & ERROR_FLAG) != 0);
    }
}
