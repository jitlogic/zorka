package com.jitlogic.zico.collector.extract;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Aggregate of all Method Calls of one method in a Call Tree. */
public record MethodStats(String method, int calls, int errors, long totalNs, long minNs, long maxNs, long avgNs) {

    private static final Comparator<MethodStats> ORDER =
            Comparator.comparingLong(MethodStats::totalNs).reversed().thenComparing(MethodStats::method);

    /** One entry per method over the whole tree, root included; by total time descending, then method. */
    public static List<MethodStats> of(MethodCall root) {
        Map<String, long[]> acc = new HashMap<>(); // calls, errors, total, min, max
        ArrayDeque<MethodCall> todo = new ArrayDeque<>();
        todo.push(root);
        while (!todo.isEmpty()) {
            MethodCall c = todo.pop();
            long[] a = acc.computeIfAbsent(c.method(), k -> new long[] {0, 0, 0, Long.MAX_VALUE, Long.MIN_VALUE});
            a[0]++;
            if (c.error()) {
                a[1]++;
            }
            a[2] += c.durationNs();
            a[3] = Math.min(a[3], c.durationNs());
            a[4] = Math.max(a[4], c.durationNs());
            c.children().forEach(todo::push);
        }
        List<MethodStats> out = new ArrayList<>(acc.size());
        acc.forEach((m, a) -> out.add(new MethodStats(m, (int) a[0], (int) a[1], a[2], a[3], a[4], a[2] / a[0])));
        out.sort(ORDER);
        return List.copyOf(out);
    }
}
