package com.jitlogic.zico.store.elastic;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.CborPayload;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class SpanQueriesTest {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final String NO_PAYLOAD = "\"_source\":{\"excludes\":[\"tdata\",\"sdata\"]}";

    static JsonNode json(String s) {
        return JSON.readTree(s);
    }

    /** Re-parsed, so long and int nodes of equal value compare equal. */
    static JsonNode norm(JsonNode n) {
        return JSON.readTree(JSON.writeValueAsString(n));
    }

    static SpanQuery.Builder b() {
        return SpanQuery.builder();
    }

    /** The search body of a default page (limit 50, offset 0) with the given filters. */
    static JsonNode searchBody(String filters) {
        return json("{\"track_total_hits\":false,\"from\":0,\"size\":51,\"sort\":[{\"seq\":{\"order\":\"desc\"}}],"
                + "\"query\":{\"bool\":{\"filter\":[" + filters + "]}}," + NO_PAYLOAD + "}");
    }

    // ---- one body per filter ----

    @Test
    void noFilter() {
        assertThat(norm(SpanQueries.search(b().build()))).isEqualTo(searchBody(""));
    }

    @Test
    void traceIdIsLowercased() {
        assertThat(norm(SpanQueries.search(b().traceId("ABCDEF").build())))
                .isEqualTo(searchBody("{\"term\":{\"traceId\":\"abcdef\"}}"));
    }

    @Test
    void spanIdAsSixteenHexDigits() {
        assertThat(norm(SpanQueries.search(b().spanId(-1L).build())))
                .isEqualTo(searchBody("{\"term\":{\"spanId\":\"ffffffffffffffff\"}}"));
    }

    @Test
    void rootsOnly() {
        assertThat(norm(SpanQueries.search(b().rootsOnly(true).build())))
                .isEqualTo(searchBody("{\"term\":{\"root\":true}}"));
    }

    @Test
    void errorsOnly() {
        assertThat(norm(SpanQueries.search(b().errorsOnly(true).build())))
                .isEqualTo(searchBody("{\"term\":{\"error\":true}}"));
    }

    @Test
    void minDuration() {
        assertThat(norm(SpanQueries.search(b().minDurationNs(500).build())))
                .isEqualTo(searchBody("{\"range\":{\"durationNs\":{\"gte\":500}}}"));
        assertThat(norm(SpanQueries.search(b().minDurationNs(0).build()))).isEqualTo(searchBody(""));
    }

    @Test
    void fromRoundsUpToTheMillisecond() {
        assertThat(norm(SpanQueries.search(b().from(Instant.ofEpochSecond(10, 1)).build())))
                .isEqualTo(searchBody("{\"range\":{\"tstamp\":{\"gte\":10001}}}"));
    }

    @Test
    void toIsExclusive() {
        assertThat(norm(SpanQueries.search(b().to(Instant.ofEpochMilli(2000)).build())))
                .isEqualTo(searchBody("{\"range\":{\"tstamp\":{\"lt\":2000}}}"));
    }

    @Test
    void fromAndTo() {
        assertThat(norm(SpanQueries.search(b().from(Instant.ofEpochMilli(1000)).to(Instant.ofEpochMilli(2000)).build())))
                .isEqualTo(searchBody("{\"range\":{\"tstamp\":{\"gte\":1000,\"lt\":2000}}}"));
    }

    @Test
    void overflowingBounds() {
        assertThat(norm(SpanQueries.search(b().from(Instant.MIN).to(Instant.MAX).build()))).isEqualTo(searchBody(""));
        assertThat(norm(SpanQueries.search(b().from(Instant.MAX).build()))).isEqualTo(searchBody("{\"match_none\":{}}"));
        assertThat(norm(SpanQueries.search(b().to(Instant.MIN).build()))).isEqualTo(searchBody("{\"match_none\":{}}"));
    }

    @Test
    void textIsACaseInsensitiveWildcard() {
        assertThat(norm(SpanQueries.search(b().text("Charge").build()))).isEqualTo(searchBody(
                "{\"wildcard\":{\"fulltext\":{\"value\":\"*Charge*\",\"case_insensitive\":true}}}"));
        assertThat(norm(SpanQueries.search(b().text("").build()))).isEqualTo(searchBody(""));
    }

    @Test
    void textEscapesWildcardCharacters() {
        ObjectNode body = SpanQueries.search(b().text("a*b?c\\d").build());
        assertThat(body.at("/query/bool/filter/0/wildcard/fulltext/value").asString())
                .isEqualTo("*a\\*b\\?c\\\\d*");
    }

    @Test
    void attributesAreTermsOnTheNormalisedKeyInKeyOrder() {
        assertThat(norm(SpanQueries.search(b().attrs(Map.of("Http.URL", "/x", "component", "http")).build())))
                .isEqualTo(searchBody("{\"term\":{\"attrIndex.http_url\":\"/x\\tHttp.URL\"}},"
                        + "{\"term\":{\"attrIndex.component\":\"http\\tcomponent\"}}"));
    }

    @Test
    void attributeOfAKeyAbsentFromASpanDoesNotMatchItsDocument() {
        // a term query only matches a document holding that value under that key
        JsonNode doc = SpanDocs.toDoc(new Span("ab", 1, 0, null, 1, 1, 1, 1, 0, false, "K", "m",
                Map.of("component", "http"), null, null), 1);
        JsonNode term = SpanQueries.search(b().attrs(Map.of("nobody.has", "x")).build())
                .at("/query/bool/filter/0/term");
        String field = term.propertyNames().iterator().next();
        assertThat(field).isEqualTo("attrIndex.nobody_has");
        assertThat(doc.get("attrIndex").has("nobody_has")).isFalse();
    }

    @Test
    void limitAndOffset() {
        JsonNode body = SpanQueries.search(b().limit(10).offset(20).build());
        assertThat(body.get("from").asInt()).isEqualTo(20);
        assertThat(body.get("size").asInt()).isEqualTo(11);
    }

    @Test
    void withPayloadFetchesTheWholeSource() {
        assertThat(SpanQueries.search(b().withPayload(true).build()).has("_source")).isFalse();
    }

    // ---- the 10,000-hit window ----

    @Test
    void windowBounds() {
        assertThat(SpanQueries.outsideWindow(b().offset(9_999).build())).isFalse();
        assertThat(SpanQueries.outsideWindow(b().offset(10_000).build())).isTrue();
        assertThat(SpanQueries.outsideWindow(b().offset(Integer.MAX_VALUE).build())).isTrue();
        assertThat(SpanQueries.search(b().limit(10_000).build()).get("size").asInt()).isEqualTo(10_000);
        assertThat(SpanQueries.search(b().limit(50).offset(9_990).build()).get("size").asInt()).isEqualTo(10);
        assertThat(SpanQueries.search(b().limit(50).offset(9_949).build()).get("size").asInt()).isEqualTo(51);
    }

    // ---- other bodies ----

    @Test
    void getBody() {
        assertThat(norm(SpanQueries.get("ABC", 0x10))).isEqualTo(json("{\"track_total_hits\":false,\"size\":1,"
                + "\"sort\":[{\"seq\":{\"order\":\"desc\"}}],\"query\":{\"bool\":{\"filter\":["
                + "{\"term\":{\"traceId\":\"abc\"}},{\"term\":{\"spanId\":\"0000000000000010\"}}]}}}"));
    }

    @Test
    void spanCountsBody() {
        assertThat(norm(SpanQueries.spanCounts(List.of("AB", "ab", "cd")))).isEqualTo(json("{\"track_total_hits\":false,"
                + "\"size\":0,\"query\":{\"bool\":{\"filter\":[{\"terms\":{\"traceId\":[\"ab\",\"cd\"]}}]}},"
                + "\"aggs\":{\"traces\":{\"terms\":{\"field\":\"traceId\",\"size\":2}}}}"));
    }

    @Test
    void spanCountsKeepTheIdsAsGiven() {
        JsonNode resp = json("{\"aggregations\":{\"traces\":{\"buckets\":[{\"key\":\"ab\",\"doc_count\":3}]}}}");
        assertThat(SpanQueries.spanCountsOf(resp, List.of("AB", "cd"))).isEqualTo(Map.of("AB", 3));
    }

    @Test
    void attrNamesBody() {
        assertThat(norm(SpanQueries.attrNames(77))).isEqualTo(json("{\"track_total_hits\":false,\"size\":0,"
                + "\"aggs\":{\"keys\":{\"terms\":{\"field\":\"attrKeys\",\"size\":77,\"order\":{\"_key\":\"asc\"}}}}}"));
        JsonNode resp = json("{\"aggregations\":{\"keys\":{\"buckets\":[{\"key\":\"b\"},{\"key\":\"a\"}]}}}");
        assertThat(SpanQueries.attrNamesOf(resp)).containsExactly("a", "b");
    }

    @Test
    void attrValuesBody() {
        assertThat(norm(SpanQueries.attrValues("Http.URL", 50, 1000))).isEqualTo(json("{\"track_total_hits\":false,"
                + "\"size\":0,\"aggs\":{\"values\":{\"terms\":{\"field\":\"attrIndex.http_url\",\"size\":50,"
                + "\"order\":{\"_key\":\"asc\"}}}}}"));
        assertThat(SpanQueries.attrValues("k", 5000, 1000).at("/aggs/values/terms/size").asInt()).isEqualTo(1000);
    }

    @Test
    void attrValuesKeepOnlyTheBucketsOfTheKey() {
        JsonNode resp = json("{\"aggregations\":{\"values\":{\"buckets\":["
                + "{\"key\":\"/b\\tHttp.URL\"},{\"key\":\"/a\\thttp_url\"},{\"key\":\"/a\\tHttp.URL\"}]}}}");
        assertThat(SpanQueries.attrValuesOf(resp, "Http.URL", 10)).containsExactly("/a", "/b");
        assertThat(SpanQueries.attrValuesOf(resp, "Http.URL", 1)).containsExactly("/a");
    }

    // ---- page ----

    @Test
    void pageOfCannedHits() {
        Span s1 = new Span("ab", 1, 0, null, 1, 1, 1, 1, 0, false, "K", "m", Map.of(), null,
                new CborPayload(new byte[] {1}, new byte[] {2}));
        Span s2 = new Span("ab", 2, 1, null, 1, 1, 1, 1, 0, false, "K", "m", Map.of(), null, null);
        ObjectNode resp = JSON.createObjectNode();
        ArrayNode hits = resp.putObject("hits").putArray("hits");
        hits.addObject().set("_source", SpanDocs.toDoc(s1, 2));
        hits.addObject().set("_source", SpanDocs.toDoc(s2, 1));

        SpanPage one = SpanQueries.page(resp, b().limit(1).build());
        assertThat(one.spans()).containsExactly(s1.withPayload(null));
        assertThat(one.more()).isTrue();

        SpanPage both = SpanQueries.page(resp, b().limit(2).withPayload(true).build());
        assertThat(both.spans()).containsExactly(s1, s2);
        assertThat(both.more()).isFalse();
    }
}
