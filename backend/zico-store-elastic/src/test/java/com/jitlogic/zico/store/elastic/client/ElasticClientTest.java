package com.jitlogic.zico.store.elastic.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Base64;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

class ElasticClientTest {

    static final URI URL = URI.create("http://localhost:9200");
    static final Duration T = Duration.ofSeconds(5);

    @Nested
    class Config {

        @Test
        void acceptsBasicOnly() {
            var c = new ElasticConfig(URL, "u", "p", null, null, false, T, T);
            assertThat(c.username()).isEqualTo("u");
        }

        @Test
        void rejectsApiKeyWithUsername() {
            assertThatThrownBy(() -> new ElasticConfig(URL, "u", null, "k", null, false, T, T))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void rejectsApiKeyWithPassword() {
            assertThatThrownBy(() -> new ElasticConfig(URL, null, "p", "k", null, false, T, T))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void rejectsSslContextWithInsecure() throws Exception {
            var ctx = SSLContext.getDefault();
            assertThatThrownBy(() -> new ElasticConfig(URL, null, null, null, ctx, true, T, T))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void rejectsMissingUrlAndTimeouts() {
            assertThatThrownBy(() -> new ElasticConfig(null, null, null, null, null, false, T, T))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> new ElasticConfig(URL, null, null, null, null, false, null, T))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> new ElasticConfig(URL, null, null, null, null, false, T, null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Nested
    class Errors {

        @Test
        void notFoundIs404() {
            assertThat(new ElasticException(404, "index_not_found_exception", "no such index", "GET", "/x", null)
                    .isNotFound()).isTrue();
            assertThat(new ElasticException(400, null, "bad", "GET", "/x", null).isNotFound()).isFalse();
        }

        @Test
        void conflictIs409OrResourceAlreadyExists() {
            assertThat(new ElasticException(409, null, "c", "PUT", "/x", null).isConflict()).isTrue();
            assertThat(new ElasticException(400, "resource_already_exists_exception", "dup", "PUT", "/x", null)
                    .isConflict()).isTrue();
            assertThat(new ElasticException(400, "parse_exception", "bad", "PUT", "/x", null).isConflict()).isFalse();
        }

        @Test
        void messageNamesMethodPathAndStatus() {
            var e = new ElasticException(400, "parse_exception", "bad json", "POST", "/i/_search", null);
            assertThat(e.getMessage()).contains("POST", "/i/_search", "400", "parse_exception", "bad json");
            assertThat(e.status()).isEqualTo(400);
            assertThat(e.errorType()).isEqualTo("parse_exception");
            assertThat(e.reason()).isEqualTo("bad json");
            assertThat(e.method()).isEqualTo("POST");
            assertThat(e.path()).isEqualTo("/i/_search");
        }
    }

    static final JsonMapper JSON = JsonMapper.builder().build();

    static ElasticConfig cfg(URI url, String user, String pass, String apiKey, Duration read) {
        return new ElasticConfig(url, user, pass, apiKey, null, false, T, read);
    }

    static String stackAndMessages(Throwable t) {
        var sb = new StringBuilder();
        for (var c = t; c != null; c = c.getCause()) {
            sb.append(c).append('\n');
        }
        return sb.toString();
    }

    @Nested
    class Transport {

        StubServer stub;

        @BeforeEach
        void start() throws IOException {
            stub = new StubServer();
        }

        @AfterEach
        void stop() {
            stub.close();
        }

        ElasticClient client(String user, String pass, String apiKey) {
            return new ElasticClient(cfg(stub.url(), user, pass, apiKey, T));
        }

        @Test
        void basicAuthHeaderIsSentOnEveryRequest() {
            try (var c = client("elastic", "s3cret", null)) {
                c.info();
                c.info();
            }
            var expected = "Basic " + Base64.getEncoder().encodeToString("elastic:s3cret".getBytes());
            assertThat(stub.requests()).hasSize(2).allSatisfy(r -> assertThat(r.authorization()).isEqualTo(expected));
        }

        @Test
        void apiKeyHeaderIsSentVerbatim() {
            try (var c = client(null, null, "abc123==")) {
                c.info();
            }
            assertThat(stub.last().authorization()).isEqualTo("ApiKey abc123==");
        }

        @Test
        void noAuthorizationHeaderWithoutCredentials() {
            try (var c = client(null, null, null)) {
                c.info();
            }
            assertThat(stub.last().authorization()).isNull();
        }

        @Test
        void infoParsesJsonBody() {
            stub.respond(200, "{\"version\":{\"number\":\"9.6.0\"}}");
            try (var c = client(null, null, null)) {
                var info = c.info();
                assertThat(info.get("version").get("number").asString()).isEqualTo("9.6.0");
            }
            assertThat(stub.last().method()).isEqualTo("GET");
            assertThat(stub.last().pathAndQuery()).isEqualTo("/");
        }

        @Test
        void createAndDeleteIndexUseSpecifiedRequests() throws Exception {
            try (var c = client(null, null, null)) {
                c.createIndex("zico-1", JSON.readTree("{\"settings\":{\"number_of_shards\":1}}"));
                c.deleteIndex("zico-1");
            }
            var create = stub.requests().get(0);
            assertThat(create.method()).isEqualTo("PUT");
            assertThat(create.pathAndQuery()).isEqualTo("/zico-1");
            assertThat(create.contentType()).startsWith("application/json");
            assertThat(JSON.readTree(create.bodyString()).get("settings").get("number_of_shards").asInt())
                    .isEqualTo(1);
            var delete = stub.requests().get(1);
            assertThat(delete.method()).isEqualTo("DELETE");
            assertThat(delete.pathAndQuery()).isEqualTo("/zico-1");
        }

        @Test
        void trailingSlashOfBaseUrlIsIgnored() {
            try (var c = new ElasticClient(cfg(URI.create(stub.url() + "/"), null, null, null, T))) {
                c.deleteIndex("a");
            }
            assertThat(stub.last().pathAndQuery()).isEqualTo("/a");
        }

        @Test
        void indexPatternsKeepWildcardAndComma() {
            stub.respond(200, "{}");
            try (var c = client(null, null, null)) {
                c.refresh("zico-*,other-*");
            }
            assertThat(stub.last().pathAndQuery()).isEqualTo("/zico-*,other-*/_refresh");
        }

        @Test
        void rejectsIllegalIndexNames() {
            try (var c = client(null, null, null)) {
                assertThatThrownBy(() -> c.deleteIndex("a/../_all")).isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> c.deleteIndex("A")).isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> c.deleteIndex("")).isInstanceOf(IllegalArgumentException.class);
            }
            assertThat(stub.requests()).isEmpty();
        }

        @Test
        void jsonErrorBecomesElasticException() {
            stub.respond(
                    404,
                    "{\"error\":{\"type\":\"index_not_found_exception\",\"reason\":\"no such index [x]\"},\"status\":404}");
            try (var c = client(null, null, null)) {
                assertThatThrownBy(() -> c.deleteIndex("x"))
                        .isInstanceOfSatisfying(ElasticException.class, e -> {
                            assertThat(e.status()).isEqualTo(404);
                            assertThat(e.errorType()).isEqualTo("index_not_found_exception");
                            assertThat(e.reason()).isEqualTo("no such index [x]");
                            assertThat(e.method()).isEqualTo("DELETE");
                            assertThat(e.path()).isEqualTo("/x");
                            assertThat(e.isNotFound()).isTrue();
                        });
            }
        }

        @Test
        void nonJsonErrorKeepsTruncatedRawBodyAsReason() {
            stub.respond(502, "<html>" + "x".repeat(2000) + "</html>");
            try (var c = client(null, null, null)) {
                assertThatThrownBy(c::info).isInstanceOfSatisfying(ElasticException.class, e -> {
                    assertThat(e.status()).isEqualTo(502);
                    assertThat(e.errorType()).isNull();
                    assertThat(e.reason()).hasSize(500).startsWith("<html>xxx");
                });
            }
        }

        @Test
        void jsonErrorWithoutErrorObjectKeepsRawBody() {
            stub.respond(401, "{\"message\":\"nope\"}");
            try (var c = client(null, null, null)) {
                assertThatThrownBy(c::info).isInstanceOfSatisfying(ElasticException.class, e -> {
                    assertThat(e.status()).isEqualTo(401);
                    assertThat(e.reason()).contains("nope");
                });
            }
        }

        @Test
        void refusedConnectionIsStatusZero() throws IOException {
            URI dead;
            try (var s = new ServerSocket(0)) {
                dead = URI.create("http://127.0.0.1:" + s.getLocalPort());
            }
            try (var c = new ElasticClient(cfg(dead, null, null, null, T))) {
                assertThatThrownBy(c::info).isInstanceOfSatisfying(ElasticException.class, e -> {
                    assertThat(e.status()).isZero();
                    assertThat(e.getCause()).isInstanceOf(IOException.class);
                    assertThat(e.method()).isEqualTo("GET");
                    assertThat(e.path()).isEqualTo("/");
                });
            }
        }

        @Test
        void readTimeoutFailsFast() {
            stub.respondAfter(3000, 200, "{}");
            long t0 = System.nanoTime();
            try (var c = new ElasticClient(cfg(stub.url(), null, null, null, Duration.ofSeconds(1)))) {
                assertThatThrownBy(c::info).isInstanceOfSatisfying(ElasticException.class, e -> assertThat(e.status())
                        .isZero());
            }
            assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofSeconds(2));
        }
    }

    @Nested
    class Methods {

        StubServer stub;
        ElasticClient client;

        @BeforeEach
        void start() throws IOException {
            stub = new StubServer();
            client = new ElasticClient(cfg(stub.url(), null, null, null, T));
        }

        @AfterEach
        void stop() {
            client.close();
            stub.close();
        }

        @Test
        void bulkSendsNdjsonWithTrailingNewline() throws Exception {
            stub.respond(200, "{\"errors\":false,\"items\":[{\"index\":{\"status\":201}},{\"index\":{\"status\":201}}]}");
            var result = client.bulk(List.of(
                    BulkOp.index("zico-a", JSON.readTree("{\"x\":1,\"s\":\"a\\nb\"}")),
                    BulkOp.index("zico-b", JSON.readTree("{\"y\":[1,2]}"))));
            var r = stub.last();
            assertThat(r.method()).isEqualTo("POST");
            assertThat(r.pathAndQuery()).isEqualTo("/_bulk");
            assertThat(r.contentType()).isEqualTo("application/x-ndjson");
            assertThat(r.bodyString())
                    .isEqualTo("{\"index\":{\"_index\":\"zico-a\"}}\n{\"x\":1,\"s\":\"a\\nb\"}\n"
                            + "{\"index\":{\"_index\":\"zico-b\"}}\n{\"y\":[1,2]}\n");
            assertThat(result.errors()).isFalse();
            assertThat(result.items()).hasSize(2);
        }

        @Test
        void bulkReportsPerItemFailuresInRequestOrder() throws Exception {
            stub.respond(
                    200,
                    "{\"took\":3,\"errors\":true,\"items\":["
                            + "{\"index\":{\"_index\":\"a\",\"status\":201,\"result\":\"created\"}},"
                            + "{\"index\":{\"_index\":\"a\",\"status\":400,\"error\":{\"type\":\"mapper_parsing_exception\","
                            + "\"reason\":\"failed to parse\"}}},"
                            + "{\"index\":{\"_index\":\"a\",\"status\":201}}]}");
            var doc = JSON.readTree("{}");
            var result = client.bulk(List.of(BulkOp.index("a", doc), BulkOp.index("a", doc), BulkOp.index("a", doc)));
            assertThat(result.errors()).isTrue();
            assertThat(result.items())
                    .containsExactly(
                            new BulkResult.BulkItem(201, null, null),
                            new BulkResult.BulkItem(400, "mapper_parsing_exception", "failed to parse"),
                            new BulkResult.BulkItem(201, null, null));
        }

        @Test
        void bulkOfNothingSendsNothing() {
            var result = client.bulk(List.of());
            assertThat(result.errors()).isFalse();
            assertThat(result.items()).isEmpty();
            assertThat(stub.requests()).isEmpty();
        }

        @Test
        void bulkRejectsIllegalIndexName() throws Exception {
            assertThatThrownBy(() -> client.bulk(List.of(BulkOp.index("A b", JSON.readTree("{}")))))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void searchPostsBodyToPattern() throws Exception {
            stub.respond(200, "{\"hits\":{\"total\":{\"value\":7}}}");
            var res = client.search("zico-*", JSON.readTree("{\"query\":{\"match_all\":{}},\"size\":0}"));
            var r = stub.last();
            assertThat(r.method()).isEqualTo("POST");
            assertThat(r.pathAndQuery()).isEqualTo("/zico-*/_search");
            assertThat(r.contentType()).startsWith("application/json");
            assertThat(r.bodyString()).isEqualTo("{\"query\":{\"match_all\":{}},\"size\":0}");
            assertThat(res.get("hits").get("total").get("value").asInt()).isEqualTo(7);
        }

        @Test
        void catIndicesAsksForBytesAndParsesRows() {
            stub.respond(
                    200,
                    "[{\"index\":\"zico-1\",\"health\":\"green\",\"status\":\"open\",\"docs.count\":\"3\",\"store.size\":\"4096\"},"
                            + "{\"index\":\"zico-2\",\"health\":\"yellow\",\"status\":\"close\",\"docs.count\":null,\"store.size\":null}]");
            var rows = client.catIndices("zico-*");
            var r = stub.last();
            assertThat(r.method()).isEqualTo("GET");
            assertThat(r.pathAndQuery())
                    .isEqualTo("/_cat/indices/zico-*?format=json&bytes=b&h=index,health,status,docs.count,store.size");
            assertThat(rows)
                    .containsExactly(
                            new IndexInfo("zico-1", "green", "open", 3, 4096),
                            new IndexInfo("zico-2", "yellow", "close", 0, 0));
        }

        @Test
        void catIndicesWithoutMatchIsEmptyListForEmptyArrayAnd404() {
            stub.respond(200, "[]");
            assertThat(client.catIndices("nomatch-*")).isEmpty();
            stub.respond(404, "{\"error\":{\"type\":\"index_not_found_exception\",\"reason\":\"no such index\"},\"status\":404}");
            assertThat(client.catIndices("nomatch")).isEmpty();
        }

        @Test
        void catIndicesOtherErrorsPropagate() {
            stub.respond(500, "{\"error\":{\"type\":\"boom\",\"reason\":\"x\"}}");
            assertThatThrownBy(() -> client.catIndices("a")).isInstanceOf(ElasticException.class);
        }

        @Test
        void statsReadsAllSection() {
            stub.respond(
                    200,
                    "{\"_all\":{\"primaries\":{\"docs\":{\"count\":3,\"deleted\":0},\"store\":{\"size_in_bytes\":1000}},"
                            + "\"total\":{\"docs\":{\"count\":6},\"store\":{\"size_in_bytes\":2000}}}}");
            var st = client.stats("zico-1");
            var r = stub.last();
            assertThat(r.method()).isEqualTo("GET");
            assertThat(r.pathAndQuery()).isEqualTo("/zico-1/_stats/docs,store");
            assertThat(st).isEqualTo(new IndexStats(3, 1000, 2000));
        }

        @Test
        void forceMergeIsAsynchronous() {
            client.forceMerge("zico-1", 1);
            var r = stub.last();
            assertThat(r.method()).isEqualTo("POST");
            assertThat(r.pathAndQuery())
                    .isEqualTo("/zico-1/_forcemerge?max_num_segments=1&wait_for_completion=false");
        }

        @Test
        void refreshPostsToPattern() {
            client.refresh("zico-1");
            assertThat(stub.last().method()).isEqualTo("POST");
            assertThat(stub.last().pathAndQuery()).isEqualTo("/zico-1/_refresh");
        }
    }

    @Nested
    class CredentialHygiene {

        ListAppender<ILoggingEvent> appender;
        Logger logger;
        Level oldLevel;

        @BeforeEach
        void attach() {
            logger = (Logger) LoggerFactory.getLogger(ElasticClient.class.getPackageName());
            oldLevel = logger.getLevel();
            logger.setLevel(Level.DEBUG);
            appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
        }

        @AfterEach
        void detach() {
            logger.detachAppender(appender);
            logger.setLevel(oldLevel);
        }

        @Test
        void debugLineNamesMethodPathStatusAndDuration() throws IOException {
            try (var stub = new StubServer().respond(200, "{}");
                    var c = new ElasticClient(cfg(stub.url(), null, null, null, T))) {
                c.info();
            }
            // fails loudly instead of passing vacuously when logging is not routed to Logback
            assertThat(appender.list)
                    .anySatisfy(ev -> assertThat(ev.getFormattedMessage()).matches("GET / -> 200 \\(\\d+ ms\\)"));
        }

        @Test
        void failingRequestsLeakNeitherPasswordNorApiKeyNorHeader() throws IOException {
            var password = "pa55w0rd-SECRET";
            var apiKey = "KEY-SECRET-abcdef==";
            var basicHeader = "Basic " + Base64.getEncoder().encodeToString(("elastic:" + password).getBytes());
            var basicB64 = basicHeader.substring("Basic ".length());
            try (var stub = new StubServer().respond(500, "{\"error\":{\"type\":\"boom\",\"reason\":\"bad\"}}")) {
                for (var c : new ElasticClient[] {
                    new ElasticClient(cfg(stub.url(), "elastic", password, null, T)),
                    new ElasticClient(cfg(stub.url(), null, null, apiKey, T))
                }) {
                    try (c) {
                        var e = org.junit.jupiter.api.Assertions.assertThrows(ElasticException.class, c::info);
                        var all = stackAndMessages(e);
                        assertThat(all).doesNotContain(password, apiKey, basicHeader, basicB64, "Authorization");
                    }
                }
            }
            URI dead;
            try (var s = new ServerSocket(0)) {
                dead = URI.create("http://127.0.0.1:" + s.getLocalPort());
            }
            try (var c = new ElasticClient(cfg(dead, "elastic", password, null, T))) {
                var e = org.junit.jupiter.api.Assertions.assertThrows(ElasticException.class, c::info);
                assertThat(stackAndMessages(e)).doesNotContain(password, basicHeader, basicB64, "Authorization");
            }
            assertThat(appender.list).isNotEmpty().allSatisfy(ev -> {
                var text = ev.getFormattedMessage() + ev.getThrowableProxy();
                assertThat(text).doesNotContain(password, apiKey, basicHeader, basicB64, "Authorization");
            });
        }
    }
}
