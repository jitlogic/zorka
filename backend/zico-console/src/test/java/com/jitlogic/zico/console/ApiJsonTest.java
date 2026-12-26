package com.jitlogic.zico.console;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.extract.MethodCall;
import com.jitlogic.zico.collector.extract.SpanNode;
import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.collector.memory.MemoryStoreConfig;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The JSON shapes written by {@link JsonWriter}, deep ones on a small stack. No deep object may reach AssertJ,
 * {@code equals}, {@code hashCode} or {@code toString}: those call themselves once per level.
 */
class ApiJsonTest {

    private static final int LEVELS = 10_000;

    private static String write(Object value) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        JsonWriter.write(value, out);
        return out.toString(StandardCharsets.UTF_8);
    }

    private static MethodCall call(String method, ExceptionInfo exception, MethodCall... children) {
        return new MethodCall(method, 2, 1, false, Map.of(), exception, List.of(children));
    }

    /** A Call Tree node up to where its children start. */
    private static String head(String method) {
        return "{\"method\":\"" + method + "\",\"durationNs\":2,\"offsetNs\":1,\"error\":false,\"attrs\":{},"
                + "\"exception\":null,\"children\":[";
    }

    @Test
    void aCallTreeKeepsTheOrderOfItsChildren() throws IOException {
        MethodCall root = call("r", null, call("a", null, call("a1", null), call("a2", null)), call("b", null),
                call("c", null, call("c1", null)));

        assertThat(write(ApiJson.call(root))).isEqualTo(head("r")
                + head("a") + head("a1") + "]}," + head("a2") + "]}]},"
                + head("b") + "]},"
                + head("c") + head("c1") + "]}]}]}");
    }

    @Test
    void aCallTreeOfTenThousandLevelsIsWrittenOnASmallStack() throws Exception {
        MethodCall root = call("m" + (LEVELS - 1), null);
        for (int i = LEVELS - 2; i >= 0; i--) {
            root = call("m" + i, null, root);
        }
        MethodCall deep = root;
        StringBuilder expected = new StringBuilder();
        for (int i = 0; i < LEVELS; i++) {
            expected.append(head("m" + i));
        }
        expected.append("]}".repeat(LEVELS));

        String written = SmallStack.call(() -> write(ApiJson.call(deep)));

        assertThat(written).isEqualTo(expected.toString());
    }

    @Test
    void aCauseChainOfTenThousandLevelsIsWrittenOnASmallStack() throws Exception {
        ExceptionInfo chain = null;
        for (int i = LEVELS - 1; i >= 0; i--) {
            chain = new ExceptionInfo("E" + i, "m", List.of("s"), chain);
        }
        ExceptionInfo deep = chain;
        StringBuilder expected = new StringBuilder();
        for (int i = 0; i < LEVELS; i++) {
            expected.append("{\"class\":\"E" + i + "\",\"message\":\"m\",\"stack\":[\"s\"],\"cause\":");
        }
        expected.append("null").append("}".repeat(LEVELS));

        String written = SmallStack.call(() -> write(ApiJson.exception(deep)));

        assertThat(written).isEqualTo(expected.toString());
    }

    private static SpanNode node(long spanId, SpanNode... children) {
        Span span = new Span("t", spanId, 0, "http", 0, 1_000_000, 1, 1, 0, false, "K", "m", Map.of(), null, null);
        return new SpanNode(span, List.of(children));
    }

    private static final SpanViews VIEWS =
            new SpanViews(new UiSettings(null, null, null), new MemoryStore(new MemoryStoreConfig(1L << 20)));

    /** A span tree node up to where its children start. */
    private static String spanHead(long spanId) {
        return "{\"traceId\":\"t\",\"spanId\":\"" + Span.hex(spanId) + "\",\"parentId\":null,"
                + "\"ts\":\"1970-01-01T00:00:00.000Z\",\"tsMillis\":0,\"durationNs\":1000000,\"duration\":\"1.0 ms\","
                + "\"icon\":\"default\",\"component\":null,\"service\":\"\",\"description\":\"K.m()\",\"calls\":1,"
                + "\"recs\":1,\"errors\":0,\"error\":false,\"klass\":\"K\",\"method\":\"m\",\"attrs\":{},"
                + "\"traceSpans\":0,\"children\":[";
    }

    @Test
    void aSpanTreeOfTenThousandLevelsIsWrittenOnASmallStack() throws Exception {
        SpanNode root = node(LEVELS);
        for (int i = LEVELS - 1; i > 0; i--) {
            root = node(i, root);
        }
        SpanNode deep = root;
        StringBuilder expected = new StringBuilder();
        for (int i = 1; i <= LEVELS; i++) {
            expected.append(spanHead(i));
        }
        expected.append("]}".repeat(LEVELS));

        String written = SmallStack.call(() -> write(ApiJson.spanTree(deep, VIEWS::of)));

        assertThat(written).isEqualTo(expected.toString());
    }

    @Test
    void theConsoleSettingsHaveTheNamesOfTheirRecordsAndKeepNulls() throws IOException {
        UiSettings ui = new UiSettings(7, List.of(new UiSettings.FilterDef("a.b", "A")),
                Map.of("own", new UiSettings.TraceType("own", null, null)));

        Map<String, Object> json = ApiJson.config(ui);

        assertThat(write(json)).startsWith(
                "{\"pageSize\":7,\"filterDefs\":[{\"attr\":\"a.b\",\"description\":\"A\"}],"
                        + "\"traceTypes\":{\"http\":{\"component\":\"http\",\"render\":[\"url.path\",\"url.full\","
                        + "\"app.operation\"],\"icon\":\"http\"},\"db\":")
                .endsWith(",\"own\":{\"component\":\"own\",\"render\":null,\"icon\":null}}}");
    }
}
