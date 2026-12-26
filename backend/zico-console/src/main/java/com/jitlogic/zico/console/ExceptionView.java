package com.jitlogic.zico.console;

import com.jitlogic.zico.collector.ExceptionInfo;
import java.util.ArrayList;
import java.util.List;

/**
 * An exception and its causes as the console prints them, and the same text in {@code printStackTrace} form for the
 * copy button. At most {@link #MAX_FRAMES} frames are kept per exception.
 *
 * @param blocks   the exception, then each cause
 * @param copyText the whole text, frames cut as in {@code blocks}
 */
public record ExceptionView(List<Block> blocks, String copyText) {

    /** Frames shown per exception; the rest is counted in {@link Block#omitted}. */
    public static final int MAX_FRAMES = 200;

    /**
     * One exception of the chain.
     *
     * @param cause   a {@code Caused by:} block
     * @param head    {@code class: message}, or the class alone without a message
     * @param frames  as stored ({@code cls.method (file:line)}), innermost first
     * @param omitted frames beyond {@link #MAX_FRAMES}
     */
    public record Block(boolean cause, String head, List<String> frames, int omitted) {
    }

    public static ExceptionView of(ExceptionInfo info) {
        List<Block> blocks = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        boolean cause = false;
        for (ExceptionInfo e = info; e != null; e = e.cause()) {
            String head = e.message() == null ? e.className() : e.className() + ": " + e.message();
            int shown = Math.min(MAX_FRAMES, e.stack().size());
            int omitted = e.stack().size() - shown;
            blocks.add(new Block(cause, head, e.stack().subList(0, shown), omitted));
            text.append(cause ? "Caused by: " : "").append(head).append('\n');
            for (String frame : e.stack().subList(0, shown)) {
                text.append("\tat ").append(frame).append('\n');
            }
            if (omitted > 0) {
                text.append("\t... ").append(omitted).append(" more\n");
            }
            cause = true;
        }
        return new ExceptionView(List.copyOf(blocks), text.toString().stripTrailing());
    }
}
