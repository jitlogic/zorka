package com.jitlogic.zico.app.web;

import java.time.Duration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Durations as people read them ({@link #format}) and as the query string writes them ({@link #parse},
 * {@link #text}: an integer and one of {@code us}, {@code ms}, {@code s}, {@code m}, {@code h}, {@code d}).
 */
public final class Durations {

    private static final Pattern TEXT = Pattern.compile("(\\d{1,18})(us|ms|s|m|h|d)");

    /** Units from the largest down; {@link #text} uses the first that divides exactly. */
    private static final String[] UNITS = {"d", "h", "m", "s", "ms", "us"};
    private static final long[] UNIT_NS = {86_400_000_000_000L, 3_600_000_000_000L, 60_000_000_000L,
        1_000_000_000L, 1_000_000L, 1_000L};

    private static final long MS = 1_000_000L;
    private static final long S = 1_000_000_000L;

    private Durations() {
    }

    /** E.g. {@code 0 ms}, {@code 0.08 ms}, {@code 6.9 ms}, {@code 412 ms}, {@code 2.31 s}, {@code 12.3 s}, {@code 125 s}. */
    public static String format(long ns) {
        if (ns == 0) {
            return "0 ms";
        }
        if (ns < MS) {
            return String.format(Locale.ROOT, "%.2f ms", ns / (double) MS);
        }
        if (ns < 10 * MS) {
            return String.format(Locale.ROOT, "%.1f ms", ns / (double) MS);
        }
        if (ns < S) {
            return String.format(Locale.ROOT, "%d ms", Math.round(ns / (double) MS));
        }
        if (ns < 10 * S) {
            return String.format(Locale.ROOT, "%.2f s", ns / (double) S);
        }
        if (ns < 100 * S) {
            return String.format(Locale.ROOT, "%.1f s", ns / (double) S);
        }
        return String.format(Locale.ROOT, "%d s", Math.round(ns / (double) S));
    }

    /**
     * Parses e.g. {@code 500ms} or {@code 2m}.
     *
     * @throws IllegalArgumentException for anything else, or on overflow
     */
    public static Duration parse(String text) {
        Matcher m = TEXT.matcher(text);
        if (!m.matches()) {
            throw new IllegalArgumentException("invalid duration '" + text + "'");
        }
        long amount = Long.parseLong(m.group(1));
        String unit = m.group(2);
        for (int i = 0; i < UNITS.length; i++) {
            if (UNITS[i].equals(unit)) {
                try {
                    return Duration.ofNanos(Math.multiplyExact(amount, UNIT_NS[i]));
                } catch (ArithmeticException e) {
                    throw new IllegalArgumentException("duration too long '" + text + "'");
                }
            }
        }
        throw new IllegalStateException("unit " + unit);
    }

    /**
     * Canonical text: the largest unit that divides exactly; {@link Duration#ZERO} is {@code 0ms}.
     *
     * @throws IllegalArgumentException if negative or not a whole number of microseconds
     */
    public static String text(Duration d) {
        if (d.isNegative()) {
            throw new IllegalArgumentException("negative duration " + d);
        }
        if (d.isZero()) {
            return "0ms";
        }
        long ns = d.toNanos();
        for (int i = 0; i < UNITS.length; i++) {
            if (ns % UNIT_NS[i] == 0) {
                return ns / UNIT_NS[i] + UNITS[i];
            }
        }
        throw new IllegalArgumentException("duration below 1us precision " + d);
    }
}
