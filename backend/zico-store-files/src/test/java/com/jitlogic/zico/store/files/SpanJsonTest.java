package com.jitlogic.zico.store.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.collector.extract.DecodedPayload;
import com.jitlogic.zico.collector.extract.MethodCall;
import com.jitlogic.zico.collector.extract.MethodStats;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class SpanJsonTest {

    private static final MethodCall LEAF = new MethodCall("a.B.c()", 10, 5, false, Map.of(), null, List.of());

    @Test
    void traces1SpanRoundTripsWithEqualMetadataCallTreeAndMethodStats() {
        Span span = TestSpans.traces1();

        Span back = SpanJson.parseLine(SpanJson.spanNode(span, true).toString(), true);

        assertThat(back.withPayload(null)).isEqualTo(span.withPayload(null));
        assertThat(back.payload()).isInstanceOf(DecodedPayload.class);
        assertThat(CallTrees.of(back)).isEqualTo(CallTrees.of(span));
        assertThat(MethodStats.of(CallTrees.of(back))).isEqualTo(MethodStats.of(CallTrees.of(span)));
    }

    @Test
    void traces1LineHasTheSchemaKeysInOrderAndAMillisecondTimestamp() {
        ObjectNode n = SpanJson.spanNode(TestSpans.traces1(), true);

        assertThat(n.propertyNames()).containsExactly("v", "traceId", "spanId", "parentId", "ts", "tsMillis",
                "durationNs", "calls", "recs", "errors", "error", "type", "class", "method", "attrs", "exception",
                "tree");
        assertThat(n.get("v").asInt()).isEqualTo(1);
        assertThat(n.get("traceId").asString()).isEqualTo("e510919ee436643e6ff5f80e5f8357a2");
        assertThat(n.get("spanId").asString()).isEqualTo("daa83481d3fa575d");
        assertThat(n.get("parentId").isNull()).isTrue();
        assertThat(n.get("ts").asString()).matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}Z")
                .isEqualTo("2020-02-19T06:14:09.693Z");
        assertThat(n.get("tsMillis").asLong()).isEqualTo(1582092849693L);
        assertThat(n.get("exception").isNull()).isTrue();
    }

    @Test
    void tsKeepsZeroMilliseconds() {
        Span s = span(1767225600000L, 0x1234L, 0, null);

        assertThat(SpanJson.spanNode(s, false).get("ts").asString()).isEqualTo("2026-01-01T00:00:00.000Z");
    }

    @Test
    void withoutTreeTheTreeKeyIsAbsent() {
        assertThat(SpanJson.spanNode(span(1L, 1L, 0, null), false).has("tree")).isFalse();
    }

    @Test
    void negativeSpanIdAndParentIdAreSixteenHexDigitsAndRoundTrip() {
        Span s = span(1L, -0x0fff_ffff_ffff_ff06L, -2L, null);

        ObjectNode n = SpanJson.spanNode(s, true);
        assertThat(n.get("spanId").asString()).isEqualTo("f0000000000000fa");
        assertThat(n.get("parentId").asString()).isEqualTo("fffffffffffffffe");
        assertThat(SpanJson.parseLine(n.toString(), false)).isEqualTo(s.withPayload(null));
    }

    @Test
    void nullStringsAndExceptionWithCauseRoundTrip() {
        ExceptionInfo cause = new ExceptionInfo("java.io.IOException", null, List.of("x.Y.z (Y.java:1)"), null);
        ExceptionInfo ex = new ExceptionInfo("java.lang.RuntimeException", "boom", List.of("a.B.c (B.java:3)",
                "a.B.d (B.java:4)"), cause);
        Span s = new Span("ab", 7, 0, null, 5, 6, 1, 1, 1, true, null, null, Map.of(), ex, new DecodedPayload(LEAF));

        Span back = SpanJson.parseLine(SpanJson.spanNode(s, true).toString(), true);

        assertThat(back.withPayload(null)).isEqualTo(s.withPayload(null));
    }

    @Test
    void callNodeOmitsFalseErrorEmptyAttrsEmptyChildrenAndNullException() {
        assertThat(SpanJson.callNode(LEAF).propertyNames()).containsExactly("method", "durationNs", "offsetNs");
    }

    @Test
    void callNodeKeepsErrorAttrsExceptionAndChildrenInOrder() {
        ExceptionInfo ex = new ExceptionInfo("E", "m", List.of(), null);
        MethodCall root = new MethodCall("r()", 100, 0, true, Map.of("k", "v"), ex, List.of(LEAF));

        ObjectNode n = SpanJson.callNode(root);

        assertThat(n.propertyNames()).containsExactly("method", "durationNs", "offsetNs", "error", "attrs",
                "exception", "children");
        Span s = span(1L, 1L, 0, root);
        assertThat(CallTrees.of(SpanJson.parseLine(SpanJson.spanNode(s, true).toString(), true))).isEqualTo(root);
    }

    @Test
    void withoutPayloadTheTreeIsNotParsed() {
        String line = SpanJson.spanNode(span(1L, 1L, 0, null), false).put("tree", "x").toString()
                .replace("\"tree\":\"x\"", "\"tree\":{\"x\":1}");

        Span s = SpanJson.parseLine(line, false);

        assertThat(s.payload()).isNull();
        assertThatThrownBy(() -> SpanJson.parseLine(line, true))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("corrupt tree");
    }

    @Test
    void otherVersionAndGarbageAreRejected() {
        String v2 = SpanJson.spanNode(span(1L, 1L, 0, null), false).put("v", 2).toString();

        assertThatThrownBy(() -> SpanJson.parseLine(v2, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpanJson.parseLine("{\"v\":1,\"traceId\":", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpanJson.parseLine("not json", false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpanJson.parseLine("[1,2]", false)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void writeWritesAnArrayAsOneCompactLine() {
        JsonMapper m = JsonMapper.builder().build();
        ArrayNode arr = m.createArrayNode();
        arr.addObject().put("k", "v").put("n", 1);
        arr.addArray().add(1).add("x");
        arr.add("a\"b\n");
        arr.add(123456789012L);
        arr.addNull();
        arr.add(true);

        String line = SpanJson.write(arr);

        assertThat(line).isEqualTo(arr.toString()).doesNotContain("\n");
    }

    @Test
    void writeWritesACallTree10000LevelsDeep() throws Exception {
        int depth = 10_000;
        MethodCall tree = new MethodCall("com.example.C.m" + (depth - 1) + "()", 10, depth - 1, true, Map.of(), null,
                List.of());
        for (int i = depth - 2; i >= 0; i--) {
            tree = new MethodCall("com.example.C.m" + i + "()", 10 + depth - i, i, false, Map.of(), null, List.of(tree));
        }
        ObjectNode node = SpanJson.callNode(tree);
        ArrayNode wrapped = JsonMapper.builder().build().createArrayNode().add(node);

        String[] out = new String[2];
        Throwable[] failure = new Throwable[1];
        Thread t = new Thread(null, () -> {
            try {
                out[0] = SpanJson.write(node);
                out[1] = SpanJson.write(wrapped);
            } catch (Throwable e) {
                failure[0] = e;
            }
        }, "small-stack", 256 * 1024);
        t.start();
        t.join();
        if (failure[0] != null) {
            throw new AssertionError("write failed", failure[0]);
        }

        assertThat(out[0]).startsWith("{\"method\":\"com.example.C.m0()\"").endsWith("}]".repeat(9_999) + "}");
        assertThat(out[0].split("\"children\":\\[", -1)).hasSize(depth);
        assertThat(out[1]).startsWith("[{").endsWith("}]");
        assertThat(out[1]).hasSize(out[0].length() + 2);
    }

    private static Span span(long tstamp, long spanId, long parentId, MethodCall tree) {
        return new Span("0123abcd", spanId, parentId, "http", tstamp, 42, 3, 2, 0, false, "a.B", "c",
                Map.of("component", "x"), null, new DecodedPayload(tree != null ? tree : LEAF));
    }
}
