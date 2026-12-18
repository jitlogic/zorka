package com.jitlogic.zico.store.elastic;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.store.elastic.client.BulkOp;
import com.jitlogic.zico.store.elastic.client.BulkResult;
import com.jitlogic.zico.store.elastic.client.ElasticClient;
import com.jitlogic.zico.store.elastic.client.ElasticException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

/**
 * Sends queued Spans to Elasticsearch in {@code _bulk} requests from one daemon thread.
 *
 * <p>{@link #add} never blocks: a full queue drops the Span (counted, WARN at most once per minute). A batch is sent
 * when it holds {@code batchSize} Spans, {@code flushInterval} after its first Span, or at a flush Barrier. A whole
 * request failing with status 0, 429 or 5xx is retried after each back-off; then the batch is dropped. Items failing
 * with 429 are retried with the batch's retries; other failed items are dropped.
 */
final class BulkWriter {

    private static final Log LOG = LogFactory.getLog(BulkWriter.class);
    private static final long POLL_NANOS = TimeUnit.MILLISECONDS.toNanos(100);

    private sealed interface Entry permits SpanEntry, Barrier {
    }

    private record SpanEntry(long seq, Span span) implements Entry {
    }

    private record Barrier(CompletableFuture<Void> done) implements Entry {
    }

    private final ElasticClient client;
    private final Supplier<String> activeIndex;
    private final int batchSize;
    private final long flushIntervalNanos;
    private final List<Duration> backoff;
    private final BlockingQueue<Entry> queue;
    private final AtomicLong seq = new AtomicLong(System.currentTimeMillis() * 1000);
    private final AtomicLong dropped = new AtomicLong();
    private final RateLimitedLog warn = new RateLimitedLog(LOG, TimeUnit.MINUTES.toNanos(1));
    private final Thread thread;
    private volatile boolean closed;

    BulkWriter(ElasticClient client, Supplier<String> activeIndex, int batchSize, Duration flushInterval,
               int queueSize, List<Duration> backoff) {
        this.client = client;
        this.activeIndex = activeIndex;
        this.batchSize = batchSize;
        this.flushIntervalNanos = flushInterval.toNanos();
        this.backoff = List.copyOf(backoff);
        this.queue = new ArrayBlockingQueue<>(queueSize);
        this.thread = new Thread(this::run, "zico-elastic-writer");
        this.thread.setDaemon(true);
    }

    void start() {
        thread.start();
    }

    /** Queues {@code span}, or drops and counts it when the queue is full or the writer closed. */
    void add(Span span) {
        if (closed || !queue.offer(new SpanEntry(seq.getAndIncrement(), span))) {
            drop(1, "Elasticsearch writer queue full or closed: Span dropped");
        }
    }

    long dropped() {
        return dropped.get();
    }

