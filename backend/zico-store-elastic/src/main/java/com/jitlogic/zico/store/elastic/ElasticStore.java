package com.jitlogic.zico.store.elastic;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.StoreStatus;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.store.elastic.client.ElasticClient;
import com.jitlogic.zico.store.elastic.client.ElasticException;
import com.jitlogic.zico.store.elastic.client.IndexInfo;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedSet;
import tools.jackson.databind.JsonNode;

/**
 * {@link TraceStore} on Elasticsearch 8.x/9.x: Spans written in bulk by a writer thread to size-rotated indexes
 * {@code <prefix>-spans-%06d}, searched over {@code <prefix>-spans-*} with the memory Store's results.
 *
 * <p>Lifecycle: {@link #start()} (version check, active index, writer and rotation threads), then
 * {@link #add}/queries, then {@link #close()}. Writes become searchable after {@code flushInterval} plus the index
 * refresh; {@link #flush()} makes them searchable at once. The {@link ElasticClient} belongs to the caller and is not
 * closed here.
 */
public final class ElasticStore implements TraceStore, AutoCloseable {

    static final List<Duration> BACKOFF = List.of(Duration.ofSeconds(1), Duration.ofSeconds(2),
            Duration.ofSeconds(4));
    static final Duration CLOSE_TIMEOUT = Duration.ofSeconds(30);

    private final ElasticClient client;
    private final ElasticStoreConfig cfg;
    private final IndexRotation rotation;
    private final BulkWriter writer;

    public ElasticStore(ElasticClient client, ElasticStoreConfig config) {
        this(client, config, BACKOFF);
    }

    /** With the bulk retry back-offs given (tests use milliseconds). */
    ElasticStore(ElasticClient client, ElasticStoreConfig config, List<Duration> backoff) {
        this.client = Objects.requireNonNull(client, "client");
        this.cfg = Objects.requireNonNull(config, "config");
        this.rotation = new IndexRotation(client, config);
        this.writer = new BulkWriter(client, rotation::active, config.batchSize(), config.flushInterval(),
                config.queueSize(), backoff);
    }

    /**
     * Checks that {@code GET /} reports Elasticsearch 8.x or 9.x, picks or creates the active index and starts the
     * writer and the rotation check.
     *
     * @throws IllegalStateException if Elasticsearch is unreachable, not 8.x/9.x or OpenSearch
     */
    public void start() {
        JsonNode info;
        try {
            info = client.info();
        } catch (ElasticException e) {
            throw new IllegalStateException("Elasticsearch is not reachable: " + e.getMessage(), e);
        }
        checkVersion(info);
        try {
            rotation.start();
        } catch (ElasticException e) {
            throw new IllegalStateException("Cannot open the Elasticsearch indexes " + cfg.pattern() + ": "
                    + e.getMessage(), e);
        }
        writer.start();
        rotation.schedule();
    }

    static void checkVersion(JsonNode info) {
        JsonNode version = info != null ? info.path("version") : null;
        String distribution = version != null && version.hasNonNull("distribution")
                ? version.get("distribution").asString() : null;
        if (distribution != null && !distribution.equals("elasticsearch")) {
            throw new IllegalStateException("OpenSearch is not supported (distribution '" + distribution
                    + "'); zico needs Elasticsearch 8.x or 9.x");
        }
        String number = version != null && version.hasNonNull("number") ? version.get("number").asString() : "";
        int dot = number.indexOf('.');
        String major = dot > 0 ? number.substring(0, dot) : number;
        if (!major.equals("8") && !major.equals("9")) {
            throw new IllegalStateException("Elasticsearch " + (number.isEmpty() ? "of unknown version" : number)
                    + " is not supported; zico needs Elasticsearch 8.x or 9.x");
        }
    }

    /** Queues the Span for the writer; never blocks (a full queue drops it, see {@link #droppedSpans()}). */
    @Override
    public void add(Span span) {
        writer.add(Objects.requireNonNull(span, "span"));
    }

    /** Sends every Span added before this call, then refreshes the indexes: read-your-writes for tests and tools. */
    public void flush() {
        writer.flush();
        client.refresh(cfg.pattern());
    }

    /** Spans not written: queue full, refused by Elasticsearch, retries exhausted, or added after close. */
    public long droppedSpans() {
        return writer.dropped();
    }

    /** Stops the rotation check, writes the queued Spans (waiting at most 30 s) and stops the writer. */
    @Override
    public void close() {
        rotation.close();
        writer.close(CLOSE_TIMEOUT);
    }

    @Override
    public SpanPage search(SpanQuery query) {
        if (SpanQueries.outsideWindow(query)) {
            return new SpanPage(List.of(), false);
        }
        return SpanQueries.page(client.search(cfg.pattern(), SpanQueries.search(query)), query);
    }

    @Override
    public Optional<Span> get(String traceId, long spanId) {
        JsonNode hits = client.search(cfg.pattern(), SpanQueries.get(traceId, spanId)).at("/hits/hits");
        if (hits.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(SpanDocs.fromSource(hits.get(0).get("_source"), true));
    }

    @Override
    public Map<String, Integer> spanCounts(Collection<String> traceIds) {
        if (traceIds.isEmpty()) {
            return Map.of();
        }
        return SpanQueries.spanCountsOf(client.search(cfg.pattern(), SpanQueries.spanCounts(traceIds)), traceIds);
    }

    @Override
    public SortedSet<String> attrNames() {
        return SpanQueries.attrNamesOf(client.search(cfg.pattern(), SpanQueries.attrNames(cfg.termsSize())));
    }

    @Override
    public List<String> attrValues(String key, int limit) {
        Objects.requireNonNull(key, "key");
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
        JsonNode res = client.search(cfg.pattern(), SpanQueries.attrValues(key, limit, cfg.termsSize()));
        return SpanQueries.attrValuesOf(res, key, limit);
    }

    /**
     * One {@code _cat/indices} call: available when the active index is green or yellow; counts summed over the
     * Store's indexes; {@code maxBytes} = {@code indexSize × indexCount}.
     */
    @Override
    public StoreStatus status() {
        long max = maxBytes();
        String active = rotation.active();
        try {
            long docs = 0;
            long bytes = 0;
            int n = 0;
            String activeHealth = null;
            for (IndexInfo i : client.catIndices(cfg.pattern())) {
                if (!rotation.isStoreIndex(i.name())) {
                    continue;
                }
                n++;
                docs += i.docsCount();
                bytes += i.storeSizeBytes();
                if (i.name().equals(active)) {
                    activeHealth = i.health();
                }
            }
            boolean available = "green".equals(activeHealth) || "yellow".equals(activeHealth);
            String message = available ? n + " indexes, active " + active
                    : activeHealth == null ? "active index " + active + " not found"
                    : "active index " + active + " is " + activeHealth;
            return new StoreStatus("elastic", available, docs, bytes, max, message);
        } catch (ElasticException e) {
            return new StoreStatus("elastic", false, -1, -1, max, e.getMessage());
        }
    }

    private long maxBytes() {
        try {
            return Math.multiplyExact(cfg.indexSizeBytes(), (long) cfg.indexCount());
        } catch (ArithmeticException e) {
            return Long.MAX_VALUE;
        }
    }

    /** Creates the next index and switches the writer to it; serialised with the periodic rotation check. */
    @Override
    public void rotate() {
        rotation.rotate();
    }

    /** Runs the rotation check now (tests). */
    void checkRotation() {
        rotation.check();
    }

    /** The index new Spans go to. */
    String activeIndex() {
        return rotation.active();
    }
}
