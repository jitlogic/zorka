package com.jitlogic.zico.app.web;

import com.jitlogic.zico.console.ConsoleResponse;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Micrometer timer {@code zico.user} of console and API actions, tags {@code channel} ({@code api}, {@code ui}) and
 * {@code action}; each timer is registered on its first use.
 */
@Component
public class UserTimer {

    private final MeterRegistry registry;

    public UserTimer(MeterRegistry registry) {
        this.registry = registry;
    }

    /** Runs {@code body} and records its time under {@code channel}/{@code action}, also when it throws. */
    public <T> T record(String channel, String action, Supplier<T> body) {
        return timer(channel, action).record(body);
    }

    /**
     * Runs {@code body} and records its time under {@code channel} and the {@link ConsoleResponse#action} of its answer;
     * when it throws, under {@code failed}.
     */
    public ConsoleResponse recordAnswer(String channel, String failed, Supplier<ConsoleResponse> body) {
        Timer.Sample sample = Timer.start(registry);
        String action = failed;
        try {
            ConsoleResponse answer = body.get();
            action = answer.action();
            return answer;
        } finally {
            sample.stop(timer(channel, action));
        }
    }

    private Timer timer(String channel, String action) {
        return Timer.builder("zico.user").description("Console and JSON API actions")
                .tag("channel", channel).tag("action", action).register(registry);
    }
}
