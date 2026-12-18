package com.jitlogic.zico.app.cli;

import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.extract.MethodCall;
import com.jitlogic.zico.collector.extract.MethodStats;
import com.jitlogic.zico.collector.extract.SpanNode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Plain-text tables for people ({@code --format table}). Pure functions from rows to lines: a header row, columns
 * padded to their widest cell and separated by two spaces, the last column unpadded.
 */
final class TableFormat {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    /** A Span in a table, {@code depth} levels below its root. */
    record SpanRow(Span span, int depth) {
    }

    private TableFormat() {
    }

    /** {@code 850µs}, {@code 12.3ms}, {@code 1.25s}. */
    static String duration(long ns) {
        if (ns < 999_500) {
            return Math.round(ns / 1000.0) + "µs";
        }
        if (ns < 999_950_000L) {
            return String.format(Locale.ROOT, "%.1fms", ns / 1_000_000.0);
        }
        return String.format(Locale.ROOT, "%.2fs", ns / 1_000_000_000.0);
    }

    /** {@code yyyy-MM-dd HH:mm:ss.SSS} in {@code zone}. */
    static String time(long epochMs, ZoneId zone) {
        return TIME.format(Instant.ofEpochMilli(epochMs).atZone(zone));
    }

    /** The Spans in pre-order, with their depth. */
    static List<SpanRow> flatten(List<SpanNode> roots) {
        record Pending(SpanNode node, int depth) {
        }
        List<SpanRow> rows = new ArrayList<>();
        Deque<Pending> todo = new ArrayDeque<>();
        for (int i = roots.size() - 1; i >= 0; i--) {
            todo.push(new Pending(roots.get(i), 0));
        }
        while (!todo.isEmpty()) {
            Pending p = todo.pop();
            rows.add(new SpanRow(p.node().span(), p.depth()));
            for (int i = p.node().children().size() - 1; i >= 0; i--) {
                todo.push(new Pending(p.node().children().get(i), p.depth() + 1));
            }
        }
        return rows;
    }

    /** {@code TIME DURATION TRACE SPAN E TYPE SERVICE CLASS.METHOD}, the method indented by depth. */
    static List<String> spans(List<SpanRow> rows, ZoneId zone) {
        List<String[]> cells = new ArrayList<>();
        cells.add(new String[] {"TIME", "DURATION", "TRACE", "SPAN", "E", "TYPE", "SERVICE", "CLASS.METHOD"});
        for (SpanRow r : rows) {
            Span s = r.span();
            cells.add(new String[] {time(s.tstamp(), zone), duration(s.durationNs()), s.traceId(),
                Span.hex(s.spanId()), s.error() ? "!" : "", nullToEmpty(s.traceType()),
                nullToEmpty(s.attrs().get("local.service")),
                "  ".repeat(r.depth()) + nullToEmpty(s.klass()) + "." + nullToEmpty(s.method())});
        }
        return layout(cells, "lrllllll");
    }

    /** {@code DURATION %OF-SPAN METHOD}: one Method Call per line, indented by depth; an exception on the next line. */
    static List<String> tree(MethodCall root) {
        List<String[]> cells = new ArrayList<>();
        cells.add(new String[] {"DURATION", "%OF-SPAN", "METHOD"});
        Deque<MethodCall> todo = new ArrayDeque<>();
        Deque<Integer> depths = new ArrayDeque<>();
        todo.push(root);
        depths.push(0);
        while (!todo.isEmpty()) {
            MethodCall c = todo.pop();
            int depth = depths.pop();
            String pct = root.durationNs() == 0 ? "0.0%"
                    : String.format(Locale.ROOT, "%.1f%%", 100.0 * c.durationNs() / root.durationNs());
            cells.add(new String[] {duration(c.durationNs()), pct, "  ".repeat(depth) + c.method()});
            ExceptionInfo e = c.exception();
            if (e != null) {
                String text = e.message() != null ? e.className() + ": " + e.message() : e.className();
                cells.add(new String[] {"", "", "  ".repeat(depth + 1) + "! " + oneLine(text)});
            }
            for (int i = c.children().size() - 1; i >= 0; i--) {
                todo.push(c.children().get(i));
                depths.push(depth + 1);
            }
        }
        return layout(cells, "rrl");
    }

    /** {@code CALLS ERRORS TOTAL AVG MIN MAX METHOD}, in the given order. */
    static List<String> stats(List<MethodStats> stats) {
        List<String[]> cells = new ArrayList<>();
        cells.add(new String[] {"CALLS", "ERRORS", "TOTAL", "AVG", "MIN", "MAX", "METHOD"});
        for (MethodStats s : stats) {
            cells.add(new String[] {Integer.toString(s.calls()), Integer.toString(s.errors()), duration(s.totalNs()),
                duration(s.avgNs()), duration(s.minNs()), duration(s.maxNs()), s.method()});
        }
        return layout(cells, "rrrrrrl");
    }

    /** Pads the columns; {@code align} has {@code l} or {@code r} per column. The last column is never padded. */
    private static List<String> layout(List<String[]> rows, String align) {
        int cols = align.length();
        int[] width = new int[cols];
        for (String[] r : rows) {
            for (int i = 0; i < cols - 1; i++) {
                width[i] = Math.max(width[i], r[i].length());
            }
        }
        List<String> lines = new ArrayList<>(rows.size());
        for (String[] r : rows) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < cols - 1; i++) {
                String pad = " ".repeat(width[i] - r[i].length());
                sb.append(align.charAt(i) == 'r' ? pad + r[i] : r[i] + pad).append("  ");
            }
            sb.append(r[cols - 1]);
            lines.add(sb.toString());
        }
        return lines;
    }

    private static String nullToEmpty(String s) {
        return s != null ? s : "";
    }

    private static String oneLine(String s) {
        return s.replace('\r', ' ').replace('\n', ' ');
    }
}
