package com.jitlogic.zico.app.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import picocli.CommandLine.TypeConversionException;

class DurationArgTest {

    private final DurationArg conv = new DurationArg();

    @Test
    void parsesEveryUnit() {
        assertThat(conv.convert("500ms")).isEqualTo(Duration.ofMillis(500));
        assertThat(conv.convert("90s")).isEqualTo(Duration.ofSeconds(90));
        assertThat(conv.convert("5m")).isEqualTo(Duration.ofMinutes(5));
        assertThat(conv.convert("1h")).isEqualTo(Duration.ofHours(1));
        assertThat(conv.convert("2d")).isEqualTo(Duration.ofDays(2));
        assertThat(conv.convert("0s")).isEqualTo(Duration.ZERO);
    }

    @Test
    void rejectsEverythingElse() {
        for (String s : new String[] {"5x", "5", "ms", "", "1.5s", "-1s", "1 s", "PT1S", "1H", "+1s", "5us"}) {
            assertThatThrownBy(() -> conv.convert(s)).as(s).isInstanceOf(TypeConversionException.class);
        }
    }

    @Test
    void rejectsOverflow() {
        assertThatThrownBy(() -> conv.convert("999999999999999999d")).isInstanceOf(TypeConversionException.class);
        assertThatThrownBy(() -> conv.convert("1234567890123456789012s")).isInstanceOf(TypeConversionException.class);
    }
}
