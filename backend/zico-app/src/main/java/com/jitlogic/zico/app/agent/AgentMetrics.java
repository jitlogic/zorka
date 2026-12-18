package com.jitlogic.zico.app.agent;

import com.jitlogic.zico.collector.AgentSessions;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Agent meters: {@code zico.agent} (timer by endpoint and outcome), {@code zico.agent.sessions},
 * {@code zico.agent.sessions.active}, {@code zico.agent.resyncs} and {@code zico.agent.rejected} (by reason). All are
 * registered up front, so {@code /actuator/prometheus} lists them before the first request.
 */
@Component
class AgentMetrics {

    /** Agent endpoint, the {@code endpoint} tag. */
    enum Endpoint {
        AGD("agd"), TRC("trc");

        final String tag;

        Endpoint(String tag) {
            this.tag = tag;
        }
    }

    /** How a request ended, the {@code outcome} tag. */
    enum Outcome {
        ACCEPTED("accepted"), UNKNOWN_SESSION("unknown-session"), REJECTED("rejected"), ERROR("error");

        final String tag;

        Outcome(String tag) {
            this.tag = tag;
        }
    }

    /** Why a request was answered 202 without being stored, the {@code reason} tag. */
    enum Reason {
        TOO_LARGE("too-large"), TRACE_ID("trace-id"), PAYLOAD("payload");

        final String tag;

        Reason(String tag) {
            this.tag = tag;
        }
    }

    private final MeterRegistry registry;
    private final Map<Endpoint, Map<Outcome, Timer>> timers = new EnumMap<>(Endpoint.class);
    private final Map<Reason, Counter> rejected = new EnumMap<>(Reason.class);
    private final Counter sessions;
    private final Counter resyncs;

    AgentMetrics(MeterRegistry registry, AgentSessions agentSessions) {
        this.registry = registry;
        for (Endpoint e : Endpoint.values()) {
            Map<Outcome, Timer> byOutcome = new EnumMap<>(Outcome.class);
            for (Outcome o : Outcome.values()) {
                byOutcome.put(o, Timer.builder("zico.agent").description("Agent requests, whole handling")
                        .tag("endpoint", e.tag).tag("outcome", o.tag).register(registry));
            }
            timers.put(e, byOutcome);
        }
        for (Reason r : Reason.values()) {
            rejected.put(r, Counter.builder("zico.agent.rejected")
                    .description("Agent requests answered 202 without being stored")
                    .tag("reason", r.tag).register(registry));
        }
        sessions = Counter.builder("zico.agent.sessions").description("Agent Sessions started").register(registry);
        resyncs = Counter.builder("zico.agent.resyncs").description("401 replies to agents").register(registry);
        Gauge.builder("zico.agent.sessions.active", agentSessions, AgentSessions::sessionCount)
                .description("Live Agent Sessions").register(registry);
    }

    Timer.Sample start() {
        return Timer.start(registry);
    }

    void stop(Timer.Sample sample, Endpoint endpoint, Outcome outcome) {
        sample.stop(timers.get(endpoint).get(outcome));
    }

    void sessionStarted() {
        sessions.increment();
    }

    void resync() {
        resyncs.increment();
    }

    void rejected(Reason reason) {
        rejected.get(reason).increment();
    }
}
