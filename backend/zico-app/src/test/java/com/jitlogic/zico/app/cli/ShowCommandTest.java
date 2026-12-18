package com.jitlogic.zico.app.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.store.files.FilesStore;
import com.jitlogic.zico.store.files.SpanJson;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ShowCommandTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ROOT = "000000000d150001";
    private static final String CHILD = "000000000d150002";
    private static final String DB = "000000000d150003";

    @TempDir
    static Path dir;
    @TempDir
    static Path odd;

    @BeforeAll
    static void fill() {
        CliTestData.fill(dir);
        CliTestData.fillOdd(odd);
    }

    private static CliRun show(Path d, String... args) {
        List<String> a = new ArrayList<>(List.of("show", "--dir", d.toString()));
        a.addAll(List.of(args));
        return CliRun.of(a.toArray(String[]::new));
    }

    private static CliRun show(String... args) {
        return show(dir, args);
    }

    @Test
    void traceAsSpanTree() {
        for (String[] args : new String[][] {{CliTestData.DIST_TRACE}, {CliTestData.DIST_TRACE, "--spans"}}) {
            CliRun r = show(args);
            assertThat(r.code).isZero();
            assertThat(r.lines()).hasSize(1);
            JsonNode doc = JSON.readTree(r.out);
            assertThat(doc.propertyNames()).containsExactly("traceId", "spanCount", "roots");
            assertThat(doc.get("traceId").asString()).isEqualTo(CliTestData.DIST_TRACE);
            assertThat(doc.get("spanCount").asInt()).isEqualTo(3);
            assertThat(doc.get("roots")).hasSize(1);
            JsonNode root = doc.get("roots").get(0);
            assertThat(root.get("spanId").asString()).isEqualTo(ROOT);
            assertThat(root.has("tree")).isFalse();
            assertThat(root.get("children")).hasSize(1);
            JsonNode child = root.get("children").get(0);
            assertThat(child.get("spanId").asString()).isEqualTo(CHILD);
            assertThat(child.get("attrs").get("local.service").asString()).isEqualTo("backend");
            assertThat(child.get("children")).hasSize(1);
            assertThat(child.get("children").get(0).get("spanId").asString()).isEqualTo(DB);
            assertThat(child.get("children").get(0).get("children")).isEmpty();
        }
    }

    @Test
    void orphanSpansAreExtraRoots() {
        JsonNode doc = JSON.readTree(show(odd, CliTestData.MULTI_TRACE).out);
        assertThat(doc.get("spanCount").asInt()).isEqualTo(2);
        assertThat(doc.get("roots")).hasSize(2);
        JsonNode orphan = JSON.readTree(show(odd, CliTestData.ORPHAN_TRACE).out);
        assertThat(orphan.get("roots")).hasSize(1);
        assertThat(orphan.get("roots").get(0).get("parentId").asString()).isEqualTo("0000000000009999");
    }

    @Test
    void unknownTraceExitsOne() {
        CliRun r = show("1234567890abcdef1234567890abcdef");
        assertThat(r.code).isEqualTo(1);
        assertThat(r.out).isEmpty();
        assertThat(show("1234567890abcdef1234567890abcdef", "--tree").code).isEqualTo(1);
    }

    @Test
    void callTreeEqualsTheStoresCallTree() {
        JsonNode expected;
        try (FilesStore store = FilesStore.readOnly(dir)) {
            // through text: a tree node holds longs, a parsed one ints, and the two are not equal
            expected = JSON.readTree(SpanJson.write(SpanJson.callNode(
                    CallTrees.of(store.get(CliTestData.ERROR_TRACE, CliTestData.ERROR_SPAN).get()))));
        }
        for (String[] args : new String[][] {
            {CliTestData.ERROR_TRACE, "000000000e440001"},
            {CliTestData.ERROR_TRACE, "e440001", "--tree"},
            {CliTestData.ERROR_TRACE, "--tree"}}) {
            CliRun r = show(args);
            assertThat(r.code).as(String.join(" ", args)).isZero();
            assertThat(r.lines()).hasSize(1);
            assertThat(JSON.readTree(r.out)).isEqualTo(expected);
        }
        assertThat(expected.get("children")).isNotEmpty();
        assertThat(expected.toString()).contains("SocketException");
    }

    @Test
    void statsSortedByTotalDescending() {
        for (String[] args : new String[][] {
            {CliTestData.ERROR_TRACE, "e440001", "--stats"}, {CliTestData.ERROR_TRACE, "--stats"}}) {
            CliRun r = show(args);
            assertThat(r.code).isZero();
            JsonNode a = JSON.readTree(r.out);
            assertThat(a.isArray()).isTrue();
            assertThat(a).hasSize(2);
            assertThat(a.get(0).propertyNames()).containsExactly("method", "calls", "errors", "totalNs", "minNs",
                    "maxNs", "avgNs");
            assertThat(a.get(0).get("totalNs").asLong()).isGreaterThanOrEqualTo(a.get(1).get("totalNs").asLong());
            assertThat(a.get(0).get("method").asString()).contains("PaymentService.charge");
        }
    }

    @Test
    void unknownSpanExitsOne() {
        for (String view : new String[] {"--tree", "--stats"}) {
            CliRun r = show(CliTestData.ERROR_TRACE, "ffff", view);
            assertThat(r.code).isEqualTo(1);
            assertThat(r.out).isEmpty();
        }
        assertThat(show(CliTestData.DIST_TRACE, "ffff").code).isEqualTo(1);
    }

    @Test
    void treeWithoutSpanIdNeedsExactlyOneRoot() {
        CliRun many = show(odd, CliTestData.MULTI_TRACE, "--tree");
        assertThat(many.code).isEqualTo(2);
        assertThat(many.out).isEmpty();
        assertThat(many.err).contains("2 root spans", "0000000000000001", "0000000000000002");
        CliRun none = show(odd, CliTestData.ORPHAN_TRACE, "--stats");
        assertThat(none.code).isEqualTo(2);
        assertThat(none.err).contains("no root span", "0000000000000003");
    }

    @Test
    void tableOfSpansIndentsByTreeLevel() {
        CliRun r = show(CliTestData.DIST_TRACE, "--spans", "--format", "table");
        assertThat(r.code).isZero();
        String[] lines = r.lines();
        assertThat(lines).hasSize(4);
        assertThat(lines[0]).startsWith("TIME ").endsWith("  CLASS.METHOD");
        assertThat(lines[1]).endsWith("  com.example.web.ShopController.checkout");
        assertThat(lines[2]).endsWith("    com.example.orders.OrderController.placeOrder");
        assertThat(lines[3]).endsWith("      com.example.orders.OrderRepository.insert");
        assertThat(r.out).doesNotContain("{");
        assertThat(show(CliTestData.DIST_TRACE, "--format", "table").out).isEqualTo(r.out);
    }

    @Test
    void tableOfCallTreeAndStats() {
        CliRun tree = show(CliTestData.ERROR_TRACE, "e440001", "--format", "table");
        assertThat(tree.code).isZero();
        assertThat(tree.lines()).hasSize(5);
        assertThat(tree.lines()[0]).isEqualTo("DURATION  %OF-SPAN  METHOD");
        assertThat(tree.lines()[1]).endsWith("100.0%  com.example.billing.PaymentService.charge()");
        assertThat(tree.lines()[2]).endsWith("  ! java.io.IOException: connection reset");
        assertThat(tree.lines()[3]).endsWith("  com.example.billing.Gateway.post()");
        assertThat(tree.lines()[4]).endsWith("  ! java.net.SocketException: broken pipe");
        assertThat(tree.out).doesNotContain("{");

        CliRun stats = show(CliTestData.ERROR_TRACE, "--stats", "--format", "table");
        assertThat(stats.code).isZero();
        assertThat(stats.lines()).hasSize(3);
        assertThat(stats.lines()[0]).matches("CALLS  ERRORS +TOTAL +AVG +MIN +MAX  METHOD");
        assertThat(stats.lines()[1]).endsWith("  com.example.billing.PaymentService.charge()");
        assertThat(stats.out).doesNotContain("[");
    }

    @Test
    void tableOfAnUnknownTraceIsEmpty() {
        CliRun r = show("1234567890abcdef1234567890abcdef", "--format", "table");
        assertThat(r.code).isEqualTo(1);
        assertThat(r.out).isEmpty();
    }

    @Test
    void usageErrorsExitTwo() {
        for (String[] bad : new String[][] {
            {}, {"xyz"}, {CliTestData.DIST_TRACE, "zz"}, {CliTestData.DIST_TRACE, "12345678901234567"},
            {CliTestData.DIST_TRACE, "--spans", "--tree"}, {CliTestData.DIST_TRACE, ROOT, "--spans"},
            {CliTestData.DIST_TRACE, "a", "b"}}) {
            CliRun r = show(bad);
            assertThat(r.code).as(String.join(" ", bad)).isEqualTo(2);
            assertThat(r.out).as(String.join(" ", bad)).isEmpty();
            assertThat(r.err).as(String.join(" ", bad)).isNotEmpty();
        }
        assertThat(CliRun.of("show", CliTestData.DIST_TRACE).code).isEqualTo(2);
    }
}
