package com.jitlogic.zico.collector.memory;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.RawDumpReplay;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MemoryStorePagingTest {

    private MemoryStore store;
    private AgentSessions sessions;
    private TraceBuilder tb;
    private boolean first = true;

    @BeforeEach
    void setUp() {
        store = new MemoryStore(new MemoryStoreConfig(16L << 20));
        sessions = new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());
        tb = new TraceBuilder(3);
    }

    private void submit(Call root) {
        RawDumpReplay.into(sessions, tb.encode(root).entries("c3", first));
        first = false;
    }

    /** {@code n} root Spans {@code s00..}, in this arrival order, all with attribute {@code group=g}. */
    private void addGroup(int n) {
        for (int i = 0; i < n; i++) {
            submit(Call.of("com.example.Svc", String.format("s%02d", i), "()V").begin("http", 1000 + i)
                    .attr("group", "g"));
        }
    }

    private static List<String> methods(SpanPage page) {
        return page.spans().stream().map(Span::method).toList();
    }

    @Test
    void resultsComeInReverseArrivalOrderNotTstampOrder() {
        // tstamps deliberately not ascending
        submit(Call.of("com.example.Svc", "first", "()V").begin("http", 5000));
        submit(Call.of("com.example.Svc", "second", "()V").begin("http", 1000));
        submit(Call.of("com.example.Svc", "third", "()V").begin("http", 3000));

        assertThat(methods(store.search(SpanQuery.builder().build()))).containsExactly("third", "second", "first");
    }

    @Test
    void aNestedSpanAddedBeforeItsParentIsListedAfterIt() {
        submit(Call.of("com.example.Svc", "parent", "()V").begin("http", 1000).spanId(0x11)
                .child(Call.of("com.example.Dao", "nested", "()V").begin("db", 1001).spanId(0x22).parentId(0x11).flags(0x0108)));

        assertThat(methods(store.search(SpanQuery.builder().build()))).containsExactly("parent", "nested");
    }

    @Test
    void aWholeTraceIsAlsoNewestFirst() {
        String traceId = "abababababababababababababababab";
        submit(Call.of("com.example.Svc", "parent", "()V").begin("http", 1000).spanId(0x11).traceId(traceId)
                .child(Call.of("com.example.Dao", "nested", "()V").begin("db", 1001).spanId(0x22).parentId(0x11).flags(0x0108)));

        assertThat(methods(store.search(SpanQuery.builder().traceId(traceId).build())))
                .containsExactly("parent", "nested");
    }

    @Test
    void limitFiveOverTwelveMatchesGivesThreePagesWithMore() {
        addGroup(12);
        SpanQuery.Builder q = SpanQuery.builder().limit(5);

        SpanPage p1 = store.search(q.offset(0).build());
        SpanPage p2 = store.search(q.offset(5).build());
        SpanPage p3 = store.search(q.offset(10).build());

        assertThat(methods(p1)).containsExactly("s11", "s10", "s09", "s08", "s07");
        assertThat(p1.more()).isTrue();
        assertThat(methods(p2)).containsExactly("s06", "s05", "s04", "s03", "s02");
        assertThat(p2.more()).isTrue();
        assertThat(methods(p3)).containsExactly("s01", "s00");
        assertThat(p3.more()).isFalse();
    }

    @Test
    void aPageEndingExactlyAtTheLastMatchHasNoMore() {
        addGroup(10);

        SpanPage page = store.search(SpanQuery.builder().limit(5).offset(5).build());

        assertThat(page.spans()).hasSize(5);
        assertThat(page.more()).isFalse();
    }

    @Test
    void pagingAppliesToMatchesOnly() {
        addGroup(6);
        submit(Call.of("com.example.Svc", "other", "()V").begin("http", 2000).attr("group", "x"));

        SpanPage page = store.search(SpanQuery.builder().attrs(java.util.Map.of("group", "g")).limit(2).offset(1)
                .build());

        assertThat(methods(page)).containsExactly("s04", "s03");
        assertThat(page.more()).isTrue();
    }

    @Test
    void offsetBeyondTheMatchesGivesAnEmptyPageWithoutMore() {
        addGroup(12);

        SpanPage page = store.search(SpanQuery.builder().offset(12).build());
        SpanPage far = store.search(SpanQuery.builder().offset(5000).build());

        assertThat(page.spans()).isEmpty();
        assertThat(page.more()).isFalse();
        assertThat(far.spans()).isEmpty();
        assertThat(far.more()).isFalse();
    }

    @Test
    void withPayloadDecidesWhetherPayloadsAreReturned() {
        addGroup(3);

        List<Span> without = store.search(SpanQuery.builder().withPayload(false).build()).spans();
        List<Span> with = store.search(SpanQuery.builder().withPayload(true).build()).spans();

        assertThat(without).hasSize(3).allSatisfy(s -> assertThat(s.payload()).isNull());
        assertThat(with).hasSize(3).allSatisfy(s -> assertThat(s.payload()).isNotNull());
    }

    @Test
    void dataSetIsListedInReverseAddOrder() {
        MemoryStore s = new MemoryStore(new MemoryStoreConfig(16L << 20));
        SearchDataSet data = SearchDataSet.load(s);
        List<String> expected = new ArrayList<>(SearchDataSet.NAMES);
        java.util.Collections.reverse(expected);

        assertThat(data.names(s.search(SpanQuery.builder().limit(100).build()))).isEqualTo(expected);
    }
}
