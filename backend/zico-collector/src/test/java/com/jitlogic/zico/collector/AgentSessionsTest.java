package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.Submission;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class AgentSessionsTest {

    private static final String SID = "a1b2c3";

    private final MutableClock clock = new MutableClock(1_700_000_000_000L);
    private final RecordingStore store = new RecordingStore();
    private final AgentSessions sessions =
            new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), clock);
    private final TraceBuilder tb = new TraceBuilder(11);
    private final Submission sub = tb.encode(
            Call.of("com.example.Svc", "handle", "()V").begin("http", 1L));

    private IngestResult open(String sid) {
        return sessions.submitAgd(sid, true, sub.agd());
    }

    private IngestResult trc(String sid) {
        return sessions.submitTrc(sid, sub.traceId(), sub.trc());
    }

    @Test
    void trcBeforeAnyAgdIsUnknownSession() {
        assertThat(trc(SID)).isEqualTo(IngestResult.unknownSession());
    }

    @Test
    void agdWithoutResetOnUnknownSessionIsUnknownSession() {
        assertThat(sessions.submitAgd(SID, false, sub.agd())).isEqualTo(IngestResult.unknownSession());
        assertThat(sessions.sessionCount()).isZero();
    }

    @Test
    void missingOrInvalidSessionIdIsUnknownSession() {
        assertThat(sessions.submitAgd(null, true, sub.agd())).isEqualTo(IngestResult.unknownSession());
        assertThat(sessions.submitAgd("xyz", true, sub.agd())).isEqualTo(IngestResult.unknownSession());
        assertThat(sessions.submitAgd("", true, sub.agd())).isEqualTo(IngestResult.unknownSession());
        assertThat(sessions.submitAgd("1".repeat(33), true, sub.agd())).isEqualTo(IngestResult.unknownSession());
        assertThat(trc(null)).isEqualTo(IngestResult.unknownSession());
        assertThat(trc("xyz")).isEqualTo(IngestResult.unknownSession());
        assertThat(sessions.sessionCount()).isZero();
    }

    @Test
    void resetStartsASessionThatAcceptsAgdAndTrc() {
        assertThat(open(SID)).isEqualTo(IngestResult.accepted(0));
        assertThat(sessions.submitAgd(SID, false, new byte[0])).isEqualTo(IngestResult.accepted(0));
        assertThat(trc(SID)).isEqualTo(IngestResult.accepted(1));
        assertThat(sessions.sessionCount()).isEqualTo(1);
    }

    @Test
    void sessionIdsMatchCaseInsensitively() {
        open("ABCDEF");

        assertThat(trc("abcdef")).isEqualTo(IngestResult.accepted(1));
        assertThat(sessions.sessionCount()).isEqualTo(1);
    }

    @Test
    void resetReplacesTheSessionAndItsSymbols() {
        open(SID);
        sessions.submitAgd(SID, true, new byte[0]);

        assertThat(trc(SID)).isEqualTo(IngestResult.accepted(1));
        assertThat(store.spans().get(0).method()).startsWith("<unknown:");
        assertThat(sessions.sessionCount()).isEqualTo(1);
    }

    @Test
    void sessionIdleLongerThanTimeoutIsUnknown() {
        open(SID);
        clock.advance(Duration.ofMinutes(15).plusMillis(1));

        assertThat(trc(SID)).isEqualTo(IngestResult.unknownSession());
        assertThat(sessions.submitAgd(SID, false, new byte[0])).isEqualTo(IngestResult.unknownSession());
    }

    @Test
    void sessionUsedWithinTimeoutStaysAliveAndIsRefreshed() {
        open(SID);
        clock.advance(Duration.ofMinutes(14).plusSeconds(59));
        assertThat(trc(SID)).isEqualTo(IngestResult.accepted(1));

        clock.advance(Duration.ofMinutes(14).plusSeconds(59));
        assertThat(trc(SID)).isEqualTo(IngestResult.accepted(1));
    }

    @Test
    void expireRemovesOnlyExpiredSessions() {
        open("01");
        clock.advance(Duration.ofMinutes(10));
        open("02");
        clock.advance(Duration.ofMinutes(5).plusMillis(1));

        assertThat(sessions.sessionCount()).isEqualTo(2);
        assertThat(sessions.expire()).isEqualTo(1);
        assertThat(sessions.sessionCount()).isEqualTo(1);
        assertThat(trc("02")).isEqualTo(IngestResult.accepted(1));
        assertThat(sessions.expire()).isZero();
    }

    @Test
    void submitSweepsExpiredSessionsAtMostOnceAMinute() {
        AgentSessions s = new AgentSessions(store, new AgentSessionsConfig(Duration.ofSeconds(1)), clock);
        s.submitAgd("01", true, sub.agd());
        clock.advance(Duration.ofSeconds(2));

        s.submitAgd("02", true, sub.agd());
        assertThat(s.sessionCount()).isEqualTo(2); // less than a minute since start: no sweep

        clock.advance(Duration.ofSeconds(58));
        s.submitAgd("02", true, sub.agd());
        assertThat(s.sessionCount()).isEqualTo(1); // "01" swept

        s.submitAgd("03", true, sub.agd());
        clock.advance(Duration.ofSeconds(2));
        s.submitAgd("04", true, sub.agd());
        assertThat(s.sessionCount()).isEqualTo(3); // swept only a moment ago
    }
}
