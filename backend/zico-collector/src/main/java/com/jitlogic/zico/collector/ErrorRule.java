package com.jitlogic.zico.collector;

/**
 * Whether a Method Call is in error, for both tracer modes. The one implementation, used by the indexer and by
 * Call Tree extraction.
 *
 * <p>The Local Tracer's marks belong to the Span: {@code ERROR_MARK} (0x1000), {@code SENT_MARK} (0x2000, the Span was
 * sent on its own) and {@code EXPECTED_ERROR} (0x4000). The agent since 3.0 writes them only on the Method Call that
 * begins the Span, and never 0x08. Older agents write the Span's flags on every Method Call, so with {@code SENT_MARK}
 * {@code ERROR_MARK} marks only the Method Call that begins the Span.
 *
 * <p>Without {@code SENT_MARK} and {@code EXPECTED_ERROR}, 0x1000 and 0x08 apply per Method Call. This covers the
 * Streaming Tracer, and the Method Calls of a 3.0 agent that carry neither of the two: they have no 0x08, and 0x1000
 * only where one begins a failed nested Span not sent on its own (too short, or its own chunk was lost).
 *
 * <p>{@code EXPECTED_ERROR} leaves out the exception of the Method Call that begins the Span; an exception any other
 * Method Call holds counts. It also tells the Local Tracer apart where {@code SENT_MARK} is missing: 3.0 builds before
 * this rule wrote 0x08 next to it on such a short nested Span, which is not an error.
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
