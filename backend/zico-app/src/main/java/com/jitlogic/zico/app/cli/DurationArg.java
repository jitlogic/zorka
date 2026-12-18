package com.jitlogic.zico.app.cli;

import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import picocli.CommandLine.ITypeConverter;
import picocli.CommandLine.TypeConversionException;

/** A duration as {@code <integer><unit>}, unit one of {@code ms}, {@code s}, {@code m}, {@code h}, {@code d}. */
final class DurationArg implements ITypeConverter<Duration> {

    private static final Pattern FORM = Pattern.compile("(\\d{1,18})(ms|s|m|h|d)");

    @Override
    public Duration convert(String value) {
        Matcher m = FORM.matcher(value);
        if (!m.matches()) {
            throw new TypeConversionException("invalid duration '" + value + "': use <n>ms, <n>s, <n>m, <n>h or <n>d");
        }
        long n = Long.parseLong(m.group(1));
        try {
            return switch (m.group(2)) {
                case "ms" -> Duration.ofMillis(n);
                case "s" -> Duration.ofSeconds(n);
                case "m" -> Duration.ofMinutes(n);
                case "h" -> Duration.ofHours(n);
                default -> Duration.ofDays(n);
            };
        } catch (ArithmeticException e) {
            throw new TypeConversionException("duration too large: '" + value + "'");
        }
    }

    /** Whether {@code value} has the form of a duration (as opposed to a time). */
    static boolean looksLikeDuration(String value) {
        return FORM.matcher(value).matches();
    }
}
