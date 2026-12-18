package com.jitlogic.zico.collector.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.CborPayload;
import com.jitlogic.zico.collector.RawDumpReplay;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.StoreStatus;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MemoryStoreTest {

    private static final String TRACES1_SPAN_ID_HEX = "daa83481d3fa575d";

    private static AgentSessions sessions(MemoryStore store) {
        return new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());
    }

    @Test
    void traces1ReplayIsSearchableGettableAndCounted() {
        MemoryStore store = new MemoryStore(new MemoryStoreConfig(4L << 20));
        RawDumpReplay.into(sessions(store), Fixtures.traces1());

        SpanPage page = store.search(SpanQuery.builder().build());

        assertThat(page.more()).isFalse();
        assertThat(page.spans()).hasSize(1);
        Span found = page.spans().get(0);
        assertThat(found.payload()).isNull();
        assertThat(found.traceId()).isEqualTo(Fixtures.TRACES1_TRACE_ID);
        assertThat(Span.hex(found.spanId())).isEqualTo(TRACES1_SPAN_ID_HEX);

        Optional<Span> got = store.get(Fixtures.TRACES1_TRACE_ID, found.spanId());
        assertThat(got).isPresent();
        assertThat(got.get().payload()).isInstanceOf(CborPayload.class);
        assertThat(got.get().withPayload(null)).isEqualTo(found);

        assertThat(store.spanCounts(List.of(Fixtures.TRACES1_TRACE_ID, "00000000000000000000000000000000")))
                .isEqualTo(Map.of(Fixtures.TRACES1_TRACE_ID, 1));
        assertThat(store.attrNames()).containsExactly("component", "db.statement", "db.type", "db.url",
                "local.host", "local.pid", "local.service", "thread.id", "thread.name");
        assertThat(store.attrValues("local.service", 10)).containsExactly("audit");

        StoreStatus status = store.status();
        assertThat(status).isEqualTo(new StoreStatus("memory", true, 1, got.get().sizeEstimate(), 4L << 20, null));
    }

    @Test
    void getAndSpanCountsAcceptUpperCaseTraceIds() {
        MemoryStore store = new MemoryStore(new MemoryStoreConfig(4L << 20));
        RawDumpReplay.into(sessions(store), Fixtures.traces1());
        long spanId = store.search(SpanQuery.builder().build()).spans().get(0).spanId();
        String upper = Fixtures.TRACES1_TRACE_ID.toUpperCase();

        assertThat(store.get(upper, spanId)).isPresent();
        assertThat(store.spanCounts(Set.of(upper))).isEqualTo(Map.of(upper, 1));
        assertThat(store.get(Fixtures.TRACES1_TRACE_ID, spanId + 1)).isEmpty();
    }

    @Test
    void emptyStoreHasNothingAndStatusZero() {
        MemoryStore store = new MemoryStore(new MemoryStoreConfig(1024));

        assertThat(store.search(SpanQuery.builder().build()).spans()).isEmpty();
        assertThat(store.attrNames()).isEmpty();
        assertThat(store.spanCounts(List.of("abc"))).isEmpty();
        assertThat(store.status()).isEqualTo(new StoreStatus("memory", true, 0, 0, 1024, null));
    }

    @Test
    void attrValuesAreAllDistinctAscendingAndCutAtLimit() {
        MemoryStore store = new MemoryStore(new MemoryStoreConfig(4L << 20));
        AgentSessions sessions = sessions(store);
        TraceBuilder tb = new TraceBuilder(7);
        for (int i = 0; i < 15; i++) {
            // values added in a scrambled order, two Spans share each of the first values
            String v = String.format("v%02d", (i * 7) % 13);
            Call root = Call.of("com.example.Svc", "run", "()V").begin("http", 1000 + i).attr("color", v)
                    .attr("other", "x");
            RawDumpReplay.into(sessions, tb.encode(root).entries("a1", i == 0));
        }

        List<String> all = store.attrValues("color", 100);

        assertThat(all).hasSize(13).isSorted().doesNotHaveDuplicates();
        assertThat(all.get(0)).isEqualTo("v00");
        assertThat(store.attrValues("color", 12)).isEqualTo(all.subList(0, 12));
        assertThat(store.attrValues("color", 1)).containsExactly("v00");
        assertThat(store.attrValues("nope", 10)).isEmpty();
        assertThatThrownBy(() -> store.attrValues("color", 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.attrValues(null, 5)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void configRejectsZeroAndNegativeSizesButAcceptsSmallOnes() {
        assertThatThrownBy(() -> new MemoryStoreConfig(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MemoryStoreConfig(-1)).isInstanceOf(IllegalArgumentException.class);

        assertThat(new MemoryStoreConfig(1024).maxSizeBytes()).isEqualTo(1024);
    }

    @Test
    void rotateIsUnsupported() {
        MemoryStore store = new MemoryStore(new MemoryStoreConfig(1024));

        assertThatThrownBy(store::rotate).isInstanceOf(UnsupportedOperationException.class);
    }
}
