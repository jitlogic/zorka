package com.jitlogic.zico.store.files;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.ContractDataSet;
import com.jitlogic.zico.collector.RawDumpReplay;
import com.jitlogic.zico.collector.RecordingStore;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

/** Spans as the indexer makes them (CBOR payload), for the files tests. */
final class TestSpans {

    static final long T0 = 1_767_225_600_000L; // 2026-01-01T00:00:00Z

    private TestSpans() {
    }

    /** The one Span of {@code traces1.txt}. */
    static Span traces1() {
        RecordingStore store = new RecordingStore();
        RawDumpReplay.into(sessions(store), Fixtures.traces1());
        return store.spans().get(0);
    }

    /** The Spans of the Store contract data set ({@link ContractDataSet}), in arrival order. */
    static List<Span> contractDataSet() {
        RecordingStore store = new RecordingStore();
        RawDumpReplay.into(sessions(store), ContractDataSet.entries());
        return store.spans();
    }

    /** {@code n} root Spans, one Agent Session, ascending tstamp from {@link #T0}; method {@code m<i>}. */
    static List<Span> spans(int n) {
        RecordingStore store = new RecordingStore();
        feed(store, n);
        return store.spans();
    }

    /** Adds {@code n} Spans to {@code store} through an Agent Session. */
    static void feed(TraceStore store, int n) {
        AgentSessions s = sessions(store);
        TraceBuilder tb = new TraceBuilder(7);
        for (int i = 0; i < n; i++) {
            Call c = Call.of("com.example.Svc", "m" + i, "()V").begin("http", T0 + i * 1000L)
                    .at(0, 1_000_000L * (i + 1)).attr("component", "http").attr("seq", Integer.toString(i))
                    .child(Call.of("com.example.Dao", "q", "()V").at(1000, 5000));
            RawDumpReplay.into(s, tb.encode(c).entries("a1", i == 0));
        }
    }

    private static AgentSessions sessions(TraceStore store) {
        return new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());
    }
}
