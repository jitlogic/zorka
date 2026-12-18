package com.jitlogic.zico.app.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SearchCommandTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<String> KEYS = List.of("v", "traceId", "spanId", "parentId", "ts", "tsMillis",
            "durationNs", "calls", "recs", "errors", "error", "type", "class", "method", "attrs", "exception");

    @TempDir
    static Path dir;
    static Instant now;

    @BeforeAll
    static void fill() {
        now = CliTestData.fill(dir);
    }

    private static CliRun search(String... args) {
        List<String> a = new ArrayList<>(List.of("search", "--dir", dir.toString()));
        a.addAll(List.of(args));
        return CliRun.of(a.toArray(String[]::new));
    }

    private static List<JsonNode> spans(CliRun r) {
        List<JsonNode> l = new ArrayList<>();
        for (String line : r.lines()) {
            l.add(JSON.readTree(line));
        }
        return l;
    }

    @Test
    void printsEverySpanAsOneJsonLineNewestFirst() {
        CliRun r = search();
        assertThat(r.code).isZero();
        assertThat(r.err).isEmpty();
        List<JsonNode> spans = spans(r);
        assertThat(spans).hasSize(CliTestData.SPAN_COUNT);
        for (JsonNode s : spans) {
            assertThat(s.propertyNames()).containsExactlyElementsOf(KEYS);
        }
        assertThat(spans.get(0).get("traceId").asString()).isEqualTo(CliTestData.ERROR_TRACE);
        assertThat(spans.get(CliTestData.SPAN_COUNT - 1).get("traceId").asString())
                .isEqualTo(CliTestData.TRACES1_TRACE);
        assertThat(r.out).doesNotContain("\"tree\"");
    }

    @Test
    void traceFilterPrintsItsSpans() {
        CliRun r = search("--trace", CliTestData.DIST_TRACE);
        assertThat(r.code).isZero();
        List<JsonNode> spans = spans(r);
        assertThat(spans).hasSize(3);
        assertThat(spans).extracting(s -> s.get("attrs").get("local.service").asString())
                .contains("frontend", "backend");
    }

    @Test
    void traceIdIsCaseInsensitiveAndMayBe16Digits() {
        assertThat(spans(search("--trace", CliTestData.DIST_TRACE.toUpperCase()))).hasSize(3);
        assertThat(search("--trace", "d15d15d15d15d15d").code).isEqualTo(1);
    }

    @Test
    void rootsOnlyAttrLimit() {
        CliRun r = search("--roots-only", "--attr", "local.service=frontend", "--limit", "1");
        assertThat(r.code).isZero();
        List<JsonNode> spans = spans(r);
        assertThat(spans).hasSize(1);
        assertThat(spans.get(0).get("parentId").isNull()).isTrue();
        assertThat(spans.get(0).get("attrs").get("local.service").asString()).isEqualTo("frontend");
    }

    @Test
    void severalAttrsAreAnded() {
        assertThat(spans(search("--attr", "local.service=backend", "--attr", "component=db"))).hasSize(1);
        assertThat(search("--attr", "local.service=frontend", "--attr", "component=db").code).isEqualTo(1);
    }

    @Test
    void errorsOnly() {
        List<JsonNode> spans = spans(search("--errors"));
        assertThat(spans).isNotEmpty();
        assertThat(spans).allSatisfy(s -> assertThat(s.get("error").asBoolean()).isTrue());
        assertThat(spans.get(0).get("spanId").asString()).isEqualTo("000000000e440001");
    }

    @Test
    void minDuration() {
        assertThat(spans(search("--min-duration", "1s"))).extracting(s -> s.get("spanId").asString())
                .containsExactly("000000000e440001");
        assertThat(search("--min-duration", "1h").code).isEqualTo(1);
    }

    @Test
    void text() {
        assertThat(spans(search("--text", "ORDERREPOSITORY"))).extracting(s -> s.get("spanId").asString())
                .containsExactly("000000000d150003");
        assertThat(spans(search("--text", "insert into"))).hasSize(1);
    }

    @Test
    void sinceAndUntilAsDurationsAndInstants() {
        assertThat(spans(search("--since", "1h"))).hasSize(4);
        assertThat(spans(search("--until", "1h"))).hasSize(1);
        assertThat(spans(search("--since", "7m", "--until", "3m"))).hasSize(1);
        assertThat(spans(search("--since", now.minusSeconds(3600).toString()))).hasSize(4);
        assertThat(spans(search("--until", now.minusSeconds(3600).toString()))).hasSize(1);
        assertThat(spans(search("--since", "2020-01-01T00:00:00Z", "--until", "2021-01-01T00:00:00+00:00")))
                .hasSize(1);
    }

    @Test
    void tableFormatPrintsHeaderAndOneRowPerSpanWithoutJson() {
        CliRun r = search("--format", "table");
        assertThat(r.code).isZero();
        String[] lines = r.lines();
        assertThat(lines).hasSize(1 + CliTestData.SPAN_COUNT);
        assertThat(lines[0]).startsWith("TIME ").endsWith("  CLASS.METHOD")
                .containsSubsequence("DURATION", "TRACE", "SPAN", "E", "TYPE", "SERVICE");
        assertThat(r.out).doesNotContain("{").contains("com.example.billing.PaymentService.charge")
                .contains(CliTestData.DIST_TRACE, "frontend");
        assertThat(lines[1]).contains("!");
        assertThat(CliRun.of("search", "--dir", dir.toString(), "--format", "TABLE").code).isZero();
    }

    @Test
    void tableFormatPrintsNothingWhenNothingIsFound() {
        CliRun r = search("--format", "table", "--text", "no-such-text");
        assertThat(r.code).isEqualTo(1);
        assertThat(r.out).isEmpty();
    }

    @Test
    void unknownFormatExitsTwo() {
        assertThat(search("--format", "xml").code).isEqualTo(2);
    }

    @Test
    void limitCapsTheOutput() {
        assertThat(spans(search("--limit", "2"))).hasSize(2);
    }

    @Test
    void nothingFoundExitsOneWithEmptyStdout() throws Exception {
        Path empty = Files.createTempDirectory(dir, "empty");
        CliRun r = CliRun.of("search", "--dir", empty.toString());
        assertThat(r.code).isEqualTo(1);
        assertThat(r.out).isEmpty();
        assertThat(search("--text", "no-such-text").code).isEqualTo(1);
    }

    @Test
    void missingDirectoryExitsTwoWithMessage() {
        CliRun r = CliRun.of("search", "--dir", dir.resolve("missing").toString());
        assertThat(r.code).isEqualTo(2);
        assertThat(r.out).isEmpty();
        assertThat(r.err).startsWith("zico: ").contains("not a directory");
    }

    @Test
    void usageErrorsExitTwo() {
        assertThat(CliRun.of("search").err).contains("--dir");
        assertThat(CliRun.of("search").code).isEqualTo(2);
        for (String[] bad : new String[][] {{"--min-duration", "5x"}, {"--since", "yesterday"},
            {"--until", "5x"}, {"--limit", "0"}, {"--limit", "10001"}, {"--limit", "x"}, {"--trace", "xyz"},
            {"--attr", "novalue"}, {"--unknown"}}) {
            CliRun r = search(bad);
            assertThat(r.code).as(String.join(" ", bad)).isEqualTo(2);
            assertThat(r.out).as(String.join(" ", bad)).isEmpty();
            assertThat(r.err).as(String.join(" ", bad)).isNotEmpty();
        }
    }
}
