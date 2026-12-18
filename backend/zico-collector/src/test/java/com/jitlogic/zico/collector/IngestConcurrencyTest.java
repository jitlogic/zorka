package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.Submission;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class IngestConcurrencyTest {

    private static final int SUBMITTERS = 8;
    private static final int SPANS_EACH = 500;
    private static final int RESETTERS = 2;

    @Test
    @Timeout(60)
    void spansOfConcurrentSessionsAllReachTheStoreWhileOtherSessionsReset() throws Exception {
        RecordingStore store = new RecordingStore();
        AgentSessions sessions =
                new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int t = 0; t < SUBMITTERS; t++) {
            String sid = String.format("%08x", 0x100 + t);
            long seed = t;
            tasks.add(() -> {
                TraceBuilder tb = new TraceBuilder(seed);
                start.await();
                int accepted = 0;
                for (int i = 0; i < SPANS_EACH; i++) {
                    Call root = Call.of("com.example.Svc" + (i % 7), "handle", "()V").begin("http", i)
                            .attr("i", Integer.toString(i))
                            .child(Call.of("com.example.Dao", "query", "()V"));
                    Submission sub = tb.encode(root);
                    List<IngestResult> r = RawDumpReplay.into(sessions, sub.entries(sid, i == 0));
                    if (r.get(r.size() - 1).equals(IngestResult.accepted(1))) {
                        accepted++;
                    }
                }
                return accepted;
            });
        }
        for (int t = 0; t < RESETTERS; t++) {
            String sid = String.format("%08x", 0x900 + t);
            long seed = 100 + t;
            tasks.add(() -> {
                TraceBuilder tb = new TraceBuilder(seed);
                start.await();
                int n = 0;
                for (int i = 0; i < 500; i++) {
                    tb.reset();
                    Submission sub = tb.encode(Call.of("com.example.R", "r" + i, "()V").begin("job", i));
                    if (sessions.submitAgd(sid, true, sub.agd()).status() == IngestResult.Status.ACCEPTED) {
                        n++;
                    }
                }
                return n;
            });
        }

        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> task : tasks) {
                futures.add(pool.submit(task));
            }
            start.countDown();
            for (int t = 0; t < SUBMITTERS; t++) {
                assertThat(futures.get(t).get(60, TimeUnit.SECONDS)).isEqualTo(SPANS_EACH);
            }
            for (int t = SUBMITTERS; t < tasks.size(); t++) {
                assertThat(futures.get(t).get(60, TimeUnit.SECONDS)).isEqualTo(500);
            }
        } finally {
            pool.shutdownNow();
        }

        List<Span> spans = store.spans();
        assertThat(spans).hasSize(SUBMITTERS * SPANS_EACH);
        Set<String> traceIds = new HashSet<>();
        spans.forEach(s -> traceIds.add(s.traceId()));
        assertThat(traceIds).hasSize(SUBMITTERS * SPANS_EACH);
        assertThat(spans).allSatisfy(s -> {
            assertThat(s.method()).isEqualTo("handle");
            assertThat(s.recs()).isEqualTo(2);
        });
        assertThat(sessions.sessionCount()).isEqualTo(SUBMITTERS + RESETTERS);
    }
}
