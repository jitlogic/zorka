package com.jitlogic.zico.app.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class DurationsTest {

    @ParameterizedTest
    @CsvSource({
        "0, 0 ms",
        "80000, 0.08 ms",
        "6900000, 6.9 ms",
        "412000000, 412 ms",
        "2310000000, 2.31 s",
        "12300000000, 12.3 s",
        "125000000000, 125 s"
    })
    void formatPicksPrecisionByMagnitude(long ns, String expected) {
        assertThat(Durations.format(ns)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
        "999999, 1.00 ms",
        "1000000, 1.0 ms",
        "10000000, 10 ms",
        "999000000, 999 ms",
        "1000000000, 1.00 s",
        "10000000000, 10.0 s",
        "100000000000, 100 s"
    })
    void formatAtThresholds(long ns, String expected) {
        assertThat(Durations.format(ns)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"250us", "500ms", "1s", "2m", "1h", "1d"})
    void parseAndTextRoundTrip(String text) {
        assertThat(Durations.text(Durations.parse(text))).isEqualTo(text);
    }

    @Test
    void parseGivesTheNamedAmount() {
        assertThat(Durations.parse("250us")).isEqualTo(Duration.ofNanos(250_000));
        assertThat(Durations.parse("500ms")).isEqualTo(Duration.ofMillis(500));
        assertThat(Durations.parse("2m")).isEqualTo(Duration.ofMinutes(2));
        assertThat(Durations.parse("1d")).isEqualTo(Duration.ofDays(1));
    }

    @Test
    void textUsesTheLargestUnitThatDividesExactly() {
        assertThat(Durations.text(Duration.ofMillis(1500))).isEqualTo("1500ms");
        assertThat(Durations.text(Duration.ofSeconds(120))).isEqualTo("2m");
        assertThat(Durations.text(Duration.ofHours(48))).isEqualTo("2d");
        assertThat(Durations.text(Duration.ZERO)).isEqualTo("0ms");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "5x", "ms", "-5ms", "1.5s", "5 ms", "5MS", "99999999999999999999d"})
    void parseRejectsMalformedValues(String text) {
        assertThatThrownBy(() -> Durations.parse(text)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parseRejectsOverflow() {
        assertThatThrownBy(() -> Durations.parse("200000000d")).isInstanceOf(IllegalArgumentException.class);
    }
}