    /** Sends everything queued before this call; returns when it was sent (or dropped). */
    void flush() {
        if (closed || !thread.isAlive()) {
            return;
        }
        Barrier b = new Barrier(new CompletableFuture<>());
        try {
            // waits in slices: a writer that has stopped meanwhile (close) never completes the Barrier
            while (!queue.offer(b, 1, TimeUnit.SECONDS)) {
                if (closed || !thread.isAlive()) {
                    return;
                }
            }
            while (true) {
                try {
                    b.done().get(1, TimeUnit.SECONDS);
                    return;
                } catch (TimeoutException e) {
                    if (!thread.isAlive()) {
                        return;
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            throw new IllegalStateException("flush failed", e.getCause());
        }
    }

    /**
     * Stops accepting Spans, sends what is queued and waits for the writer at most {@code timeout}; then interrupts
     * it. Whatever is still queued counts as dropped.
     */
    void close(Duration timeout) {
        closed = true;
        if (thread.isAlive()) {
            try {
                thread.join(timeout.toMillis());
                if (thread.isAlive()) {
                    LOG.warn("Elasticsearch writer did not finish within " + timeout + "; interrupting it");
                    thread.interrupt();
                    thread.join(TimeUnit.SECONDS.toMillis(5));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        List<Entry> left = new ArrayList<>();
        queue.drainTo(left);
        settle(left, "Elasticsearch writer closed: queued Spans dropped");
    }

    // ---- writer thread ----

    private void run() {
        List<SpanEntry> batch = new ArrayList<>(batchSize);
        List<Barrier> barriers = new ArrayList<>();
        try {
            while (!closed || !queue.isEmpty()) {
                Entry first = queue.poll(POLL_NANOS, TimeUnit.NANOSECONDS);
                if (first == null) {
                    continue;
                }
                long deadline = System.nanoTime() + flushIntervalNanos;
                Entry e = first;
                while (true) {
                    if (e instanceof Barrier b) {
                        barriers.add(b);
                        break;
                    }
                    batch.add((SpanEntry) e);
                    if (batch.size() >= batchSize) {
                        break;
                    }
                    e = next(deadline);
                    if (e == null) {
                        break;
                    }
                }
                try {
                    send(batch);
                } finally {
                    batch.clear();
                    barriers.forEach(b -> b.done().complete(null));
                    barriers.clear();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            settle(new ArrayList<>(batch), "Elasticsearch writer interrupted: Spans dropped");
            barriers.forEach(b -> b.done().complete(null));
        } catch (RuntimeException | Error e) {
            LOG.error("Elasticsearch writer failed; Spans are no longer written", e);
            closed = true;
            settle(new ArrayList<>(batch), "Elasticsearch writer failed: Spans dropped");
            barriers.forEach(b -> b.done().complete(null));
            List<Entry> left = new ArrayList<>();
            queue.drainTo(left);
            settle(left, "Elasticsearch writer failed: Spans dropped");
            throw e;
        }
    }

    /**
     * The next entry of the current batch, waiting until {@code deadline} (in slices, so that {@link #close} is
     * noticed); null when the batch is due. Once closed, only what is already queued.
     */
    private Entry next(long deadline) throws InterruptedException {
        while (true) {
            long left = deadline - System.nanoTime();
            if (closed || left <= 0) {
                return queue.poll();
            }
            Entry e = queue.poll(Math.min(left, POLL_NANOS), TimeUnit.NANOSECONDS);
            if (e != null) {
                return e;
            }
        }
    }

    /** Counts the Spans of {@code entries} as dropped and completes their Barriers. */
    private void settle(List<? extends Entry> entries, String message) {
        int spans = 0;
        for (Entry e : entries) {
            if (e instanceof Barrier b) {
                b.done().complete(null);
            } else {
                spans++;
            }
        }
        if (spans > 0) {
            drop(spans, message);
        }
    }

    private void send(List<SpanEntry> batch) throws InterruptedException {
        if (batch.isEmpty()) {
            return;
        }
        String index = activeIndex.get();
        List<BulkOp> ops = new ArrayList<>(batch.size());
        for (SpanEntry e : batch) {
            try {
                ops.add(BulkOp.index(index, SpanDocs.toDoc(e.span(), e.seq())));
            } catch (RuntimeException ex) {
                drop(1, "Span not convertible to a document, dropped: " + ex);
            }
        }
        if (ops.isEmpty()) {
            return;
        }
        for (int attempt = 0; ; attempt++) {
            String failure;
            try {
                BulkResult res = client.bulk(ops);
                ops = itemsToRetry(ops, res);
                if (ops.isEmpty()) {
                    return;
                }
                failure = ops.size() + " items rejected with 429";
            } catch (ElasticException e) {
                if (!retryable(e.status())) {
                    drop(ops.size(), "Elasticsearch bulk request failed, " + ops.size() + " Spans dropped: "
                            + e.getMessage());
                    return;
                }
                failure = e.getMessage();
            } catch (RuntimeException e) {
                drop(ops.size(), "Elasticsearch bulk request failed, " + ops.size() + " Spans dropped: " + e);
                return;
            }
            if (attempt >= backoff.size()) {
                drop(ops.size(), "Elasticsearch bulk request failed " + (attempt + 1) + " times, " + ops.size()
                        + " Spans dropped: " + failure);
                return;
            }
            try {
                Thread.sleep(backoff.get(attempt).toMillis());
            } catch (InterruptedException e) {
                drop(ops.size(), "Elasticsearch writer interrupted: Spans dropped");
                throw e;
            }
        }
    }

    /** The ops whose items failed with 429; other failed items are dropped and counted. */
    private List<BulkOp> itemsToRetry(List<BulkOp> ops, BulkResult res) {
        if (!res.errors()) {
            return List.of();
        }
        List<BulkOp> retry = new ArrayList<>();
        int failed = 0;
        String firstError = null;
        for (int i = 0; i < ops.size() && i < res.items().size(); i++) {
            BulkResult.BulkItem item = res.items().get(i);
            if (item.status() == 429) {
                retry.add(ops.get(i));
            } else if (item.status() < 200 || item.status() >= 300) {
                failed++;
                if (firstError == null) {
                    firstError = item.status() + " " + item.errorType() + ": " + item.reason();
                }
            }
        }
        if (failed > 0) {
            drop(failed, "Elasticsearch refused " + failed + " Spans, dropped; first: " + firstError);
        }
        return retry;
    }

    private static boolean retryable(int status) {
        return status == 0 || status == 429 || status >= 500;
    }

    private void drop(long n, String message) {
        dropped.addAndGet(n);
        warn.warn(message);
    }
}
