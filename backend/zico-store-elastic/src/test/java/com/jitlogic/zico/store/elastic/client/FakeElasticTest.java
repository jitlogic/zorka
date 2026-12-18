package com.jitlogic.zico.store.elastic.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.assertj.core.api.AbstractThrowableAssert;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What the fake itself does: unsupported requests, error shapes, and the finer points of its search semantics. */
class FakeElasticTest {

    static final JsonMapper JSON = JsonMapper.builder().build();

    final FakeElastic fake = new FakeElastic();

    /** Set by tests that send unsupported requests on purpose and check that they were recorded. */
    boolean unsupportedExpected;

    /** Every other test must have left the fake's unsupported-request record empty. */
    @AfterEach
    void noUnexpectedUnsupportedRequests() {
        if (!unsupportedExpected) {
            fake.assertNoUnsupportedRequests();
        }
    }

    /** Asserts that the fake recorded unsupported requests, and exempts the test from the after-each check. */
    AbstractThrowableAssert<?, ? extends Throwable> assertUnsupportedRecorded() {
        unsupportedExpected = true;
        return assertThatThrownBy(fake::assertNoUnsupportedRequests).isInstanceOf(AssertionError.class);
    }

    /** An Elasticsearch answer: status and parsed body. */
    record Answer(int status, JsonNode body) {}

    /** Sends a request straight to the fake's request factory, bypassing {@link ElasticClient}. */
    Answer send(HttpMethod method, String pathAndQuery, String contentType, String body) throws IOException {
        var req = fake.createRequest(URI.create(FakeElastic.URL + pathAndQuery), method);
        req.getHeaders().set("Accept", MediaType.APPLICATION_JSON_VALUE);
        if (contentType != null) {
            req.getHeaders().set("Content-Type", contentType);
        }
        if (body != null) {
            req.getBody().write(body.getBytes(StandardCharsets.UTF_8));
        }
        try (var resp = req.execute()) {
            return new Answer(resp.getStatusCode().value(), JSON.readTree(resp.getBody().readAllBytes()));
        }
    }

    Answer get(String pathAndQuery) throws IOException {
        return send(HttpMethod.GET, pathAndQuery, null, null);
    }

    Answer post(String pathAndQuery, String json) throws IOException {
        return send(HttpMethod.POST, pathAndQuery, json != null ? "application/json" : null, json);
    }

    Answer put(String pathAndQuery, String json) throws IOException {
        return send(HttpMethod.PUT, pathAndQuery, "application/json", json);
    }

    static String type(Answer a) {
        return a.body().path("error").path("type").asString();
    }

    // ---- unsupported requests ----

    @Test
    void anUnsupportedRequestAnswers400AndMakesTheAssertionThrow() throws Exception {
        Answer a = get("/_cluster/health");

        assertThat(a.status()).isEqualTo(400);
        assertThat(type(a)).isEqualTo("fake_elastic_unsupported");
        assertThat(a.body().path("error").path("reason").asString()).startsWith("GET /_cluster/health: ");
        assertThat(a.body().path("status").asInt()).isEqualTo(400);
        assertUnsupportedRecorded()
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("GET /_cluster/health");
    }

    @Test
    void aSupportedRequestLeavesTheAssertionQuiet() throws Exception {
        assertThat(get("/").status()).isEqualTo(200);

        fake.assertNoUnsupportedRequests();
    }

    @Test
    void anUnexpectedHeaderIsUnsupported() throws Exception {
        var req = fake.createRequest(URI.create(FakeElastic.URL + "/"), HttpMethod.GET);
        req.getHeaders().set("Accept", "application/json");
        req.getHeaders().set("Authorization", "Basic eDp5");
        try (var resp = req.execute()) {
            assertThat(resp.getStatusCode().value()).isEqualTo(400);
        }

        assertUnsupportedRecorded().hasMessageContaining("Authorization");
    }

    @Test
    void requestsAreRecordedInOrderWithTheirQuery() throws Exception {
        get("/");
        get("/_cluster/health?pretty");

        assertThat(fake.requests()).containsExactly("GET /", "GET /_cluster/health?pretty");
        assertUnsupportedRecorded().hasMessageContaining("GET /_cluster/health?pretty");
    }

    // ---- index administration ----

