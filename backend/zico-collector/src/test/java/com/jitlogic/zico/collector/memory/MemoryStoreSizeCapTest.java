package com.jitlogic.zico.collector.memory;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.IngestResult;
import com.jitlogic.zico.collector.RawDumpReplay;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.StoreStatus;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class MemoryStoreSizeCapTest {

    static final long MAX = 4L << 20;

    /** One Span per submission, with the Trace ID {@link #traceId} of its ordinal. */
    static final class Ingest {
        final MemoryStore store;
        private final AgentSessions sessions;
        private final TraceBuilder tb;
        private final String sid;
        private final Random random;
        private boolean first = true;
        int added;

        Ingest(MemoryStore store, long seed, String sid) {
            this.store = store;
            this.sessions = new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());
            this.tb = new TraceBuilder(seed);
            this.sid = sid;
            this.random = new Random(seed);
        }

        static String traceId(int ordinal) {
            return String.format("%032x", ordinal + 1L);
        }

        /** 1-200 Method Calls, 0-20 attributes. */
        Call randomSpan(int ordinal) {
            Call root = Call.of("com.example.Svc" + random.nextInt(10), "handle" + random.nextInt(50), "()V")
                    .begin("http", 1_700_000_000_000L + ordinal).at(0, 1_000_000L + random.nextInt(1_000_000))
                    .traceId(traceId(ordinal)).attr("ordinal", Integer.toString(ordinal));
            int attrs = random.nextInt(21);
            for (int i = 0; i < attrs; i++) {
                root.attr("key." + random.nextInt(40), "v".repeat(1 + random.nextInt(60)) + random.nextInt());
            }
            int calls = 1 + random.nextInt(200);
            for (int i = 1; i < calls; i++) {
                root.child(Call.of("com.example.Dao" + random.nextInt(13), "method" + random.nextInt(31), "()V")
                        .at(i * 1000L, 500));
            }
            return root;
        }

        /** Replays the Span; returns it as stored right after (null if the Store did not keep it). */
        Span add(Call root) {
            var sub = tb.encode(root);
            List<IngestResult> r = RawDumpReplay.into(sessions, sub.entries(sid, first));
            first = false;
            assertThat(r.get(r.size() - 1)).isEqualTo(IngestResult.accepted(1));
            added++;
            return store.get(sub.traceId(), sub.spanIds().get(0)).orElse(null);
        }
    }

    /** Every stored Span, newest first, with payload. */
    static List<Span> all(MemoryStore store) {
        List<Span> out = new ArrayList<>();
        SpanPage page;
        int offset = 0;
        do {
            page = store.search(SpanQuery.builder().withPayload(true).limit(SpanQuery.MAX_LIMIT).offset(offset)
                    .build());
            out.addAll(page.spans());
            offset += SpanQuery.MAX_LIMIT;
        } while (page.more());
        return out;
    }

    /** The invariants that must hold at the end of a run of {@code added} Spans with ordinals 0..added-1. */
    static void assertEndState(MemoryStore store, int added) {
        List<Span> stored = all(store);
        StoreStatus status = store.status();

        assertThat(status.spanCount()).isEqualTo(stored.size());
        assertThat(status.usedBytes()).isEqualTo(stored.stream().mapToLong(Span::sizeEstimate).sum());
        assertThat(status.usedBytes()).isLessThanOrEqualTo(MAX);
        // what is left is exactly the newest Spans, in reverse arrival order
        assertThat(stored).isNotEmpty();
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < stored.size(); i++) {
            expected.add(Ingest.traceId(added - 1 - i));
        }
        assertThat(stored.stream().map(Span::traceId).toList()).isEqualTo(expected);
        // eviction took the Trace ID index entries along
        String oldest = Ingest.traceId(0);
        assertThat(store.spanCounts(List.of(oldest))).isEmpty();
        assertThat(store.get(oldest, 1L)).isEmpty();
        assertThat(store.spanCounts(List.of(Ingest.traceId(added - 1)))).containsEntry(Ingest.traceId(added - 1), 1);
    }

    @Test
    @Timeout(120)
    void sustainedIngestionKeepsUsageJustUnderTheCapAndDropsTheOldest() {
        MemoryStore store = new MemoryStore(new MemoryStoreConfig(MAX));
        Ingest in = new Ingest(store, 42, "a1");
        long sumAdded = 0;
        boolean evicted = false;
        int n = 0;
        while (sumAdded < 5 * MAX) {
            Span s = in.add(in.randomSpan(n));
            assertThat(s).as("Span %d stored", n).isNotNull();
            sumAdded += s.sizeEstimate();
            n++;
            StoreStatus st = store.status();
            assertThat(st.usedBytes()).as("after Span %d", n).isLessThanOrEqualTo(MAX);
            evicted |= st.spanCount() < n;
            if (evicted) {
                assertThat(st.usedBytes()).as("after Span %d", n).isGreaterThanOrEqualTo((long) (0.9 * MAX));
            }
        }

        assertThat(evicted).isTrue();
        assertEndState(store, n);
        assertThat(store.status().spanCount()).isLessThan(n);
    }

    @Test
    void aSpanBiggerThanTheCapIsNotStoredAndEvictsNothing() {
        MemoryStore store = new MemoryStore(new MemoryStoreConfig(64 * 1024));
        Ingest in = new Ingest(store, 1, "a1");
        for (int i = 0; i < 5; i++) {
            assertThat(in.add(simple(i))).isNotNull();
        }
        StoreStatus before = store.status();
        Call big = simple(5);
        for (int i = 0; i < 300; i++) {
            big.attr("big." + i, "x".repeat(500));
        }

        Span stored = in.add(big);

        assertThat(stored).isNull();
        assertThat(store.status()).isEqualTo(before);
        assertThat(store.spanCounts(List.of(Ingest.traceId(5)))).isEmpty();
        assertThat(store.spanCounts(List.of(Ingest.traceId(0)))).isNotEmpty();
        // the Store keeps working
        assertThat(in.add(simple(6))).isNotNull();
        assertThat(store.status().spanCount()).isEqualTo(6);
    }

    @Test
    void evictedTracesLeaveNoTraceBehind() {
        MemoryStore store = new MemoryStore(new MemoryStoreConfig(16 * 1024));
        Ingest in = new Ingest(store, 1, "a1");
        int n = 0;
        while (store.status().spanCount() == n && n < 10_000) {
            in.add(simple(n++));
        }
        assertThat(store.status().spanCount()).as("eviction started").isLessThan(n);
        for (int i = 0; i < 20; i++) {
            in.add(simple(n++));
        }

        List<String> ids = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ids.add(Ingest.traceId(i));
        }
        int present = store.spanCounts(ids).size();

        assertThat(present).isEqualTo((int) store.status().spanCount());
        assertThat(store.spanCounts(ids)).doesNotContainKey(Ingest.traceId(0));
        assertThat(store.attrValues("ordinal", 1000)).hasSize(present);
    }

    private static Call simple(int ordinal) {
        return Call.of("com.example.Svc", "handle", "()V").begin("http", 1_700_000_000_000L + ordinal)
                .at(0, 1_000_000L).traceId(Ingest.traceId(ordinal)).attr("ordinal", Integer.toString(ordinal));
    }
}
