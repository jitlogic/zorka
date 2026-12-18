package com.jitlogic.zico.app.ui;

import com.jitlogic.zico.app.web.Durations;
import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.extract.MethodCall;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * A Call Tree flattened into the rows of the console's Call Tree table: depth-first in wire order, ready to print.
 * The walk is iterative, as Call Trees can be hundreds of levels deep.
 *
 * @param more Method Calls beyond the row limit, which have no row
 */
public record CallTreeRows(List<Row> rows, int more) {

    /** The most Method Calls shown. */
    public static final int MAX_ROWS = 20_000;

    /** How much of the root's time a Method Call takes: the class of its {@code %} cell. */
    public enum Heat {
        HIGH("heat-hi"), MID("heat-mid"), LOW("heat-lo");

        private final String cssClass;

        Heat(String cssClass) {
            this.cssClass = cssClass;
        }

        public String cssClass() {
            return cssClass;
        }
    }

    /**
     * One Method Call.
     *
     * @param duration {@link Durations#format}
     * @param pct      share of the root's duration, 0-100 (0 when the root took no time)
     * @param pctText  {@code 70%}, {@code 0.4%}, {@code 0%}: floored, so a share is never overstated
     * @param attrs    sorted by key
     * @param exception may be null
     */
    public record Row(int depth, String duration, double pct, String pctText, Heat heat, String method,
                      boolean error, boolean hasChildren, SortedMap<String, String> attrs, ExceptionInfo exception) {
    }

    private record Pending(MethodCall call, int depth) {
    }

    /** The first {@code maxRows} Method Calls of {@code root} as rows; the others are only counted in {@code more}. */
    public static CallTreeRows of(MethodCall root, int maxRows) {
        List<Row> rows = new ArrayList<>();
        int more = 0;
        ArrayDeque<Pending> todo = new ArrayDeque<>();
        todo.push(new Pending(root, 0));
        while (!todo.isEmpty()) {
            Pending p = todo.pop();
            MethodCall c = p.call();
            if (rows.size() < maxRows) {
                rows.add(row(c, p.depth(), root.durationNs()));
            } else {
                more++;
            }
            List<MethodCall> kids = c.children();
            for (int i = kids.size() - 1; i >= 0; i--) {
                todo.push(new Pending(kids.get(i), p.depth() + 1));
            }
        }
        return new CallTreeRows(Collections.unmodifiableList(rows), more);
    }

    private static Row row(MethodCall c, int depth, long rootNs) {
        double pct = rootNs == 0 ? 0 : c.durationNs() * 100.0 / rootNs;
        Heat heat = pct >= 60 ? Heat.HIGH : pct >= 20 ? Heat.MID : Heat.LOW;
        return new Row(depth, Durations.format(c.durationNs()), pct, pctText(pct), heat, c.method(), c.error(),
                !c.children().isEmpty(), Collections.unmodifiableSortedMap(new TreeMap<>(c.attrs())),
                c.exception());
    }

    /** Integer part from 1 %, else floored to one decimal but at least {@code 0.1%}; {@code 0%} for none. */
    private static String pctText(double pct) {
        if (pct >= 1) {
            return (long) pct + "%";
        }
        if (pct <= 0) {
            return "0%";
        }
        double tenths = Math.max(1, Math.floor(pct * 10 + 1e-9));
        return String.format(Locale.ROOT, "%.1f%%", tenths / 10);
    }
}
