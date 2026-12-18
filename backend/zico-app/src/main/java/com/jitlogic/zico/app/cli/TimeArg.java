package com.jitlogic.zico.app.cli;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import picocli.CommandLine.ITypeConverter;
import picocli.CommandLine.TypeConversionException;

/** A point in time: a duration ago ({@code 1h}) or an ISO-8601 instant with zone or offset. */
final class TimeArg implements ITypeConverter<Instant> {

    @Override
    public Instant convert(String value) {
        if (DurationArg.looksLikeDuration(value)) {
            Duration d = new DurationArg().convert(value);
            try {
                return Instant.now().minus(d);
            } catch (DateTimeException | ArithmeticException e) {
                throw new TypeConversionException("time out of range: '" + value + "'");
            }
        }
        try {
            return ZonedDateTime.parse(value, DateTimeFormatter.ISO_ZONED_DATE_TIME).toInstant();
        } catch (DateTimeException e) {
            throw new TypeConversionException("invalid time '" + value
                    + "': use a duration ago (1h) or an ISO-8601 instant with zone, e.g. 2026-12-17T10:00:00Z");
        }
    }
}
