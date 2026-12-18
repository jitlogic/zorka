package com.jitlogic.zico.collector.extract;

import com.jitlogic.zico.collector.Span;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Assembles the Spans of one Trace into trees by {@code parentId}. */
public final class SpanTrees {

    /** By tstamp, then {@link Span#hex} of the span id, which orders like the unsigned value. */
    private static final Comparator<Span> ORDER =
            Comparator.comparingLong(Span::tstamp).thenComparing(Span::spanId, Long::compareUnsigned);

    private SpanTrees() {
    }

    /**
     * Roots of the Spans in {@code spans}: those whose parent is absent, is themselves or lies on a parent cycle.
     * Every Span appears exactly once; roots and children are ordered by tstamp, then span id.
     */
    public static List<SpanNode> of(List<Span> spans) {
        List<Span> sorted = new ArrayList<>(spans);
        sorted.sort(ORDER);
        int n = sorted.size();
        Map<Long, Integer> byId = new HashMap<>();
        for (int i = 0; i < n; i++) {
            byId.putIfAbsent(sorted.get(i).spanId(), i);
        }
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            Span s = sorted.get(i);
            Integer p = s.isRoot() ? null : byId.get(s.parentId());
            parent[i] = p == null || p == i ? -1 : p;
        }
        cutCycles(parent);

        List<List<Integer>> kids = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            kids.add(new ArrayList<>());
        }
        List<Integer> roots = new ArrayList<>();
        for (int i = 0; i < n; i++) { // ascending, so every list stays in sorted order
            (parent[i] < 0 ? roots : kids.get(parent[i])).add(i);
        }
        List<SpanNode> out = new ArrayList<>(roots.size());
        for (int r : roots) {
            out.add(node(r, sorted, kids));
        }
        return List.copyOf(out);
    }

    /** Makes every Span on a parent cycle a root; Spans hanging off a cycle keep their parent. */
    private static void cutCycles(int[] parent) {
        int n = parent.length;
        int[] state = new int[n]; // 0 unvisited, 1 on the current walk, 2 done
        for (int start = 0; start < n; start++) {
            List<Integer> path = new ArrayList<>();
            int i = start;
            while (i >= 0 && state[i] == 0) {
                state[i] = 1;
                path.add(i);
                i = parent[i];
            }
            if (i >= 0 && state[i] == 1) { // the walk ran into itself: i..end is a cycle
                int c = i;
                do {
                    int next = parent[c];
                    parent[c] = -1;
                    c = next;
                } while (c != i);
            }
            for (int p : path) {
                state[p] = 2;
            }
        }
    }

    private static SpanNode node(int i, List<Span> spans, List<List<Integer>> kids) {
        List<SpanNode> children = new ArrayList<>(kids.get(i).size());
        for (int k : kids.get(i)) {
            children.add(node(k, spans, kids));
        }
        return new SpanNode(spans.get(i), children);
    }
}
