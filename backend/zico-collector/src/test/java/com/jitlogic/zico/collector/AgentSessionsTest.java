package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.Submission;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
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
        Submission next = tb.encode(Call.of("com.example.Svc", "handle", "()V").begin("http", 2L));
        assertThat(sessions.submitTrc(SID, next.traceId(), next.trc())).isEqualTo(IngestResult.accepted(1));
    }

    @Test
    void traceSentAgainAfterALostReplyIsStoredOnce() {
        open(SID);

        assertThat(trc(SID)).isEqualTo(IngestResult.accepted(1));
        assertThat(trc(SID)).isEqualTo(IngestResult.accepted(0));
        assertThat(store.spans()).hasSize(1);
    }

    /** What the Local Tracer does after a lost reply: reset the Session, encode the record again with new method ids. */
    @Test
    void traceSentAgainAfterAResetWithOtherMethodIdsIsStoredOnce() {
        Call call = Call.of("com.example.Svc", "other", "()V")
                .begin("http", 2L).traceId("0123456789abcdef0123456789abcdef").spanId(7);
        open(SID);
        Submission first = tb.encode(call);
        sessions.submitAgd(SID, false, first.agd());
        assertThat(sessions.submitTrc(SID, first.traceId(), first.trc())).isEqualTo(IngestResult.accepted(1));

        tb.reset();
        Submission again = tb.encode(call);
        assertThat(again.trc()).isNotEqualTo(first.trc());

        assertThat(sessions.submitAgd(SID, true, again.agd())).isEqualTo(IngestResult.accepted(0));
        assertThat(sessions.submitTrc(SID, again.traceId(), again.trc())).isEqualTo(IngestResult.accepted(0));
        assertThat(store.spans()).hasSize(1);
    }

    /** The agent gives up waiting and resets while the first request is still being stored. */
    @Test
    void resetDuringAddAllStillRemembersTheTrace() {
        AtomicReference<AgentSessions> self = new AtomicReference<>();
        RecordingStore slow = new RecordingStore() {
            private boolean first = true;

            @Override
            public synchronized void add(Span span) {
                if (first) {
                    first = false;
                    self.get().submitAgd(SID, true, sub.agd());
                }
                super.add(span);
            }
        };
        self.set(new AgentSessions(slow, new AgentSessionsConfig(Duration.ofMinutes(15)), clock));
        self.get().submitAgd(SID, true, sub.agd());

        assertThat(self.get().submitTrc(SID, sub.traceId(), sub.trc())).isEqualTo(IngestResult.accepted(1));
        assertThat(self.get().submitTrc(SID, sub.traceId(), sub.trc())).isEqualTo(IngestResult.accepted(0));
        assertThat(slow.spans()).hasSize(1);
    }

    @Test
    void traceWithNestedSpansSentAgainIsStoredOnce() {
        Submission nested = tb.encode(Call.of("com.example.Svc", "outer", "()V").begin("http", 2L).spanId(1)
                .child(Call.of("com.example.Dao", "inner", "()V").begin("sql", 2L).spanId(2).flags(0x0108))); // no SENT_MARK
        open(SID);
        sessions.submitAgd(SID, false, nested.agd());

        assertThat(sessions.submitTrc(SID, nested.traceId(), nested.trc())).isEqualTo(IngestResult.accepted(2));
        assertThat(sessions.submitTrc(SID, nested.traceId(), nested.trc())).isEqualTo(IngestResult.accepted(0));
        assertThat(store.spans()).hasSize(2);
    }

    @Test
    void traceWithOtherTraceIdOrSpanIdsIsStored() {
        String one = "00000000000000000000000000000001";
        String two = "00000000000000000000000000000002";
        Call call = Call.of("com.example.Svc", "handle", "()V").begin("http", 2L);
        open(SID);

        for (Submission next : List.of(
                tb.encode(call.traceId(one).spanId(7)),
                tb.encode(call.traceId(one).spanId(8)),
                tb.encode(call.traceId(two).spanId(8)))) {
            sessions.submitAgd(SID, false, next.agd());
            assertThat(sessions.submitTrc(SID, next.traceId(), next.trc())).isEqualTo(IngestResult.accepted(1));
        }
        assertThat(store.spans()).hasSize(3);
    }

    @Test
    void sameTraceFromAnotherSessionIsStored() {
        open("01");
        open("02");

        assertThat(trc("01")).isEqualTo(IngestResult.accepted(1));
        assertThat(trc("02")).isEqualTo(IngestResult.accepted(1));
        assertThat(store.spans()).hasSize(2);
    }

    @Test
    void traceWhoseStoringFailedIsStoredWhenSentAgain() {
        RecordingStore failing = new RecordingStore() {
            private boolean fail = true;

            @Override
            public synchronized void add(Span span) {
                if (fail) {
                    fail = false;
                    throw new IllegalStateException("disk full");
                }
                super.add(span);
            }
        };
        AgentSessions s = new AgentSessions(failing, new AgentSessionsConfig(Duration.ofMinutes(15)), clock);
        s.submitAgd(SID, true, sub.agd());

        assertThatThrownBy(() -> s.submitTrc(SID, sub.traceId(), sub.trc())).hasMessage("disk full");
        assertThat(s.submitTrc(SID, sub.traceId(), sub.trc())).isEqualTo(IngestResult.accepted(1));
        assertThat(failing.spans()).hasSize(1);
    }

    @Test
    void expiredSessionPassesNoMemoryToTheNextOne() {
        open(SID);
        trc(SID);
        clock.advance(Duration.ofMinutes(14).plusSeconds(30));
        sessions.expire(); // nothing expired yet; no sweep for another minute
        clock.advance(Duration.ofSeconds(31));

        open(SID);
        assertThat(trc(SID)).isEqualTo(IngestResult.accepted(1));
        assertThat(store.spans()).hasSize(2);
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
