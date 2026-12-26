package com.jitlogic.zico.collector.memory;

import static com.jitlogic.zico.collector.memory.MemoryStoreSizeCapTest.all;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPayload;
import com.jitlogic.zico.collector.StoreStatus;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class MemoryStoreAddAllTest {

    private static final long SIZE = 1000;

    @Test
    void storesTheSpansInTheirOrderAsAddOneByOneDoes() {
        Span a1 = span(1, 1);
        Span b1 = span(2, 2);
        Span a2 = span(1, 3);
        Span c1 = span(3, 4);
        Span a3 = span(1, 5);

        MemoryStore store = assertSameAsOneByOne(100 * SIZE, List.of(a1, b1), List.of(a2, c1, a3));

        assertThat(all(store)).containsExactly(a3, c1, a2, b1, a1);
    }

    @Test
    void aTraceLargerThanTheLimitKeepsItsNewestSpans() {
        List<Span> trace = trace(1, 8);

        MemoryStore store = assertSameAsOneByOne(5 * SIZE, trace(0, 2), trace);

        assertThat(all(store)).containsExactly(trace.get(7), trace.get(6), trace.get(5), trace.get(4), trace.get(3));
        assertThat(store.status()).isEqualTo(memory(5, 5 * SIZE, 5 * SIZE));
    }

    @Test
    void aSpanLargerThanTheLimitIsDroppedAndItsNeighboursAreStored() {
        List<Span> old = trace(0, 2);
        Span before = span(1, 1);
        Span tooLarge = span(1, 2, 5 * SIZE + 1);
        Span after = span(1, 3);

        MemoryStore store = assertSameAsOneByOne(5 * SIZE, old, List.of(before, tooLarge, after));

        assertThat(all(store)).containsExactly(after, before, old.get(1), old.get(0));
        assertThat(store.status()).isEqualTo(memory(4, 4 * SIZE, 5 * SIZE));
    }

    @Test
    void anEmptyCollectionChangesNothing() {
        MemoryStore store = new MemoryStore(new MemoryStoreConfig(5 * SIZE));
        store.addAll(trace(0, 2));

        store.addAll(List.of());

        assertThat(store.status()).isEqualTo(memory(2, 2 * SIZE, 5 * SIZE));
    }

    /** What makes {@code addAll} fail. */
    enum Bad {
        NULL_SPAN(NullPointerException.class),
        FAILING_ESTIMATE(IllegalStateException.class),
        NULL_TRACE_ID(NullPointerException.class);

        final Class<? extends Exception> thrown;

        Bad(Class<? extends Exception> thrown) {
            this.thrown = thrown;
        }

        Span span() {
            SpanPayload failing = () -> {
                throw new IllegalStateException("no size");
            };
            return switch (this) {
                case NULL_SPAN -> null;
                case FAILING_ESTIMATE -> MemoryStoreAddAllTest.span(1, 99).withPayload(failing);
                case NULL_TRACE_ID -> new Span(null, 99, 0, "http", 0, 0, 1, 1, 0, false, "C", "m", Map.of(), null, null);
            };
        }
    }

    static Stream<Arguments> badSpans() {
        // position of the bad Span in a trace of six good ones
        return Arrays.stream(Bad.values())
                .flatMap(bad -> Stream.of(0, 3, 6).map(at -> Arguments.of(bad, at)));
    }

    @ParameterizedTest(name = "{0} at {1}")
    @MethodSource("badSpans")
    void afterAnExceptionTheStoreIsAsBeforeTheCall(Bad bad, int at) {
        MemoryStore store = new MemoryStore(new MemoryStoreConfig(10 * SIZE));
        List<Span> old = trace(0, 6);
        store.addAll(old);
        StoreStatus status = store.status();
        List<Span> stored = all(store);
        List<Span> good = trace(1, 6); // with the old ones over the limit: a premature eviction would show
        List<Span> withBad = new ArrayList<>(good);
        withBad.add(at, bad.span());

        assertThatThrownBy(() -> store.addAll(withBad)).isInstanceOf(bad.thrown);

        assertThat(store.status()).isEqualTo(status);
        assertThat(all(store)).isEqualTo(stored);
        for (Span s : old) {
            assertThat(store.get(s.traceId(), s.spanId())).contains(s);
        }
        for (Span s : good) {
            assertThat(store.get(s.traceId(), s.spanId())).isEmpty();
        }

        store.addAll(good);

        assertThat(store.status()).isEqualTo(memory(10, 10 * SIZE, 10 * SIZE));
        List<Span> expected = new ArrayList<>(good.reversed());
        expected.addAll(old.reversed().subList(0, 4));
        assertThat(all(store)).isEqualTo(expected);
    }

    @Test
    @Timeout(60)
    void aReaderSeesStatusOnlyFromBeforeOrAfterAWholeCall() throws Exception {
        // 20 traces of 3000 Spans, the Span size growing with the trace: the later ones evict, each status differs
        List<List<Span>> traces = new ArrayList<>();
        for (int t = 0; t < 20; t++) {
            traces.add(trace(t, 3000, SIZE + 10 * t));
        }
        long limit = 8 * 3000 * SIZE;
        MemoryStore twin = new MemoryStore(new MemoryStoreConfig(limit));
        Set<StoreStatus> allowed = new HashSet<>();
        allowed.add(twin.status());
        for (List<Span> trace : traces) {
            twin.addAll(trace);
            allowed.add(twin.status());
        }

        MemoryStore store = new MemoryStore(new MemoryStoreConfig(limit));
        Set<StoreStatus> seen = new HashSet<>();
        Queue<Throwable> failures = new ConcurrentLinkedQueue<>();
        CountDownLatch polling = new CountDownLatch(1);
        AtomicBoolean done = new AtomicBoolean();
        Thread reader = new Thread(() -> {
            try {
                while (!done.get()) {
                    seen.add(store.status());
                    polling.countDown();
                }
                seen.add(store.status());
            } catch (Throwable e) {
                failures.add(e);
                polling.countDown();
            }
        }, "status-reader");

        reader.start();
        try {
            polling.await();
            traces.forEach(store::addAll);
        } finally {
            done.set(true);
            reader.join();
        }

        assertThat(failures).isEmpty();
        assertThat(seen).isSubsetOf(allowed);
    }

    /**
     * Adds the batches with {@code addAll} to one Store and Span by Span with {@code add} to a twin, checks that both
     * hold the same, and returns the first.
     */
    @SafeVarargs
    private static MemoryStore assertSameAsOneByOne(long limit, List<Span>... batches) {
        MemoryStore store = new MemoryStore(new MemoryStoreConfig(limit));
        MemoryStore twin = new MemoryStore(new MemoryStoreConfig(limit));
        List<String> ids = new ArrayList<>();
        for (List<Span> batch : batches) {
            store.addAll(batch);
            batch.forEach(twin::add);
            batch.forEach(s -> ids.add(s.traceId()));
        }
        assertThat(all(store)).isEqualTo(all(twin));
        assertThat(store.status()).isEqualTo(twin.status());
        assertThat(store.spanCounts(ids)).isEqualTo(twin.spanCounts(ids));
        return store;
    }

    private static StoreStatus memory(long spans, long bytes, long limit) {
        return new StoreStatus("memory", true, spans, bytes, limit, null);
    }

    /** Spans 1..{@code spans} of the trace with that ordinal. */
    private static List<Span> trace(int ordinal, int spans) {
        return trace(ordinal, spans, SIZE);
    }

    private static List<Span> trace(int ordinal, int spans, long size) {
        return LongStream.rangeClosed(1, spans).mapToObj(id -> span(ordinal, id, size)).toList();
    }

    private static Span span(int ordinal, long spanId) {
        return span(ordinal, spanId, SIZE);
    }

    /** A Span whose {@link Span#sizeEstimate()} is {@code size}. */
    private static Span span(int ordinal, long spanId, long size) {
        Span bare = new Span(MemoryStoreSizeCapTest.Ingest.traceId(ordinal), spanId, 0, "http", 0, 0, 1, 1, 0, false,
                "C", "m", Map.of(), null, null);
        long payload = size - bare.sizeEstimate();
        return bare.withPayload(() -> payload);
    }
}
