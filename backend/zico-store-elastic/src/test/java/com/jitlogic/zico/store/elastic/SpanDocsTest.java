package com.jitlogic.zico.store.elastic;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.CborPayload;
import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.RawDumpReplay;
import com.jitlogic.zico.collector.RecordingStore;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.extract.DecodedPayload;
import com.jitlogic.zico.collector.extract.MethodCall;
import com.jitlogic.zico.testkit.Fixtures;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SpanDocsTest {

    static final JsonMapper JSON = JsonMapper.builder().build();

    static ElasticStoreConfig config() {
        return new ElasticStoreConfig("zico", 2, 1, 1024, 3, 10, Duration.ofSeconds(1), 100, 1000,
                Duration.ofSeconds(30));
    }

    // ---- key normalisation ----

    @Test
    void zicoCljNormalisationCases() {
        assertThat(SpanDocs.normaliseKey("Http.URL")).isEqualTo("http_url");
        assertThat(SpanDocs.normaliseKey("_a/b c")).isEqualTo("a_b_c");
        assertThat(SpanDocs.normaliseKey("x".repeat(300))).hasSize(249);
    }

    @Test
    void everyListedCharacterBecomesAnUnderscore() {
        assertThat(SpanDocs.normaliseKey("a/b*c?d\"e<f>g|h i\nj\tk\rl,m:n")).isEqualTo("a_b_c_d_e_f_g_h_i_j_k_l_m_n");
        assertThat(SpanDocs.normaliseKey(".local.Service")).isEqualTo("local_service");
        assertThat(SpanDocs.normaliseKey("__x")).isEqualTo("_x");
    }

    @Test
    void emptyNormalisedKeyBecomesUnderscore() {
        assertThat(SpanDocs.normaliseKey("")).isEqualTo("_");
        assertThat(SpanDocs.normaliseKey("_")).isEqualTo("_");
        assertThat(SpanDocs.normaliseKey(".")).isEqualTo("_");
    }

    // ---- document ----

    @Test
    void attrIndexHoldsValueTabKeyWithTabsReplacedAndCollisionsAsArrays() {
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("Http.URL", "/a");
        attrs.put("http_url", "/b");
        attrs.put("k\tx", "v\ty");
        JsonNode doc = SpanDocs.toDoc(span(attrs, null, null), 7);

        JsonNode idx = doc.get("attrIndex");
        assertThat(idx.get("http_url").isArray()).isTrue();
        assertThat(idx.get("http_url").get(0).asString()).isEqualTo("/a\tHttp.URL");
        assertThat(idx.get("http_url").get(1).asString()).isEqualTo("/b\thttp_url");
        assertThat(idx.get("k_x").asString()).isEqualTo("v y\tk x");
        assertThat(doc.get("attrKeys")).hasSize(3);
        assertThat(doc.get("attrKeys").get(0).asString()).isEqualTo("Http.URL");
    }

    @Test
    void documentFields() {
        Span s = span(Map.of("component", "http"), null, null);
        JsonNode doc = SpanDocs.toDoc(s, 42);

        assertThat(doc.get("traceId").asString()).isEqualTo("0123456789abcdef0123456789abcdef");
        assertThat(doc.get("spanId").asString()).isEqualTo("fffffffffffffffe");
        assertThat(doc.get("parentId").asString()).isEqualTo("0000000000000005");
        assertThat(doc.get("root").asBoolean()).isFalse();
        assertThat(doc.get("seq").asLong()).isEqualTo(42);
        assertThat(doc.get("tstamp").asLong()).isEqualTo(1_700_000_000_123L);
        assertThat(doc.has("traceType")).isFalse();
        assertThat(doc.get("fulltext")).extracting(JsonNode::asString)
                .containsExactly("com.example.Foo.bar", "component", "http");
    }

    @Test
    void fulltextOfASpanWithoutClassOrMethod() {
        Span s = new Span("ab", 1, 0, null, 1, 1, 1, 1, 0, false, null, null, Map.of(), null, null);
        JsonNode doc = SpanDocs.toDoc(s, 1);
        assertThat(doc.get("fulltext")).extracting(JsonNode::asString).containsExactly(".");
        assertThat(doc.get("root").asBoolean()).isTrue();
        assertThat(doc.has("parentId")).isFalse();
    }

    @Test
    void mappingMatchesTheSpec() {
        JsonNode expected = JSON.readTree("""
                {"settings":{"number_of_shards":2,"number_of_replicas":1},
                 "mappings":{"dynamic":"strict",
                  "_source":{"excludes":["attrIndex","attrKeys","fulltext"]},
                  "properties":{
                   "traceId":{"type":"keyword","ignore_above":1024},
                   "spanId":{"type":"keyword","ignore_above":1024},
                   "parentId":{"type":"keyword","ignore_above":1024},
                   "traceType":{"type":"keyword","ignore_above":1024},
                   "klass":{"type":"keyword","ignore_above":1024},
                   "method":{"type":"keyword","ignore_above":1024},
                   "root":{"type":"boolean"},
                   "error":{"type":"boolean"},
                   "tstamp":{"type":"date","format":"epoch_millis"},
                   "durationNs":{"type":"long"},
                   "calls":{"type":"long"},
                   "recs":{"type":"long"},
                   "errors":{"type":"long"},
                   "seq":{"type":"long"},
                   "attrs":{"type":"object","enabled":false},
                   "exception":{"type":"object","enabled":false},
                   "attrIndex":{"type":"flattened","ignore_above":8191},
                   "attrKeys":{"type":"keyword","ignore_above":1024},
                   "fulltext":{"type":"wildcard"},
                   "tdata":{"type":"binary"},
                   "sdata":{"type":"binary"}}}}""");
        assertThat(SpanDocs.mapping(config())).isEqualTo(expected);
    }

    // ---- round trips ----

    @Test
    void traces1RoundTripsIncludingPayloadBytes() {
        RecordingStore store = new RecordingStore();
        AgentSessions sessions = new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)),
                Clock.systemUTC());
        RawDumpReplay.into(sessions, Fixtures.traces1());
        Span s = store.spans().get(0);
        assertThat(s.payload()).isInstanceOf(CborPayload.class);

        assertThat(roundTrip(s, true)).isEqualTo(s);
        assertThat(roundTrip(s, false)).isEqualTo(s.withPayload(null));
    }

    @Test
    void builtSpanRoundTripsWithOddKeysNullTypeNegativeIdAndExceptionCause() {
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("http.url", "/x?a=1");
        attrs.put("tab\tkey", "tab\tvalue");
        attrs.put("", "empty key");
        attrs.put("Http.URL", "collides");
        ExceptionInfo ex = new ExceptionInfo("java.lang.IllegalStateException", "boom", List.of("a.B.c(B.java:1)"),
                new ExceptionInfo("java.io.IOException", null, List.of(), null));
        Span s = span(attrs, ex, new CborPayload(new byte[] {1, 2, 3, (byte) 0xff}, new byte[] {9, 8}));

        assertThat(roundTrip(s, true)).isEqualTo(s);
    }

    @Test
    void rootWithoutParentRoundTrips() {
        Span s = new Span("ab", 0x10, 0, "http", 5, 6, 7, 8, 9, true, "K", "m", Map.of(), null, null);
        assertThat(roundTrip(s, true)).isEqualTo(s);
    }

    @Test
    void nonCborPayloadIsNotStored() {
        Span s = span(Map.of(), null, new DecodedPayload(
                new MethodCall("m", 1, 0, false, Map.of(), null, List.of())));
        JsonNode doc = SpanDocs.toDoc(s, 1);
        assertThat(doc.has("tdata")).isFalse();
        assertThat(roundTrip(s, true)).isEqualTo(s.withPayload(null));
    }

    private static Span roundTrip(Span s, boolean withPayload) {
        // through JSON text, as Elasticsearch stores and returns _source (without the excluded fields)
        var doc = SpanDocs.toDoc(s, 1);
        doc.remove(List.of("attrIndex", "attrKeys", "fulltext"));
        return SpanDocs.fromSource(JSON.readTree(JSON.writeValueAsString(doc)), withPayload);
    }

    private static Span span(Map<String, String> attrs, ExceptionInfo ex, com.jitlogic.zico.collector.SpanPayload p) {
        return new Span("0123456789abcdef0123456789abcdef", -2L, 5, null, 1_700_000_000_123L, 1500, 3, 4, 1, true,
                "com.example.Foo", "bar", attrs, ex, p);
    }
}
