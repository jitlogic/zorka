package com.jitlogic.zico.app.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import picocli.CommandLine.TypeConversionException;

class TimeArgTest {

    private final TimeArg conv = new TimeArg();

    @Test
    void durationMeansAgo() {
        Instant before = Instant.now().minus(Duration.ofHours(1));
        Instant t = conv.convert("1h");
        Instant after = Instant.now().minus(Duration.ofHours(1));
        assertThat(t).isBetween(before, after);
    }

    @Test
    void isoInstantWithZoneOrOffset() {
        Instant expected = Instant.parse("2026-12-17T10:00:00Z");
        assertThat(conv.convert("2026-12-17T10:00:00Z")).isEqualTo(expected);
        assertThat(conv.convert("2026-12-17T11:00:00+01:00")).isEqualTo(expected);
        assertThat(conv.convert("2026-12-17T11:00:00+01:00[Europe/Warsaw]")).isEqualTo(expected);
        assertThat(conv.convert("2026-12-17T10:00:00.250Z")).isEqualTo(expected.plusMillis(250));
    }

    @Test
    void rejectsGarbageAndZonelessTimes() {
        for (String s : new String[] {"yesterday", "5x", "2026-12-17T10:00:00", "2026-12-17", ""}) {
            assertThatThrownBy(() -> conv.convert(s)).as(s).isInstanceOf(TypeConversionException.class);
        }
    }
}
