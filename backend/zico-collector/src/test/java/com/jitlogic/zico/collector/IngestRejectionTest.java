package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.Submission;
import com.jitlogic.zico.testkit.TraceBuilder;
import com.jitlogic.zorka.common.cbor.CborDataWriter;
import com.jitlogic.zorka.common.cbor.TraceDataWriter;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.Random;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class IngestRejectionTest {

    private static final String SESSION = "abc123";

    private final RecordingStore store = new RecordingStore();
    private final AgentSessions sessions = sessions(store);
    private final TraceBuilder tb = new TraceBuilder(3);

    private static AgentSessions sessions(TraceStore store) {
        return new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());
    }

    private static Call root() {
        return Call.of("com.example.Svc", "handle", "()V").begin("http", 1L)
                .child(Call.of("com.example.Svc", "inner", "()V"));
    }

    /** Opens the Session with the Symbols of {@link #root()} and returns its trc. */
    private Submission open() {
        Submission sub = tb.encode(root());
        assertThat(sessions.submitAgd(SESSION, true, sub.agd())).isEqualTo(IngestResult.accepted(0));
        return sub;
    }

    private static byte[] trc(Consumer<TraceDataWriter> w) {
        CborDataWriter cbor = new CborDataWriter(256, 256);
        w.accept(new TraceDataWriter(cbor));
        return cbor.toByteArray();
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] r = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    private void assertRejected(IngestResult r) {
        assertThat(r.status()).isEqualTo(IngestResult.Status.REJECTED);
        assertThat(r.reason()).isNotBlank();
        assertThat(store.spans()).isEmpty();
    }

    @Test
    void randomBytesAreRejected() {
        Submission sub = open();
        byte[] junk = new byte[4096];
        new Random(42).nextBytes(junk);

        assertRejected(sessions.submitTrc(SESSION, sub.traceId(), junk));
    }

    @Test
    void trcTruncatedInTheMiddleIsRejected() {
        Submission sub = open();
        byte[] trc = sub.trc();

        assertRejected(sessions.submitTrc(SESSION, sub.traceId(), Arrays.copyOf(trc, trc.length / 2)));
    }

    @Test
    void orphanTraceEndIsRejected() {
        Submission sub = open();

        assertRejected(sessions.submitTrc(SESSION, sub.traceId(), trc(t -> t.traceEnd(0, 1, 1, 0))));
    }

    @Test
    void orphanTraceBeginIsRejected() {
        Submission sub = open();

        assertRejected(sessions.submitTrc(SESSION, sub.traceId(), trc(t -> t.traceBegin(1, 100, 5, 0))));
    }

    @Test
    void unterminatedTraceStartIsRejected() {
        Submission sub = open();

        assertRejected(sessions.submitTrc(SESSION, sub.traceId(), trc(t -> t.traceStart(0, 1, 1))));
    }

    @Test
    void aValidSpanFollowedByGarbageStoresNothing() {
        Submission sub = open();
        byte[] body = concat(sub.trc(), trc(t -> t.traceEnd(0, 1, 1, 0)));

        assertRejected(sessions.submitTrc(SESSION, sub.traceId(), body));
    }

    @Test
    void invalidOrMissingTraceIdIsRejected() {
        Submission sub = open();

        assertThat(sessions.submitTrc(SESSION, "abc", sub.trc())).isEqualTo(IngestResult.rejected("invalid trace id"));
        assertThat(sessions.submitTrc(SESSION, null, sub.trc())).isEqualTo(IngestResult.rejected("invalid trace id"));
        assertThat(sessions.submitTrc(SESSION, "0123456789abcdef0", sub.trc()).status())
                .isEqualTo(IngestResult.Status.REJECTED);
        assertThat(store.spans()).isEmpty();
    }

    @Test
    void sixteenAndUppercaseTraceIdsAreAcceptedAndStoredLowercase() {
        Submission sub = open();

        assertThat(sessions.submitTrc(SESSION, "0123456789ABCDEF", sub.trc())).isEqualTo(IngestResult.accepted(1));
        assertThat(store.spans().get(0).traceId()).isEqualTo("0123456789abcdef");
    }

    @Test
    void rejectedTrcKeepsTheSessionAndLeavesNoIndexerState() {
        Submission sub = open();
        sessions.submitTrc(SESSION, sub.traceId(), trc(t -> {
            t.traceStart(0, 1, 1);
            t.traceBegin(1, 100, 5, 0);
        }));

        assertThat(sessions.submitTrc(SESSION, sub.traceId(), sub.trc())).isEqualTo(IngestResult.accepted(1));
        assertThat(store.spans().get(0).parentId()).isZero();
        assertThat(store.spans().get(0).recs()).isEqualTo(2);
    }

    @Test
    void rejectedAgdRemovesTheSession() {
        Submission sub = open();
        byte[] traceInAgd = sub.trc();

        assertThat(sessions.submitAgd(SESSION, false, traceInAgd).status()).isEqualTo(IngestResult.Status.REJECTED);
        assertThat(sessions.submitTrc(SESSION, sub.traceId(), sub.trc())).isEqualTo(IngestResult.unknownSession());
    }

    @Test
    void rejectedAgdWithResetInstallsNoSession() {
        assertThat(sessions.submitAgd(SESSION, true, new byte[] {1, 2, 3}).status())
                .isEqualTo(IngestResult.Status.REJECTED);
        assertThat(sessions.sessionCount()).isZero();
    }

    @Test
    void storeFailurePropagates() {
        TraceStore failing = new RecordingStore() {
            @Override
            public void add(Span span) {
                throw new IllegalStateException("disk full");
            }
        };
        AgentSessions s = sessions(failing);
        Submission sub = tb.encode(root());
        s.submitAgd(SESSION, true, sub.agd());

        assertThatThrownBy(() -> s.submitTrc(SESSION, sub.traceId(), sub.trc()))
                .isInstanceOf(IllegalStateException.class).hasMessage("disk full");
    }
}