    static final String MAPPING = "{\"settings\":{\"number_of_shards\":1,\"number_of_replicas\":0},"
            + "\"mappings\":{\"dynamic\":\"strict\",\"_source\":{\"excludes\":[\"big\"]},\"properties\":{"
            + "\"svc\":{\"type\":\"keyword\",\"ignore_above\":4},\"n\":{\"type\":\"long\"},"
            + "\"ts\":{\"type\":\"date\",\"format\":\"epoch_millis\"},\"ok\":{\"type\":\"boolean\"},"
            + "\"o\":{\"type\":\"object\",\"enabled\":false},\"fl\":{\"type\":\"flattened\",\"ignore_above\":3},"
            + "\"txt\":{\"type\":\"wildcard\"},\"big\":{\"type\":\"binary\"}}}}";

    @Test
    void createIndexAnswersAcknowledged() throws Exception {
        Answer a = put("/ix", MAPPING);

        assertThat(a.status()).isEqualTo(200);
        assertThat(a.body().path("acknowledged").asBoolean()).isTrue();
        assertThat(a.body().path("shards_acknowledged").asBoolean()).isTrue();
        assertThat(a.body().path("index").asString()).isEqualTo("ix");
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void createIndexTwiceIsAnElasticsearchErrorNotAnUnsupportedRequest() throws Exception {
        put("/ix", "{}");
        Answer a = put("/ix", "{}");

        assertThat(a.status()).isEqualTo(400);
        assertThat(type(a)).isEqualTo("resource_already_exists_exception");
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void deleteAnswersAcknowledgedAndUnknownIsNotFound() throws Exception {
        put("/ix", "{}");

        assertThat(send(HttpMethod.DELETE, "/ix", null, null).body().path("acknowledged").asBoolean()).isTrue();
        Answer again = send(HttpMethod.DELETE, "/ix", null, null);
        assertThat(again.status()).isEqualTo(404);
        assertThat(type(again)).isEqualTo("index_not_found_exception");
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void indexExpressionsWithCommaSignOrWildcardWhereANameIsNeededAreUnsupported() throws Exception {
        assertThat(put("/a,b", "{}").status()).isEqualTo(400);
        assertThat(put("/a*", "{}").status()).isEqualTo(400);
        assertThat(send(HttpMethod.DELETE, "/a*", null, null).status()).isEqualTo(400);
        assertThat(get("/_cat/indices/a,b?format=json&bytes=b&h=index,health,status,docs.count,store.size")
                .status()).isEqualTo(400);
        assertThat(post("/-a/_refresh", null).status()).isEqualTo(400);

        assertUnsupportedRecorded()
                .hasMessageContaining("PUT /a,b")
                .hasMessageContaining("PUT /a*")
                .hasMessageContaining("DELETE /a*")
                .hasMessageContaining("/_cat/indices/a,b")
                .hasMessageContaining("POST /-a/_refresh");
    }

    @Test
    void unknownMappingTypeAndParametersAreUnsupported() throws Exception {
        for (String[] c : new String[][] {
            {"/i1", "{\"mappings\":{\"properties\":{\"f\":{\"type\":\"text\"}}}}"},
            {"/i2", "{\"mappings\":{\"properties\":{\"f\":{\"type\":\"keyword\",\"index\":false}}}}"},
            {"/i3", "{\"aliases\":{}}"},
            {"/i4", "{\"mappings\":{\"dynamic\":\"false\"}}"}
        }) {
            Answer a = put(c[0], c[1]);

            assertThat(a.status()).as(c[0]).isEqualTo(400);
            assertThat(type(a)).as(c[0]).isEqualTo("fake_elastic_unsupported");
        }
        assertUnsupportedRecorded()
                .hasMessageContaining("PUT /i1")
                .hasMessageContaining("PUT /i2")
                .hasMessageContaining("PUT /i3")
                .hasMessageContaining("PUT /i4");

        // a rejected body creates nothing
        assertThat(put("/i1", "{}").status()).isEqualTo(200);
    }

    @Test
    void catIndicesListsRowsByNameWithHealthFromReplicas() throws Exception {
        put("/b", "{\"settings\":{\"number_of_replicas\":0}}");
        put("/a", "{}");
        put("/c", "{}");

        Answer a = get("/_cat/indices/*?format=json&bytes=b&h=index,health,status,docs.count,store.size");

        assertThat(a.body()).hasSize(3);
        assertThat(a.body().get(0).path("index").asString()).isEqualTo("a");
        assertThat(a.body().get(0).path("health").asString()).isEqualTo("yellow");
        assertThat(a.body().get(1).path("index").asString()).isEqualTo("b");
        assertThat(a.body().get(1).path("health").asString()).isEqualTo("green");
        assertThat(a.body().get(1).path("status").asString()).isEqualTo("open");
        assertThat(a.body().get(1).path("docs.count").asString()).isEqualTo("0");
        assertThat(a.body().get(1).path("store.size").asString()).isEqualTo("0");
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void catIndicesNeedsExactlyTheQueryTheClientSends() throws Exception {
        assertThat(get("/_cat/indices/x?format=json").status()).isEqualTo(400);

        assertUnsupportedRecorded().hasMessageContaining("query");
    }

    @Test
    void statsForcemergeAndRefreshAnswerTheirShapes() throws Exception {
        put("/ix", "{\"settings\":{\"number_of_shards\":2}}");

        Answer stats = get("/ix/_stats/docs,store");
        assertThat(stats.body().at("/_all/primaries/docs/count").asLong()).isZero();
        assertThat(stats.body().at("/_all/total/store/size_in_bytes").asLong()).isZero();
        Answer merge = post("/ix/_forcemerge?max_num_segments=1&wait_for_completion=false", null);
        assertThat(merge.body().path("task").asString()).startsWith("fake:");
        Answer refresh = post("/i*/_refresh", null);
        assertThat(refresh.body().at("/_shards/total").asInt()).isEqualTo(2);
        assertThat(refresh.body().at("/_shards/failed").asInt()).isZero();
        assertThat(post("/nope/_refresh", null).status()).isEqualTo(404);
        assertThat(post("/nomatch*/_refresh", null).status()).isEqualTo(200);
        assertThat(get("/nope/_stats/docs,store").status()).isEqualTo(404);
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void statsAndForcemergeTakeOnlyAConcreteIndexName() throws Exception {
        put("/ix", "{}");

        Answer stats = get("/i*/_stats/docs,store");
        Answer merge = post("/i*/_forcemerge?max_num_segments=1&wait_for_completion=false", null);

        assertThat(stats.status()).isEqualTo(400);
        assertThat(type(stats)).isEqualTo("fake_elastic_unsupported");
        assertThat(merge.status()).isEqualTo(400);
        assertThat(type(merge)).isEqualTo("fake_elastic_unsupported");
        assertUnsupportedRecorded()
                .hasMessageContaining("GET /i*/_stats/docs,store")
                .hasMessageContaining("POST /i*/_forcemerge");
    }

    @Test
    void anUnknownQueryOnForcemergeIsUnsupported() throws Exception {
        put("/ix", "{}");
        assertThat(post("/ix/_forcemerge", null).status()).isEqualTo(400);
        assertThat(post("/ix/_forcemerge?max_num_segments=1", null).status()).isEqualTo(400);
        assertThat(post("/ix/_refresh?pretty", null).status()).isEqualTo(400);

        assertUnsupportedRecorded();
    }

    // ---- bulk ----

    Answer bulk(String... lines) throws IOException {
        return send(HttpMethod.POST, "/_bulk", "application/x-ndjson", String.join("\n", lines) + "\n");
    }

    static String action(String index) {
        return "{\"index\":{\"_index\":\"" + index + "\"}}";
    }

    @Test
    void bulkAnswersPerItemWithGeneratedIdsAndCountsDocsAndBytes() throws Exception {
        put("/ix", MAPPING);
        String d1 = "{\"svc\":\"a\",\"n\":1}";
        String d2 = "{\"svc\":\"b\",\"n\":\"2\",\"ok\":\"true\",\"ts\":1700000000000}";

        Answer a = bulk(action("ix"), d1, action("ix"), d2);

        assertThat(a.status()).isEqualTo(200);
        assertThat(a.body().path("errors").asBoolean()).isFalse();
        assertThat(a.body().path("items")).hasSize(2);
        JsonNode i0 = a.body().at("/items/0/index");
        assertThat(i0.path("_index").asString()).isEqualTo("ix");
        assertThat(i0.path("status").asInt()).isEqualTo(201);
        assertThat(i0.path("result").asString()).isEqualTo("created");
        assertThat(i0.path("_id").asString()).isNotEmpty().isNotEqualTo(a.body().at("/items/1/index/_id").asString());
        Answer cat = get("/_cat/indices/ix?format=json&bytes=b&h=index,health,status,docs.count,store.size");
        assertThat(cat.body().get(0).path("docs.count").asString()).isEqualTo("2");
        assertThat(cat.body().get(0).path("store.size").asString())
                .isEqualTo(Integer.toString(d1.length() + d2.length()));
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void storeSizeCountsUtf8BytesOfTheSourceLines() throws Exception {
        put("/ix", "{}");
        String doc = "{\"x\":\"zażółć\"}";

        bulk(action("ix"), doc);

        assertThat(get("/ix/_stats/docs,store").body().at("/_all/total/store/size_in_bytes").asLong())
                .isEqualTo(doc.getBytes(StandardCharsets.UTF_8).length)
                .isGreaterThan(doc.length());
    }

    @Test
    void bulkItemToAMissingIndexIsNotFoundAndDoesNotCreateIt() throws Exception {
        Answer a = bulk(action("nope"), "{\"n\":1}");

        assertThat(a.status()).isEqualTo(200);
        assertThat(a.body().path("errors").asBoolean()).isTrue();
        assertThat(a.body().at("/items/0/index/status").asInt()).isEqualTo(404);
        assertThat(a.body().at("/items/0/index/error/type").asString()).isEqualTo("index_not_found_exception");
        assertThat(get("/_cat/indices/*?format=json&bytes=b&h=index,health,status,docs.count,store.size").body())
                .isEmpty();
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void anUnmappedFieldUnderStrictDynamicIsRejectedPerItem() throws Exception {
        put("/ix", MAPPING);
        put("/lax", "{\"mappings\":{\"properties\":{\"n\":{\"type\":\"long\"}}}}");

        Answer a = bulk(action("ix"), "{\"zzz\":1}", action("lax"), "{\"zzz\":1,\"n\":null}",
                action("ix"), "{\"n\":1}");

        assertThat(a.body().at("/items/0/index/status").asInt()).isEqualTo(400);
        assertThat(a.body().at("/items/0/index/error/type").asString()).isEqualTo("strict_dynamic_mapping_exception");
        assertThat(a.body().at("/items/1/index/status").asInt()).isEqualTo(201);
        assertThat(a.body().at("/items/2/index/status").asInt()).isEqualTo(201);
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void valuesOfTheWrongTypeAreRejectedPerItem() throws Exception {
        put("/ix", MAPPING);

        for (String bad : new String[] {"{\"n\":\"x\"}", "{\"n\":1.5}", "{\"n\":[1]}", "{\"ts\":\"yesterday\"}",
                "{\"ok\":\"yes\"}", "{\"ok\":1}", "{\"svc\":{\"a\":1}}", "{\"svc\":[[1]]}", "{\"fl\":\"x\"}",
                "{\"txt\":{}}", "{\"big\":{}}"}) {
            Answer a = bulk(action("ix"), bad);
            assertThat(a.body().at("/items/0/index/status").asInt()).as(bad).isEqualTo(400);
            assertThat(a.body().at("/items/0/index/error/type").asString()).as(bad)
                    .isEqualTo("document_parsing_exception");
        }
        for (String good : new String[] {"{\"n\":\"12\"}", "{\"ts\":\"1700\"}", "{\"ok\":true}", "{\"svc\":[\"a\",1]}",
                "{\"fl\":{\"k\":\"v\"}}", "{\"o\":{\"any\":[1,{\"x\":2}]}}", "{\"big\":\"AAEC\"}"}) {
            assertThat(bulk(action("ix"), good).body().at("/items/0/index/status").asInt()).as(good).isEqualTo(201);
        }
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void bulkOutsideTheSubsetIsUnsupported() throws Exception {
        put("/ix", "{}");
        assertThat(bulk("{\"create\":{\"_index\":\"ix\"}}", "{}").status()).isEqualTo(400);
        assertThat(bulk("{\"index\":{\"_index\":\"ix\",\"_id\":\"1\"}}", "{}").status()).isEqualTo(400);
        assertThat(bulk("{\"index\":{}}", "{}").status()).isEqualTo(400);
        assertThat(bulk(action("i*"), "{}").status()).isEqualTo(400);
        assertThat(bulk(action("ix")).status()).isEqualTo(400);
        assertThat(send(HttpMethod.POST, "/_bulk", "application/x-ndjson", action("ix") + "\n{}").status())
                .isEqualTo(400);
        assertThat(send(HttpMethod.POST, "/_bulk", "application/json", action("ix") + "\n{}\n").status())
                .isEqualTo(400);
        assertThat(send(HttpMethod.POST, "/_bulk?refresh=true", "application/x-ndjson", action("ix") + "\n{}\n")
                .status()).isEqualTo(400);

        assertUnsupportedRecorded();
        assertThat(get("/ix/_stats/docs,store").body().at("/_all/primaries/docs/count").asLong()).isZero();
    }

    // ---- search ----

    /** An index {@code ix} (strict, replicas 0) holding the documents; each is {@code {"svc":..}} and so on. */
    void index(String... docs) throws IOException {
        put("/ix", MAPPING);
        String[] lines = new String[docs.length * 2];
        for (int i = 0; i < docs.length; i++) {
            lines[2 * i] = action("ix");
            lines[2 * i + 1] = docs[i];
        }
        Answer a = bulk(lines);
        assertThat(a.body().path("errors").asBoolean()).as(a.body().toString()).isFalse();
    }

    Answer search(String indexExpr, String body) throws IOException {
        return post("/" + indexExpr + "/_search", body);
    }

    /** The {@code n} of each hit, in order. */
    static List<Long> ns(Answer a) {
        assertThat(a.status()).as(a.body().toString()).isEqualTo(200);
        List<Long> out = new ArrayList<>();
        for (JsonNode h : a.body().at("/hits/hits")) {
            out.add(h.at("/_source/n").asLong(-1));
        }
        return out;
    }

    static String filter(String clause) {
        return "{\"query\":{\"bool\":{\"filter\":[" + clause + "]}},\"sort\":[{\"n\":\"asc\"}]}";
    }

    @Test
    void searchWithoutQueryMatchesAllAndTotalIsExactUnlessDisabled() throws Exception {
        index("{\"n\":1}", "{\"n\":2}", "{\"n\":3}");

        Answer a = search("ix", "{\"size\":2}");
        assertThat(ns(a)).hasSize(2);
        assertThat(a.body().at("/hits/total/value").asInt()).isEqualTo(3);
        assertThat(a.body().at("/hits/total/relation").asString()).isEqualTo("eq");
        Answer off = search("ix", "{\"track_total_hits\":false,\"size\":0}");
        assertThat(off.body().at("/hits/total").isMissingNode()).isTrue();
        assertThat(off.body().at("/hits/hits")).isEmpty();
        assertThat(search("ix", "{\"query\":{\"match_none\":{}}}").body().at("/hits/total/value").asInt()).isZero();
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void defaultSizeIsTenAndFromSkips() throws Exception {
        String[] docs = new String[12];
        for (int i = 0; i < 12; i++) {
            docs[i] = "{\"n\":" + i + "}";
        }
        index(docs);

        assertThat(ns(search("ix", "{\"sort\":[{\"n\":\"desc\"}]}"))).hasSize(10).startsWith(11L, 10L);
        assertThat(ns(search("ix", "{\"sort\":[{\"n\":{\"order\":\"asc\"}}],\"from\":10}"))).containsExactly(10L, 11L);
        Answer window = search("ix", "{\"from\":9999,\"size\":2}");
        assertThat(window.status()).isEqualTo(400);
        assertThat(type(window)).isEqualTo("fake_elastic_unsupported");
        assertUnsupportedRecorded().hasMessageContaining("POST /ix/_search");
    }

    @Test
    void termTermsRangeAndMatchNoneFilters() throws Exception {
        index("{\"n\":1,\"svc\":\"a\",\"ok\":true,\"ts\":100}", "{\"n\":2,\"svc\":\"b\",\"ok\":false,\"ts\":200}",
                "{\"n\":3,\"svc\":[\"a\",\"c\"],\"ts\":300}", "{\"n\":4}");

        assertThat(ns(search("ix", filter("{\"term\":{\"svc\":\"a\"}}")))).containsExactly(1L, 3L);
        assertThat(ns(search("ix", filter("{\"term\":{\"ok\":true}}")))).containsExactly(1L);
        assertThat(ns(search("ix", filter("{\"terms\":{\"svc\":[\"b\",\"c\"]}}")))).containsExactly(2L, 3L);
        assertThat(ns(search("ix", filter("{\"range\":{\"ts\":{\"gte\":200,\"lt\":300}}}")))).containsExactly(2L);
        assertThat(ns(search("ix", filter("{\"range\":{\"n\":{\"gte\":3}}}")))).containsExactly(3L, 4L);
        assertThat(ns(search("ix", filter("{\"match_none\":{}}")))).isEmpty();
        assertThat(ns(search("ix", filter("{\"term\":{\"svc\":\"a\"}},{\"range\":{\"n\":{\"gte\":2}}}"))))
                .containsExactly(3L);
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void aFieldAbsentFromTheMappingMatchesNothing() throws Exception {
        index("{\"n\":1}");

        assertThat(ns(search("ix", filter("{\"term\":{\"nobody\":\"x\"}}")))).isEmpty();
        assertThat(ns(search("ix", filter("{\"term\":{\"fl.nobody\":\"x\"}}")))).isEmpty();
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void flattenedKeysAreAddressedByDottedName() throws Exception {
        index("{\"n\":1,\"fl\":{\"k\":\"ab\",\"j\":\"x\"}}", "{\"n\":2,\"fl\":{\"k\":[\"cd\",\"ab\"]}}",
                "{\"n\":3,\"fl\":{\"k\":\"toolong\"}}");

        assertThat(ns(search("ix", filter("{\"term\":{\"fl.k\":\"ab\"}}")))).containsExactly(1L, 2L);
        assertThat(ns(search("ix", filter("{\"terms\":{\"fl.k\":[\"cd\"]}}")))).containsExactly(2L);
        assertThat(ns(search("ix", filter("{\"term\":{\"fl.k\":\"toolong\"}}")))).as("ignore_above 3").isEmpty();
        assertThat(ns(search("ix", filter("{\"wildcard\":{\"fl.k\":{\"value\":\"?d\"}}}")))).containsExactly(2L);
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void ignoreAboveLeavesLongValuesOutOfQueriesAndBuckets() throws Exception {
        index("{\"n\":1,\"svc\":\"abcd\"}", "{\"n\":2,\"svc\":\"abcde\"}", "{\"n\":3,\"svc\":[\"abcd\",\"abcdefgh\"]}");

        assertThat(ns(search("ix", filter("{\"term\":{\"svc\":\"abcde\"}}")))).isEmpty();
        assertThat(ns(search("ix", filter("{\"term\":{\"svc\":\"abcd\"}}")))).containsExactly(1L, 3L);
        Answer a = search("ix", "{\"size\":0,\"aggs\":{\"s\":{\"terms\":{\"field\":\"svc\"}}}}");
        assertThat(a.body().at("/aggregations/s/buckets")).hasSize(1);
        assertThat(a.body().at("/aggregations/s/buckets/0/doc_count").asInt()).isEqualTo(2);
        // the document itself is stored whole
        assertThat(search("ix", "{\"query\":{\"match_all\":{}},\"sort\":[{\"n\":\"asc\"}]}").body()
                .at("/hits/hits/1/_source/svc").asString()).isEqualTo("abcde");
    }

    String wild(String value, boolean ci) {
        return filter("{\"wildcard\":{\"txt\":{\"value\":" + JSON.writeValueAsString(value)
                + (ci ? ",\"case_insensitive\":true" : "") + "}}}");
    }

    @Test
    void wildcardHasStarQuestionMarkAndBackslashEscapes() throws Exception {
        index("{\"n\":1,\"txt\":[\"Alpha.beta\",\"x*y\"]}", "{\"n\":2,\"txt\":\"a?c\"}", "{\"n\":3,\"txt\":\"abc\"}",
                "{\"n\":4,\"txt\":\"back\\\\slash\"}", "{\"n\":5,\"txt\":\"line\\nbreak\"}");

        assertThat(ns(search("ix", wild("a?c", false)))).containsExactly(2L, 3L);
        assertThat(ns(search("ix", wild("a\\?c", false)))).containsExactly(2L);
        assertThat(ns(search("ix", wild("x\\*y", false)))).containsExactly(1L);
        assertThat(ns(search("ix", wild("*\\\\*", false)))).containsExactly(4L);
        assertThat(ns(search("ix", wild("*", false)))).containsExactly(1L, 2L, 3L, 4L, 5L);
        assertThat(ns(search("ix", wild("a", false)))).as("whole value").isEmpty();
        assertThat(ns(search("ix", wild("*e.b*", false)))).as("case sensitive").isEmpty();
        assertThat(ns(search("ix", wild("*ALPHA.B*", true)))).containsExactly(1L);
        assertThat(ns(search("ix", wild("line*break", false)))).as("star spans a newline").containsExactly(5L);
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void sortPutsMissingValuesLastAndTiesGoByIndexNameThenInsertion() throws Exception {
        put("/b", MAPPING);
        put("/a", MAPPING);
        bulk(action("b"), "{\"n\":1,\"svc\":\"x\"}", action("a"), "{\"n\":1,\"svc\":\"y\"}",
                action("a"), "{\"n\":1,\"svc\":\"z\"}", action("b"), "{\"svc\":\"w\"}");

        Answer asc = search("*", "{\"sort\":[{\"n\":\"asc\"}]}");
        Answer desc = search("*", "{\"sort\":[{\"n\":{\"order\":\"desc\"}}]}");
        Answer none = search("*", "{}");
        Answer text = search("*", "{\"sort\":[{\"svc\":\"desc\"}]}");

        assertThat(svcs(asc)).containsExactly("y", "z", "x", "w");
        assertThat(svcs(desc)).containsExactly("y", "z", "x", "w");
        assertThat(svcs(none)).containsExactly("y", "z", "x", "w");
        assertThat(svcs(text)).containsExactly("z", "y", "x", "w");
        assertThat(asc.body().at("/hits/hits/0/_index").asString()).isEqualTo("a");
    }

    static List<String> svcs(Answer a) {
        List<String> out = new ArrayList<>();
        for (JsonNode h : a.body().at("/hits/hits")) {
            out.add(h.at("/_source/svc").asString());
        }
        return out;
    }

    @Test
    void hitsCarryIndexIdAndSourceWithoutTheExcludes() throws Exception {
        index("{\"n\":1,\"svc\":\"a\",\"big\":\"AAEC\"}");

        JsonNode h = search("ix", "{}").body().at("/hits/hits/0");
        assertThat(h.path("_index").asString()).isEqualTo("ix");
        assertThat(h.path("_id").asString()).isNotEmpty();
        assertThat(h.at("/_source/svc").asString()).isEqualTo("a");
        assertThat(h.at("/_source/big").isMissingNode()).as("excluded by the mapping").isTrue();

        JsonNode h2 = search("ix", "{\"_source\":{\"excludes\":[\"svc\"]}}").body().at("/hits/hits/0/_source");
        assertThat(h2.has("svc")).isFalse();
        assertThat(h2.has("n")).isTrue();
        assertThat(h2.has("big")).isFalse();
    }

    @Test
    void termsAggregationCountsDocumentsOrdersAndSumsTheRest() throws Exception {
        index("{\"n\":1,\"svc\":[\"b\",\"b\"]}", "{\"n\":2,\"svc\":\"b\"}", "{\"n\":3,\"svc\":\"c\"}",
                "{\"n\":4,\"svc\":\"a\"}", "{\"n\":5,\"svc\":\"d\"}", "{\"n\":6}");

        JsonNode byCount = search("ix", "{\"size\":0,\"aggs\":{\"s\":{\"terms\":{\"field\":\"svc\",\"size\":2}}}}")
                .body().at("/aggregations/s");
        assertThat(byCount.at("/buckets/0/key").asString()).isEqualTo("b");
        assertThat(byCount.at("/buckets/0/doc_count").asInt()).as("once per document").isEqualTo(2);
        assertThat(byCount.at("/buckets/1/key").asString()).as("ties by key").isEqualTo("a");
        assertThat(byCount.path("sum_other_doc_count").asInt()).isEqualTo(2);
        assertThat(byCount.path("doc_count_error_upper_bound").asInt()).isZero();

        JsonNode byKey = search("ix", "{\"size\":0,\"aggs\":{\"s\":{\"terms\":{\"field\":\"svc\",\"size\":3,"
                + "\"order\":{\"_key\":\"asc\"}}}}}").body().at("/aggregations/s/buckets");
        assertThat(byKey.get(0).path("key").asString()).isEqualTo("a");
        assertThat(byKey.get(2).path("key").asString()).isEqualTo("c");
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void aggregationsRunOverAllMatchesNotJustThePage() throws Exception {
        index("{\"n\":1,\"svc\":\"a\"}", "{\"n\":2,\"svc\":\"a\"}", "{\"n\":3,\"svc\":\"b\"}");

        Answer a = search("ix", "{\"size\":1,\"query\":{\"bool\":{\"filter\":[{\"range\":{\"n\":{\"lt\":3}}}]}},"
                + "\"aggs\":{\"s\":{\"terms\":{\"field\":\"svc\"}}}}");

        assertThat(a.body().at("/hits/hits")).hasSize(1);
        assertThat(a.body().at("/aggregations/s/buckets")).hasSize(1);
        assertThat(a.body().at("/aggregations/s/buckets/0/doc_count").asInt()).isEqualTo(2);
    }

    @Test
    void searchOverAWildcardMatchingNothingIsEmptyAndOverAMissingNameIs404() throws Exception {
        assertThat(search("nomatch*", "{}").body().at("/hits/total/value").asInt()).isZero();
        assertThat(search("nomatch*", "{\"aggs\":{\"s\":{\"terms\":{\"field\":\"svc\"}}}}").status()).isEqualTo(200);
        Answer a = search("nope", "{}");
        assertThat(a.status()).isEqualTo(404);
        assertThat(type(a)).isEqualTo("index_not_found_exception");
        fake.assertNoUnsupportedRequests();
    }

    @Test
    void searchFeaturesOutsideTheSubsetAreUnsupported() throws Exception {
        index("{\"n\":1,\"svc\":\"a\",\"txt\":\"a\"}");
        String[] bodies = {
            "{\"query\":{\"match\":{\"svc\":\"a\"}}}",
            "{\"query\":{\"bool\":{\"must\":[]}}}",
            "{\"query\":{\"bool\":{\"filter\":[{\"match_all\":{}}]}}}",
            "{\"query\":{\"bool\":{\"filter\":[{\"term\":{\"svc\":\"a\",\"n\":1}}]}}}",
            "{\"query\":{\"bool\":{\"filter\":[{\"term\":{\"n\":1}}]}}}",
            "{\"query\":{\"bool\":{\"filter\":[{\"terms\":{\"txt\":[\"a\"]}}]}}}",
            "{\"query\":{\"bool\":{\"filter\":[{\"range\":{\"svc\":{\"gte\":1}}}]}}}",
            "{\"query\":{\"bool\":{\"filter\":[{\"range\":{\"n\":{\"gt\":1}}}]}}}",
            "{\"query\":{\"bool\":{\"filter\":[{\"wildcard\":{\"n\":{\"value\":\"1\"}}}]}}}",
            "{\"query\":{\"bool\":{\"filter\":[{\"wildcard\":{\"txt\":{\"value\":\"a\",\"boost\":2}}}]}}}",
            "{\"query\":{\"bool\":{\"filter\":[{\"wildcard\":{\"txt\":{\"value\":\"a\\\\\"}}}]}}}",
            "{\"track_total_hits\":true}",
            "{\"highlight\":{}}",
            "{\"sort\":[{\"nobody\":\"asc\"}]}",
            "{\"sort\":[{\"n\":\"sideways\"}]}",
            "{\"sort\":[\"n\"]}",
            "{\"_source\":false}",
            "{\"_source\":{\"excludes\":[\"sv*\"]}}",
            "{\"size\":-1}",
            "{\"from\":9000,\"size\":2000}",
            "{\"aggs\":{\"s\":{\"avg\":{\"field\":\"n\"}}}}",
            "{\"aggs\":{\"s\":{\"terms\":{\"field\":\"nobody\"}}}}",
            "{\"aggs\":{\"s\":{\"terms\":{\"field\":\"n\"}}}}",
            "{\"aggs\":{\"s\":{\"terms\":{\"field\":\"svc\",\"size\":0}}}}",
            "{\"aggs\":{\"s\":{\"terms\":{\"field\":\"svc\",\"order\":{\"_count\":\"desc\"}}}}}",
            "{\"aggs\":{\"s\":{\"terms\":{\"field\":\"svc\"},\"aggs\":{}}}}",
            "[]",
        };
        for (String body : bodies) {
            Answer a = search("ix", body);
            assertThat(a.status()).as(body).isEqualTo(400);
            assertThat(type(a)).as(body).isEqualTo("fake_elastic_unsupported");
        }
        assertThat(get("/ix/_search").status()).isEqualTo(400);
        assertThat(post("/ix/_search?size=1", "{}").status()).isEqualTo(400);
        assertThat(post("/ix,ix2/_search", "{}").status()).isEqualTo(400);
        assertThat(post("/ix/_count", "{}").status()).isEqualTo(400);

        assertUnsupportedRecorded();
    }
}
