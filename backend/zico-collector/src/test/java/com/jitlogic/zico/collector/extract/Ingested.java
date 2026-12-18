package com.jitlogic.zico.collector.extract;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.CborPayload;
import com.jitlogic.zico.collector.IngestResult;
import com.jitlogic.zico.collector.RawDumpReplay;
import com.jitlogic.zico.collector.RecordingStore;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.RawDumpEntry;
import com.jitlogic.zico.testkit.TraceBuilder;
import com.jitlogic.zorka.common.cbor.CborDataWriter;
import com.jitlogic.zorka.common.cbor.TraceDataWriter;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

/** Spans as the real ingest path produces them, and payloads it would reject. */
final class Ingested {

    private static final String SESSION = "5e55";
    private static final String TRACE_ID = "0123456789abcdef0123456789abcdef";

    private Ingested() {
    }

    private static AgentSessions sessions(RecordingStore store) {
        return new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());
    }

    /** The Spans ingest cuts out of {@code root}, in store arrival order (nested Spans first). */
    static List<Span> spans(TraceBuilder tb, Call root) {
        RecordingStore store = new RecordingStore();
        List<IngestResult> results = RawDumpReplay.into(sessions(store), tb.encode(root).entries(SESSION, true));
        assertThat(results).allSatisfy(r -> assertThat(r.status()).isEqualTo(IngestResult.Status.ACCEPTED));
        return store.spans();
    }

    /** The Spans ingest cuts out of recorded agent traffic. */
    static List<Span> spans(List<RawDumpEntry> entries) {
        RecordingStore store = new RecordingStore();
        List<IngestResult> results = RawDumpReplay.into(sessions(store), entries);
        assertThat(results).allSatisfy(r -> assertThat(r.status()).isEqualTo(IngestResult.Status.ACCEPTED));
        return store.spans();
    }

    /** The Spans of a hand-written agd (symbol definitions) and trc payload. */
    static List<Span> spans(Consumer<TraceDataWriter> defs, Consumer<TraceDataWriter> trc) {
        RecordingStore store = new RecordingStore();
        AgentSessions sessions = sessions(store);
        CborDataWriter agd = new CborDataWriter(512, 512);
        defs.accept(new TraceDataWriter(agd));
        assertThat(sessions.submitAgd(SESSION, true, agd.toByteArray()).status())
                .isEqualTo(IngestResult.Status.ACCEPTED);
        CborDataWriter body = new CborDataWriter(512, 512);
        trc.accept(new TraceDataWriter(body));
        assertThat(sessions.submitTrc(SESSION, TRACE_ID, body.toByteArray()).status())
                .isEqualTo(IngestResult.Status.ACCEPTED);
        return store.spans();
    }

    /** A Span whose trace data is {@code rawCbor} as it is (no symbols); ingest would not accept it. */
    static Span corrupt(byte[] rawCbor) {
        return span(new CborPayload(ZorkaUtil.gzip(rawCbor), ZorkaUtil.gzip(new byte[0])));
    }

    /** A Span with the given payload and otherwise arbitrary metadata. */
    static Span span(com.jitlogic.zico.collector.SpanPayload payload) {
        return new Span(TRACE_ID, 1, 0, "http", 1_000, 1, 1, 1, 0, false, "k", "m", null, null, payload);
    }
}
