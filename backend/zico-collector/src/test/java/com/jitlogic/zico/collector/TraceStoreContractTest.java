package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.collector.extract.MethodStats;
import com.jitlogic.zico.collector.extract.SpanTrees;
import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.collector.memory.MemoryStoreConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A Store under test returns the same results as the memory Store (the reference) for {@link ContractDataSet}: each
 * Store is fed through its own {@link AgentSessions} once per class, then every query and check compares the two.
 * Search results are compared as ordered lists of full Span metadata (every component but the payload).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class TraceStoreContractTest {

    private static final Instant BASE = ContractDataSet.BASE;
    private static final String UNKNOWN_TRACE = "00000000000000000000000000000bad";

    private Path tempDir;
    private TraceStore reference;
    private TraceStore store;

    /** An empty Store under test, keeping its files (if any) under {@code tempDir}. */
    protected abstract TraceStore createStore(Path tempDir) throws Exception;

    /**
     * Called once after ingestion, before any check; returns the Store to query. Default: {@code written}
     * unchanged.
     */
    protected TraceStore afterIngest(TraceStore written) throws Exception {
        return written;
    }

    @BeforeAll
    public void ingest() throws Exception {
        tempDir = Files.createTempDirectory("zico-contract");
        reference = new MemoryStore(new MemoryStoreConfig(1L << 30));
        feed(reference);
        TraceStore written = createStore(tempDir);
        feed(written);
        store = afterIngest(written);
    }

    @AfterAll
    public void cleanUp() throws IOException {
        if (store != null) {
            store.close();
        }
        try (Stream<Path> files = Files.walk(tempDir)) {
            for (Path p : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }

    private static void feed(TraceStore s) {
        AgentSessions sessions = new AgentSessions(s, new AgentSessionsConfig(Duration.ofMinutes(15)),
                Clock.systemUTC());
        for (IngestResult r : RawDumpReplay.into(sessions, ContractDataSet.entries())) {
            if (r.status() != IngestResult.Status.ACCEPTED) {
                throw new IllegalStateException("data set not accepted: " + r);
            }
        }
    }

    // ---- search ----

    static Stream<Arguments> queries() {
        long ms = 1_000_000L;
        return Stream.of(
                q("no filter", b(), true),
                q("traceId", b().traceId(ContractDataSet.DISTRIBUTED_TRACE_ID.toUpperCase()), true),
                q("traceId+spanId", b().traceId(ContractDataSet.DISTRIBUTED_TRACE_ID).spanId(0x1002L), true),
                q("rootsOnly", b().rootsOnly(true), true),
                q("errorsOnly", b().errorsOnly(true), true),
                q("minDuration 500ms", b().minDurationNs(500 * ms), true),
                q("from/to range", b().from(BASE.plusSeconds(25 * 60)).to(BASE.plusSeconds(95 * 60)), true),
                q("text in method name", b().text("CHARGE"), true),
                q("text in attribute value", b().text("alic"), true),
                q("text in attribute key", b().text("http.meth"), true),
                q("one attribute", b().attrs(Map.of("component", "http")), true),
                q("two attributes", b().attrs(Map.of("component", "http", "local.service", "backend")), true),
                q("attribute key nobody has", b().attrs(Map.of("nobody.has", "x")), false),
                q("errorsOnly+minDuration", b().errorsOnly(true).minDurationNs(200 * ms), true),
                q("rootsOnly+attribute+time range", b().rootsOnly(true).attrs(Map.of("component", "http"))
                        .from(BASE).to(BASE.plusSeconds(2 * 3600)), true),
                q("paging limit 2 offset 0", b().limit(2).offset(0), true),
                q("paging limit 2 offset 2", b().limit(2).offset(2), true),
                q("paging offset past the end", b().limit(2).offset(ContractDataSet.SPAN_COUNT + 5), false),
                q("paging offset near Integer.MAX_VALUE", b().limit(50).offset(Integer.MAX_VALUE - 5), false));
    }

    private static SpanQuery.Builder b() {
        return SpanQuery.builder();
    }

    private static Arguments q(String name, SpanQuery.Builder query, boolean matches) {
        return Arguments.of(name, query.build(), matches);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queries")
    public void searchGivesTheSameResultsAsTheMemoryStore(String name, SpanQuery query, boolean matches) {
        SpanPage expected = reference.search(query);
        SpanPage actual = store.search(query);

        if (matches) {
            assertThat(expected.spans()).as("reference result of '%s'", name).isNotEmpty();
        } else {
            assertThat(expected.spans()).as("reference result of '%s'", name).isEmpty();
        }
        assertThat(meta(actual.spans())).as(name).containsExactlyElementsOf(meta(expected.spans()));
        assertThat(actual.more()).as(name + ": more").isEqualTo(expected.more());
    }

    @Test
    public void searchWithPayloadCarriesTheSameCallTrees() {
        SpanQuery q = b().withPayload(true).limit(SpanQuery.MAX_LIMIT).build();
        List<Span> expected = reference.search(q).spans();
        List<Span> actual = store.search(q).spans();

        assertThat(meta(actual)).containsExactlyElementsOf(meta(expected));
        for (int i = 0; i < expected.size(); i++) {
            assertThat(CallTrees.of(actual.get(i))).isEqualTo(CallTrees.of(expected.get(i)));
        }
    }

    // ---- other checks ----

    @Test
    public void getReturnsEverySpanWithEqualCallTreeAndMethodStats() {
        List<Span> all = all(reference);
        assertThat(all).hasSize(ContractDataSet.SPAN_COUNT);
        for (Span s : all) {
            Span expected = reference.get(s.traceId(), s.spanId()).orElseThrow();
            Span actual = store.get(s.traceId(), s.spanId()).orElseThrow();
            String id = s.traceId() + "/" + Span.hex(s.spanId());

            assertThat(actual.withPayload(null)).as(id).isEqualTo(expected.withPayload(null));
            assertThat(CallTrees.of(actual)).as(id).isEqualTo(CallTrees.of(expected));
            assertThat(MethodStats.of(CallTrees.of(actual))).as(id).isEqualTo(MethodStats.of(CallTrees.of(expected)));
        }
        assertThat(reference.get(UNKNOWN_TRACE, 1)).isEmpty();
        assertThat(store.get(UNKNOWN_TRACE, 1)).isEmpty();
    }

    @Test
    public void spanTreesOfEveryTraceAreEqual() {
        for (String traceId : traceIds()) {
            SpanQuery q = b().traceId(traceId).limit(SpanQuery.MAX_LIMIT).build();
            assertThat(SpanTrees.of(store.search(q).spans())).as(traceId)
                    .isEqualTo(SpanTrees.of(reference.search(q).spans()));
        }
    }

    @Test
    public void spanCountsAreEqual() {
        List<String> ids = new ArrayList<>(traceIds());
        ids.add(UNKNOWN_TRACE);

        Map<String, Integer> expected = reference.spanCounts(ids);
        assertThat(expected).hasSize(ids.size() - 1);
        assertThat(store.spanCounts(ids)).isEqualTo(expected);
    }

    @Test
    public void attrNamesAreEqual() {
        assertThat(reference.attrNames()).contains("component", "local.service", "customer");
        assertThat(store.attrNames()).containsExactlyElementsOf(reference.attrNames());
    }

    @Test
    public void attrValuesAreEqualForEveryKey() {
        for (String key : reference.attrNames()) {
            assertThat(new HashSet<>(store.attrValues(key, 1000))).as(key)
                    .isEqualTo(new HashSet<>(reference.attrValues(key, 1000)));
            assertThat(store.attrValues(key, 1)).as(key).hasSize(1);
            assertThat(reference.attrValues(key, 1)).as(key).hasSize(1);
        }
    }

    @Test
    public void dataSetCoversErrorsServicesAndTheDistributedTrace() {
        List<Span> all = all(reference);

        assertThat(all.stream().filter(Span::error).count()).isGreaterThanOrEqualTo(2);
        assertThat(all).anyMatch(s -> s.errors() > 0 && !s.error());
        assertThat(all).anyMatch(s -> !s.attrs().containsKey("component"));
        assertThat(reference.spanCounts(List.of(ContractDataSet.DISTRIBUTED_TRACE_ID)))
                .containsEntry(ContractDataSet.DISTRIBUTED_TRACE_ID, 3);
        assertThat(reference.search(b().traceId(ContractDataSet.DISTRIBUTED_TRACE_ID).build()).spans())
                .extracting(s -> s.attrs().get("local.service")).contains("frontend", "backend");
        assertThat(all).extracting(Span::durationNs).contains(1_000_000L, 2_000_000_000L);
        List<Span> built = all.stream().filter(s -> s.tstamp() >= BASE.toEpochMilli()).toList();
        long span = built.stream().mapToLong(Span::tstamp).max().orElseThrow()
                - built.stream().mapToLong(Span::tstamp).min().orElseThrow();
        assertThat(span).isGreaterThanOrEqualTo(Duration.ofMinutes(170).toMillis());
    }

    private static List<Span> all(TraceStore s) {
        return s.search(SpanQuery.builder().limit(SpanQuery.MAX_LIMIT).build()).spans();
    }

    private Set<String> traceIds() {
        Set<String> ids = new HashSet<>();
        all(reference).forEach(s -> ids.add(s.traceId()));
        return ids;
    }

    private static List<Span> meta(List<Span> spans) {
        return spans.stream().map(s -> s.withPayload(null)).toList();
    }
}
