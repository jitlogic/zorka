package com.jitlogic.zico.store.elastic;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.StoreStatus;
import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.collector.memory.MemoryStoreConfig;
import com.jitlogic.zico.store.elastic.client.ElasticClient;
import com.jitlogic.zico.store.elastic.client.ElasticContainerSupport;
import com.jitlogic.zico.store.elastic.client.IndexInfo;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

/** Writer timing, rotation, retention, attribute values and status against Elasticsearch 9.x. */
@Testcontainers(disabledWithoutDocker = true)
class ElasticStoreTest {

    static final String PREFIX = ElasticContainerSupport.uniquePrefix();
    static final AtomicInteger STORES = new AtomicInteger();
    static ElasticClient client;

    final List<ElasticStore> stores = new ArrayList<>();

    @BeforeAll
    static void connect() {
        client = ElasticContainerSupport.client();
    }

    @AfterAll
    static void deleteIndexes() {
        client.catIndices(PREFIX + "*").forEach(i -> client.deleteIndex(i.name()));
    }

    @AfterEach
    void closeStores() {
        stores.forEach(ElasticStore::close);
    }

    /** A fresh prefix per Store, so tests do not see each other's indexes. */
    static String prefix() {
        return PREFIX + "-" + STORES.incrementAndGet();
    }

    ElasticStore start(String prefix, long indexSize, int indexCount, int batchSize, Duration flushInterval,
                       Duration rotationCheck) {
        ElasticStore s = new ElasticStore(client, new ElasticStoreConfig(prefix, 1, 0, indexSize, indexCount,
                batchSize, flushInterval, 10_000, 1000, rotationCheck));
        stores.add(s);
        s.start();
        return s;
    }

    ElasticStore start(String prefix) {
        return start(prefix, 1L << 30, 16, 500, Duration.ofSeconds(1), Duration.ofHours(1));
    }

    static Span span(long id, Map<String, String> attrs) {
        return new Span("00000000000000000000000000abcdef", id, 0, "http", 1_700_000_000_000L + id, 1000, 1, 1, 0,
                false, "com.example.Svc", "call", attrs, null, null);
    }

    static Span span(long id) {
        return span(id, Map.of("component", "http"));
    }

    static List<Span> all(ElasticStore s) {
        return s.search(SpanQuery.builder().limit(SpanQuery.MAX_LIMIT).build()).spans();
    }

