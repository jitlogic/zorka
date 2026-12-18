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
import com.jitlogic.zico.testkit.Submission;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class MemoryStoreConcurrencyTest {

    private static final long MAX = 4L << 20;
    private static final int WRITERS = 4;
    private static final int READERS = 2;
    private static final long RUN_NANOS = Duration.ofSeconds(5).toNanos();

    @Test
    @Timeout(60)
    void ingestingAndReadingThreadsKeepTheStoreWithinItsCapAndConsistent() throws Exception {
        MemoryStore store = new MemoryStore(new MemoryStoreConfig(MAX));
        AgentSessions sessions =
                new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());
        AtomicLong completed = new AtomicLong();
        Queue<Throwable> failures = new ConcurrentLinkedQueue<>();
        Queue<Span> recent = new ConcurrentLinkedQueue<>();
        CountDownLatch start = new CountDownLatch(1);
        long[] end = new long[1];
        List<Thread> threads = new ArrayList<>();

        for (int t = 0; t < WRITERS; t++) {
            int thread = t;
            threads.add(new Thread(() -> {
                try {
                    TraceBuilder tb = new TraceBuilder(thread);
                    Random random = new Random(thread);
                    String sid = String.format("%08x", 0x100 + thread);
                    start.await();
                    for (int i = 0; System.nanoTime() < end[0]; i++) {
                        Call root = Call.of("com.example.Svc" + random.nextInt(5), "handle", "()V")
                                .begin("http", 1_700_000_000_000L + i).at(0, 1_000_000L)
                                .attr("t", Integer.toString(thread)).attr("i", Integer.toString(i));
                        int calls = random.nextInt(40);
                        for (int c = 0; c < calls; c++) {
                            root.child(Call.of("com.example.Dao", "q" + random.nextInt(9), "()V").at(c * 1000L, 500));
                        }
                        Submission sub = tb.encode(root);
                        List<IngestResult> r = RawDumpReplay.into(sessions, sub.entries(sid, i == 0));
                        assertThat(r.get(r.size() - 1)).isEqualTo(IngestResult.accepted(1));
                        completed.incrementAndGet();
                        if (i % 20 == 0) {
                            store.get(sub.traceId(), sub.spanIds().get(0)).ifPresent(recent::add);
                            while (recent.size() > 50) {
                                recent.poll();
                            }
                        }
                    }
                } catch (Throwable e) {
                    failures.add(e);
                }
            }, "writer-" + t));
        }
        for (int t = 0; t < READERS; t++) {
            int thread = t;
            threads.add(new Thread(() -> {
                try {
                    Random random = new Random(1000 + thread);
                    boolean evictedAndFull = false;
                    start.await();
                    while (System.nanoTime() < end[0]) {
                        long done = completed.get();
                        StoreStatus st = store.status();
                        assertThat(st.usedBytes()).isLessThanOrEqualTo(MAX);
                        if (st.spanCount() < done && st.usedBytes() >= (long) (0.9 * MAX)) {
                            evictedAndFull = true;
                        }
                        if (evictedAndFull) {
                            assertThat(st.usedBytes()).isGreaterThanOrEqualTo((long) (0.9 * MAX));
                        }
                        SpanQuery.Builder q = SpanQuery.builder().limit(1 + random.nextInt(300));
                        switch (random.nextInt(4)) {
                            case 0 -> q.attrs(Map.of("t", Integer.toString(random.nextInt(WRITERS))));
                            case 1 -> q.text("q" + random.nextInt(9));
                            case 2 -> q.rootsOnly(true).minDurationNs(1_000_000L);
                            default -> {
                                Span any = recent.peek();
                                if (any != null) {
                                    q.traceId(any.traceId());
                                }
                            }
                        }
                        SpanPage page = store.search(q.build());
                        assertDescendingPerWriter(page.spans());
                        Span seen = recent.peek();
                        if (seen != null) {
                            store.get(seen.traceId(), seen.spanId()).ifPresent(s -> assertThat(s.traceId())
                                    .isEqualTo(seen.traceId()));
                            store.spanCounts(List.of(seen.traceId()));
                        }
                        assertThat(store.attrValues("t", 100)).hasSizeLessThanOrEqualTo(WRITERS);
                    }
                } catch (Throwable e) {
                    failures.add(e);
                }
            }, "reader-" + t));
        }

        threads.forEach(Thread::start);
        end[0] = System.nanoTime() + RUN_NANOS;
        start.countDown();
        for (Thread th : threads) {
            th.join(30_000);
            assertThat(th.isAlive()).as(th.getName() + " finished").isFalse();
        }

        if (!failures.isEmpty()) {
            AssertionError e = new AssertionError(failures.size() + " thread failure(s), first: " + failures.peek());
            failures.forEach(e::addSuppressed);
            throw e;
        }
        assertThat(completed.get()).as("ingested Spans").isGreaterThan(0);

        List<Span> stored = MemoryStoreSizeCapTest.all(store);
        StoreStatus status = store.status();
        assertThat(status.spanCount()).isEqualTo(stored.size());
        assertThat(status.spanCount()).as("eviction took place").isLessThan(completed.get());
        assertThat(status.usedBytes()).isEqualTo(stored.stream().mapToLong(Span::sizeEstimate).sum());
        assertThat(status.usedBytes()).isBetween((long) (0.9 * MAX), MAX);
        assertDescendingPerWriter(stored);
        Map<String, Integer> expected = new HashMap<>();
        stored.forEach(s -> expected.merge(s.traceId(), 1, Integer::sum));
        assertThat(store.spanCounts(expected.keySet())).isEqualTo(expected);
    }

    /** Spans of one writer come out in reverse arrival order: their per-writer counter {@code i} strictly decreases. */
    private static void assertDescendingPerWriter(List<Span> spans) {
        Map<String, Long> last = new HashMap<>();
        for (Span s : spans) {
            String t = s.attrs().get("t");
            long i = Long.parseLong(s.attrs().get("i"));
            Long prev = last.put(t, i);
            if (prev != null) {
                assertThat(i).as("writer %s: i after %d", t, prev).isLessThan(prev);
            }
        }
    }
}
