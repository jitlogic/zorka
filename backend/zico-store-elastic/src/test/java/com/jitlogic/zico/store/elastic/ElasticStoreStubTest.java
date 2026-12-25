package com.jitlogic.zico.store.elastic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.store.elastic.client.ElasticClient;
import com.jitlogic.zico.store.elastic.client.ElasticConfig;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The Store over a JDK {@link HttpServer} standing in for Elasticsearch: version check, writer, retries, drops. */
class ElasticStoreStubTest {

    static final String ES9 = "{\"version\":{\"number\":\"9.6.0\",\"build_flavor\":\"default\"}}";
    static final List<Duration> FAST_BACKOFF = List.of(Duration.ofMillis(1), Duration.ofMillis(2),
            Duration.ofMillis(4));

    /** Answers {@code POST /_bulk}: given the request's doc count and its 0-based arrival, gives status and body. */
    interface BulkAnswer {
        Reply answer(int docs, int call) throws Exception;
    }

    record Reply(int status, String body) {
    }

    HttpServer server;
    volatile String info = ES9;
    volatile BulkAnswer bulk = (docs, call) -> created(docs);
    final List<Integer> bulkDocs = new CopyOnWriteArrayList<>();
    final List<String> requests = new CopyOnWriteArrayList<>();
    ElasticClient client;
    ElasticStore store;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "es-stub");
            t.setDaemon(true);
            return t;
        }));
        server.createContext("/", this::handle);
        server.start();
        client = new ElasticClient(new ElasticConfig(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), null, null, null, null, false,
                Duration.ofSeconds(2), Duration.ofSeconds(30)));
    }

    @AfterEach
    void stop() {
        if (store != null) {
            store.close();
        }
        client.close();
        server.stop(0);
    }

    private void handle(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();
        byte[] body = ex.getRequestBody().readAllBytes();
        requests.add(method + " " + path);
        Reply r;
        try {
            if (method.equals("GET") && path.equals("/")) {
                r = new Reply(200, info);
            } else if (path.startsWith("/_cat/indices")) {
                r = new Reply(200, "[]");
            } else if (method.equals("PUT")) {
                r = new Reply(200, "{\"acknowledged\":true}");
            } else if (path.equals("/_bulk")) {
                int docs = (int) new String(body, StandardCharsets.UTF_8).lines().count() / 2;
                int call = bulkDocs.size();
                bulkDocs.add(docs);
                r = bulk.answer(docs, call);
            } else if (path.endsWith("/_search")) {
                r = new Reply(200, "{\"hits\":{\"hits\":[]}}");
            } else {
                r = new Reply(200, "{}");
            }
        } catch (Exception e) {
            r = new Reply(500, "{}");
        }
        byte[] out = r.body().getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(r.status(), out.length);
        ex.getResponseBody().write(out);
        ex.close();
    }

    static Reply created(int docs) {
        return items(docs, i -> "{\"index\":{\"status\":201}}");
    }

    static Reply items(int docs, java.util.function.IntFunction<String> item) {
        StringBuilder sb = new StringBuilder();
        boolean errors = false;
        for (int i = 0; i < docs; i++) {
            String it = item.apply(i);
            errors |= it.contains("\"error\"");
            sb.append(i > 0 ? "," : "").append(it);
        }
        return new Reply(200, "{\"errors\":" + errors + ",\"items\":[" + sb + "]}");
    }

    ElasticStore store(int queueSize, int batchSize, Duration flushInterval) {
        store = new ElasticStore(client, new ElasticStoreConfig("zico", 1, 0, 1L << 30, 16, batchSize, flushInterval,
                queueSize, 1000, Duration.ofHours(1)), FAST_BACKOFF);
        return store;
    }

    static Span span(int i) {
        return new Span("ab", i + 1, 0, null, 1000 + i, 1, 1, 1, 0, false, "K", "m", Map.of(), null, null);
    }

    // ---- start-up ----

    @Test
    void startCreatesTheFirstIndexOfAnEmptyCluster() {
        store(10, 10, Duration.ofSeconds(1)).start();
        assertThat(requests).contains("PUT /zico-spans-000001");
    }

    @Test
    void elasticsearch7FailsStartUp() {
        info = "{\"version\":{\"number\":\"7.17.9\"}}";
        assertThatThrownBy(() -> store(10, 10, Duration.ofSeconds(1)).start())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("7.17.9").hasMessageContaining("8.x or 9.x");
    }

    @Test
    void openSearchFailsStartUp() {
        info = "{\"version\":{\"distribution\":\"opensearch\",\"number\":\"2.11.0\"}}";
        assertThatThrownBy(() -> store(10, 10, Duration.ofSeconds(1)).start())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OpenSearch is not supported");
    }

    @Test
    void unreachableElasticsearchFailsStartUp() {
        server.stop(0);
        assertThatThrownBy(() -> store(10, 10, Duration.ofSeconds(1)).start())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Elasticsearch");
    }

    // ---- writing ----

    @Test
    void addNeverBlocksWhenBulkDoesNotAnswer() throws Exception {
        CountDownLatch arrived = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        bulk = (docs, call) -> {
            arrived.countDown();
            release.await(30, TimeUnit.SECONDS);
            return created(docs);
        };
        ElasticStore s = store(10, 10, Duration.ofMillis(10));
        s.start();
        try {
            // deadlines over many calls, not per call: a GC or scheduling pause cannot reach them. 5 s catches an add()
            // that waits for the silent endpoint (30 s), 1 s one that waits about 11 ms or more on the full queue
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                for (int i = 0; i < 10; i++) {
                    s.add(span(i));
                }
                arrived.await();
                assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
                    for (int i = 10; i < 110; i++) {
                        s.add(span(i));
                    }
                });
            });
            assertThat(bulkDocs).hasSize(1);
            assertThat(s.droppedSpans()).isGreaterThanOrEqualTo(90);
        } finally {
            release.countDown();
        }
    }

    @Test
    void wholeRequestFailureIsRetried() {
        bulk = (docs, call) -> call == 0 ? new Reply(503, "{\"error\":\"unavailable\"}") : created(docs);
        ElasticStore s = store(10, 10, Duration.ofMillis(10));
        s.start();
        for (int i = 0; i < 3; i++) {
            s.add(span(i));
        }
        s.flush();

        assertThat(bulkDocs).containsExactly(3, 3);
        assertThat(s.droppedSpans()).isZero();
    }

    @Test
    void batchIsDroppedAfterThreeRetries() {
        bulk = (docs, call) -> new Reply(503, "{}");
        ElasticStore s = store(10, 10, Duration.ofMillis(10));
        s.start();
        s.add(span(0));
        s.add(span(1));
        s.flush();

        assertThat(bulkDocs).containsExactly(2, 2, 2, 2);
        assertThat(s.droppedSpans()).isEqualTo(2);
    }

    @Test
    void clientErrorDropsTheBatchAtOnce() {
        bulk = (docs, call) -> new Reply(400, "{\"error\":{\"type\":\"parse_exception\",\"reason\":\"bad\"}}");
        ElasticStore s = store(10, 10, Duration.ofMillis(10));
        s.start();
        s.add(span(0));
        s.flush();

        assertThat(bulkDocs).containsExactly(1);
        assertThat(s.droppedSpans()).isEqualTo(1);
    }

    @Test
    void rejectedItemIsResentAndFailedItemDropped() {
        AtomicInteger calls = new AtomicInteger();
        bulk = (docs, call) -> {
            calls.incrementAndGet();
            if (call > 0) {
                return created(docs);
            }
            return items(docs, i -> i == 0
                    ? "{\"index\":{\"status\":429,\"error\":{\"type\":\"es_rejected_execution_exception\"}}}"
                    : "{\"index\":{\"status\":400,\"error\":{\"type\":\"document_parsing_exception\"}}}");
        };
        ElasticStore s = store(10, 10, Duration.ofMillis(10));
        s.start();
        s.add(span(0));
        s.add(span(1));
        s.flush();

        assertThat(bulkDocs).containsExactly(2, 1);
        assertThat(s.droppedSpans()).isEqualTo(1);
    }

    @Test
    void batchIsSentWhenFull() {
        ElasticStore s = store(100, 5, Duration.ofSeconds(30));
        s.start();
        for (int i = 0; i < 12; i++) {
            s.add(span(i));
        }
        s.flush();

        assertThat(bulkDocs).containsExactly(5, 5, 2);
    }

    @Test
    void flushRefreshesTheStoreIndexes() {
        ElasticStore s = store(10, 10, Duration.ofSeconds(30));
        s.start();
        s.add(span(0));
        s.flush();

        assertThat(requests).contains("POST /zico-spans-*/_refresh");
    }

    @Test
    void addAfterCloseIsDropped() {
        ElasticStore s = store(10, 10, Duration.ofSeconds(30));
        s.start();
        s.add(span(0));
        s.close();
        s.add(span(1));

        assertThat(bulkDocs).containsExactly(1);
        assertThat(s.droppedSpans()).isEqualTo(1);
    }

    @Test
    void searchBeyondTheWindowMakesNoRequest() {
        ElasticStore s = store(10, 10, Duration.ofSeconds(30));
        s.start();
        int before = requests.size();

        assertThat(s.search(com.jitlogic.zico.collector.SpanQuery.builder().offset(10_000).build()).spans())
                .isEmpty();
        assertThat(s.spanCounts(List.of())).isEmpty();
        assertThat(requests).hasSize(before);
    }
}