    static void await(String what, Duration timeout, BooleanSupplier done) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (!done.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("timed out waiting for " + what);
            }
            Thread.sleep(100);
        }
    }

    // ---- bulk writer ----

    @Test
    void thousandSpansInBatchesOfHundredAreSearchableAfterFlush() {
        ElasticStore s = start(prefix(), 1L << 30, 16, 100, Duration.ofSeconds(1), Duration.ofHours(1));
        for (int i = 1; i <= 1000; i++) {
            s.add(span(i));
        }
        s.flush();

        assertThat(all(s)).hasSize(1000);
        assertThat(s.droppedSpans()).isZero();
    }

    @Test
    void singleSpanIsSearchableWithinThreeSecondsWithoutFlush() throws Exception {
        ElasticStore s = start(prefix());
        long t0 = System.nanoTime();
        s.add(span(1));

        await("the Span to be searchable", Duration.ofSeconds(3), () -> all(s).size() == 1);
        assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    void closeWritesQueuedSpans() {
        String prefix = prefix();
        ElasticStore s = start(prefix, 1L << 30, 16, 500, Duration.ofSeconds(60), Duration.ofHours(1));
        for (int i = 1; i <= 5; i++) {
            s.add(span(i));
        }
        s.close();
        client.refresh(prefix + "-spans-*");

        assertThat(all(s)).hasSize(5);
        assertThat(s.droppedSpans()).isZero();
    }

    // ---- rotation ----

    @Test
    void rotationKeepsTheNewestIndexesAndSearchSpansThem() throws Exception {
        String prefix = prefix();
        ElasticStore s = start(prefix, 1024, 2, 500, Duration.ofSeconds(1), Duration.ofHours(1));
        Set<Long> expected = new HashSet<>();
        for (int round = 1; round <= 3; round++) {
            assertThat(s.activeIndex()).isEqualTo(String.format("%s-spans-%06d", prefix, round));
            for (int i = 0; i < 20; i++) {
                long id = round * 100L + i;
                s.add(span(id));
                if (round > 1) {
                    expected.add(id);
                }
            }
            s.flush();
            if (round < 3) {
                String before = s.activeIndex();
                await("rotation", Duration.ofSeconds(30), () -> {
                    s.checkRotation();
                    return !s.activeIndex().equals(before);
                });
            }
        }
        s.flush();

        assertThat(client.catIndices(prefix + "-spans-*")).extracting(IndexInfo::name)
                .containsExactlyInAnyOrder(prefix + "-spans-000002", prefix + "-spans-000003");
        assertThat(all(s)).extracting(Span::spanId).containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void periodicCheckRotatesAnIndexOverSize() throws Exception {
        String prefix = prefix();
        ElasticStore s = start(prefix, 1024, 16, 500, Duration.ofSeconds(1), Duration.ofMillis(300));
        for (int i = 1; i <= 20; i++) {
            s.add(span(i));
        }
        s.flush();

        await("periodic rotation", Duration.ofSeconds(30),
                () -> s.activeIndex().equals(prefix + "-spans-000002"));
    }

    @Test
    void rotateCreatesTheNextIndexAndNewSpansGoThere() {
        String prefix = prefix();
        ElasticStore s = start(prefix);
        s.add(span(1));
        s.flush();

        s.rotate();
        s.add(span(2));
        s.flush();

        String next = prefix + "-spans-000002";
        assertThat(s.activeIndex()).isEqualTo(next);
        var hits = client.search(next, JsonMapper.builder().build().readTree("{\"query\":{\"match_all\":{}}}"))
                .at("/hits/hits");
        assertThat(hits).hasSize(1);
        assertThat(SpanDocs.fromSource(hits.get(0).get("_source"), false).spanId()).isEqualTo(2);
        assertThat(all(s)).hasSize(2);
    }

    @Test
    void startUpPicksTheHighestExistingIndex() {
        String prefix = prefix();
        ElasticStoreConfig cfg = new ElasticStoreConfig(prefix, 1, 0, 1L << 30, 16, 500, Duration.ofSeconds(1),
                100, 1000, Duration.ofHours(1));
        client.createIndex(prefix + "-spans-000003", SpanDocs.mapping(cfg));
        client.createIndex(prefix + "-spans-000012", SpanDocs.mapping(cfg));

        ElasticStore s = start(prefix);

        assertThat(s.activeIndex()).isEqualTo(prefix + "-spans-000012");
    }

    // ---- reads ----

    @Test
    void attrValuesGoesBeyondTen() {
        ElasticStore s = start(prefix());
        MemoryStore reference = new MemoryStore(new MemoryStoreConfig(1L << 30));
        for (int i = 0; i < 60; i++) {
            Span sp = span(i + 1, Map.of("customer", String.format("c%03d", 59 - i)));
            s.add(sp);
            reference.add(sp);
        }
        s.flush();

        List<String> values = s.attrValues("customer", 50);
        assertThat(values).hasSize(50).doesNotHaveDuplicates();
        assertThat(values).isEqualTo(reference.attrValues("customer", 50));
    }

    @Test
    void statusCountsTheStoreIndexes() {
        String prefix = prefix();
        ElasticStore s = start(prefix, 4096, 3, 500, Duration.ofSeconds(1), Duration.ofHours(1));
        for (int i = 1; i <= 10; i++) {
            s.add(span(i));
        }
        s.flush();

        StoreStatus st = s.status();
        assertThat(st.type()).isEqualTo("elastic");
        assertThat(st.available()).isTrue();
        assertThat(st.spanCount()).isEqualTo(10);
        assertThat(st.usedBytes()).isPositive();
        assertThat(st.maxBytes()).isEqualTo(3 * 4096);
        assertThat(st.message()).isEqualTo("1 indexes, active " + prefix + "-spans-000001");
    }
}
