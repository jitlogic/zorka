package com.jitlogic.zico.app.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.extract.MethodCall;
import com.jitlogic.zico.collector.extract.MethodStats;
import com.jitlogic.zico.collector.extract.SpanNode;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TableFormatTest {

    @Test
    void durationsAreHumanReadable() {
        assertThat(TableFormat.duration(0)).isEqualTo("0µs");
        assertThat(TableFormat.duration(850_000)).isEqualTo("850µs");
        assertThat(TableFormat.duration(850_400)).isEqualTo("850µs");
        assertThat(TableFormat.duration(850_600)).isEqualTo("851µs");
        assertThat(TableFormat.duration(999_600)).isEqualTo("1.0ms");
        assertThat(TableFormat.duration(1_000_000)).isEqualTo("1.0ms");
        assertThat(TableFormat.duration(12_340_000)).isEqualTo("12.3ms");
        assertThat(TableFormat.duration(999_900_000)).isEqualTo("999.9ms");
        assertThat(TableFormat.duration(999_960_000)).isEqualTo("1.00s");
        assertThat(TableFormat.duration(1_250_000_000L)).isEqualTo("1.25s");
        assertThat(TableFormat.duration(125_000_000_000L)).isEqualTo("125.00s");
    }

    @Test
    void timeIsInTheGivenZone() {
        assertThat(TableFormat.time(1_767_225_600_123L, ZoneId.of("UTC"))).isEqualTo("2026-01-01 00:00:00.123");
        assertThat(TableFormat.time(1_767_225_600_123L, ZoneId.of("Asia/Tokyo"))).isEqualTo("2026-01-01 09:00:00.123");
    }

    @Test
    void spanRowsHaveTheColumnsAligned() {
        Span a = span("aaaa", 1, 0, 1_767_225_600_000L, 12_300_000, false, "com.example.Web", "get", "frontend");
        Span b = span("aaaa", 2, 1, 1_767_225_600_005L, 850_000, true, "com.example.Dao", "q", null);
        List<String> lines = TableFormat.spans(List.of(new TableFormat.SpanRow(a, 0), new TableFormat.SpanRow(b, 0)),
                ZoneId.of("UTC"));
        assertThat(lines).containsExactly(
                "TIME                     DURATION  TRACE  SPAN              E  TYPE  SERVICE   CLASS.METHOD",
                "2026-01-01 00:00:00.000    12.3ms  aaaa   0000000000000001     http  frontend  com.example.Web.get",
                "2026-01-01 00:00:00.005     850µs  aaaa   0000000000000002  !  http            com.example.Dao.q");
    }

    @Test
    void depthIndentsTheMethod() {
        Span a = span("aaaa", 1, 0, 0, 1_000_000, false, "A", "m", "s");
        Span b = span("aaaa", 2, 1, 0, 1_000_000, false, "B", "n", "s");
        Span c = span("aaaa", 3, 2, 0, 1_000_000, false, "C", "o", "s");
        List<SpanNode> roots = List.of(new SpanNode(a, List.of(new SpanNode(b, List.of(new SpanNode(c, List.of()))))));
        List<TableFormat.SpanRow> rows = TableFormat.flatten(roots);
        assertThat(rows).extracting(TableFormat.SpanRow::depth).containsExactly(0, 1, 2);
        List<String> lines = TableFormat.spans(rows, ZoneId.of("UTC"));
        assertThat(lines.get(1)).endsWith("  A.m");
        assertThat(lines.get(2)).endsWith("    B.n");
        assertThat(lines.get(3)).endsWith("      C.o");
    }

    @Test
    void flattenIsPreOrder() {
        Span a = span("t", 1, 0, 0, 1, false, "A", "m", null);
        Span b = span("t", 2, 1, 0, 1, false, "B", "m", null);
        Span c = span("t", 3, 1, 0, 1, false, "C", "m", null);
        Span d = span("t", 4, 2, 0, 1, false, "D", "m", null);
        List<SpanNode> roots = List.of(new SpanNode(a, List.of(new SpanNode(b, List.of(new SpanNode(d, List.of()))),
                new SpanNode(c, List.of()))));
        assertThat(TableFormat.flatten(roots)).extracting(r -> r.span().klass()).containsExactly("A", "B", "D", "C");
    }

    @Test
    void treeLinesShowDurationPercentAndExceptions() {
        MethodCall leaf = new MethodCall("B.b()", 250_000_000L, 1_000_000L, true, Map.of(),
                new ExceptionInfo("java.io.IOException", "broken\npipe", List.of(), null), List.of());
        MethodCall mid = new MethodCall("A.a()", 500_000_000L, 0, false, Map.of(), null, List.of(leaf));
        MethodCall root = new MethodCall("R.r()", 1_000_000_000L, 0, false, Map.of(), null, List.of(mid));
        assertThat(TableFormat.tree(root)).containsExactly(
                "DURATION  %OF-SPAN  METHOD",
                "   1.00s    100.0%  R.r()",
                " 500.0ms     50.0%    A.a()",
                " 250.0ms     25.0%      B.b()",
                "                          ! java.io.IOException: broken pipe");
    }

    @Test
    void treeOfZeroDurationDoesNotDivideByZero() {
        MethodCall root = new MethodCall("R.r()", 0, 0, false, Map.of(), null, List.of());
        assertThat(TableFormat.tree(root)).containsExactly("DURATION  %OF-SPAN  METHOD", "     0µs      0.0%  R.r()");
    }

    @Test
    void exceptionWithoutMessageShowsTheClassOnly() {
        MethodCall root = new MethodCall("R.r()", 1_000, 0, true, Map.of(),
                new ExceptionInfo("X", null, List.of(), null), List.of());
        assertThat(TableFormat.tree(root).get(2)).endsWith("! X");
    }

    @Test
    void statsRows() {
        List<String> lines = TableFormat.stats(List.of(
                new MethodStats("A.a()", 3, 1, 3_000_000_000L, 500_000_000L, 1_500_000_000L, 1_000_000_000L),
                new MethodStats("B.b()", 12, 0, 12_000, 1_000, 1_000, 1_000)));
        assertThat(lines).containsExactly(
                "CALLS  ERRORS  TOTAL    AVG      MIN    MAX  METHOD",
                "    3       1  3.00s  1.00s  500.0ms  1.50s  A.a()",
                "   12       0   12µs    1µs      1µs    1µs  B.b()");
    }

    private static Span span(String trace, long id, long parent, long tstamp, long durNs, boolean error, String klass,
                             String method, String service) {
        Map<String, String> attrs = service != null ? Map.of("local.service", service) : Map.of();
        return new Span(trace, id, parent, "http", tstamp, durNs, 1, 1, error ? 1 : 0, error, klass, method, attrs,
                null, null);
    }
}
