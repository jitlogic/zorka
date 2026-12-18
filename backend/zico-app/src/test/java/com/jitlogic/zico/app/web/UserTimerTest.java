package com.jitlogic.zico.app.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

class UserTimerTest {

    final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    final UserTimer timer = new UserTimer(registry);

    private Timer meter(String channel, String action) {
        return registry.find("zico.user").tag("channel", channel).tag("action", action).timer();
    }

    @Test
    void recordsEachCallUnderChannelAndActionAndReturnsTheResult() {
        assertThat(timer.record("api", "search", () -> "x")).isEqualTo("x");
        timer.record("api", "search", () -> 1);
        timer.record("ui", "list", () -> 1);

        assertThat(meter("api", "search").count()).isEqualTo(2);
        assertThat(meter("ui", "list").count()).isEqualTo(1);
        assertThat(meter("api", "list")).isNull();
    }

    @Test
    void recordsAlsoWhenTheActionThrows() {
        assertThatThrownBy(() -> timer.record("api", "span", () -> {
            throw new IllegalStateException("boom");
        })).hasMessage("boom");

        assertThat(meter("api", "span").count()).isEqualTo(1);
    }
}
