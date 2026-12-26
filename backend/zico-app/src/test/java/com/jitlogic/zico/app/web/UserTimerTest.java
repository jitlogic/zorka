package com.jitlogic.zico.app.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jitlogic.zico.console.ConsoleResponse;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.OutputStream;
import java.util.Map;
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

    private static ConsoleResponse answer(String action) {
        return new ConsoleResponse() {
            @Override
            public int status() {
                return 200;
            }

            @Override
            public String action() {
                return action;
            }

            @Override
            public Map<String, String> headers() {
                return Map.of();
            }

            @Override
            public void writeTo(OutputStream out) {
            }
        };
    }

    @Test
    void recordsAnAnswerOfTheConsoleUnderTheActionItNames() {
        ConsoleResponse tree = answer("ui-tree");

        assertThat(timer.recordAnswer("ui", "ui-span", () -> tree)).isSameAs(tree);
        assertThat(meter("ui", "ui-tree").count()).isEqualTo(1);
        assertThat(meter("ui", "ui-span")).isNull();
    }

    @Test
    void recordsAFailedAnswerOfTheConsoleUnderTheGivenAction() {
        assertThatThrownBy(() -> timer.recordAnswer("ui", "ui-span", () -> {
            throw new IllegalStateException("boom");
        })).hasMessage("boom");

        assertThat(meter("ui", "ui-span").count()).isEqualTo(1);
    }
}
