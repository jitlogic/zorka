package com.jitlogic.zico.console;

import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.extract.MethodCall;
import com.jitlogic.zico.collector.extract.MethodStats;
import com.jitlogic.zico.collector.extract.SpanNode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * JSON shapes of the API as ordered maps: the names differ from the record components, and {@code null}s are kept
 * where a field is part of the shape.
 */
final class ApiJson {

    private ApiJson() {
    }

    /** A Span (S): no {@code barPercent}, no {@code exception}. */
    static Map<String, Object> span(SpanView v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("traceId", v.traceId());
        m.put("spanId", v.spanId());
        m.put("parentId", v.parentId());
        m.put("ts", SpanViews.TIME.format(v.time()));
        m.put("tsMillis", v.time().toEpochMilli());
        m.put("durationNs", v.durationNs());
        m.put("duration", v.duration());
        m.put("icon", v.icon());
        m.put("component", v.component());
        m.put("service", v.service());
        m.put("description", v.description());
        m.put("calls", v.calls());
        m.put("recs", v.recs());
        m.put("errors", v.errors());
        m.put("error", v.error());
        m.put("klass", v.klass());
        m.put("method", v.method());
        m.put("attrs", v.attrs());
        m.put("traceSpans", v.traceSpans());
        return m;
    }

    /** S plus {@code exception} (may be null), for the single-Span endpoint. */
    static Map<String, Object> spanWithException(SpanView v) {
        Map<String, Object> m = span(v);
        m.put("exception", exception(v.exception()));
        return m;
    }

    /** An exception with its causes (may be null). */
    static Map<String, Object> exception(ExceptionInfo e) {
        if (e == null) {
            return null;
        }
        Map<String, Object> first = new LinkedHashMap<>();
        // cause is the last field of each, so the chain is filled front to back
        for (Map<String, Object> m = first, next; m != null; m = next, e = e.cause()) {
            m.put("class", e.className());
            m.put("message", e.message());
            m.put("stack", e.stack());
            next = e.cause() != null ? new LinkedHashMap<>() : null;
            m.put("cause", next);
        }
        return first;
    }

    /** A Call Tree: its root node with the nodes below in {@code children}. */
    static Map<String, Object> call(MethodCall root) {
        return tree(root, (c, m) -> {
            m.put("method", c.method());
            m.put("durationNs", c.durationNs());
            m.put("offsetNs", c.offsetNs());
            m.put("error", c.error());
            m.put("attrs", c.attrs());
            m.put("exception", exception(c.exception()));
        }, MethodCall::children);
    }

    /** A span tree: each node is a Span (S) plus {@code children}. */
    static Map<String, Object> spanTree(SpanNode root, Function<Span, SpanView> view) {
        return tree(root, (n, m) -> m.putAll(span(view.apply(n.span()))), SpanNode::children);
    }

    static Map<String, Object> stats(MethodStats s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("method", s.method());
        m.put("calls", s.calls());
        m.put("errors", s.errors());
        m.put("totalNs", s.totalNs());
        m.put("minNs", s.minNs());
        m.put("maxNs", s.maxNs());
        m.put("avgNs", s.avgNs());
        return m;
    }

    /** The console's settings, named as the components of their records. */
    static Map<String, Object> config(UiSettings ui) {
        List<Map<String, Object>> filterDefs = new ArrayList<>(ui.filterDefs().size());
        for (UiSettings.FilterDef f : ui.filterDefs()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("attr", f.attr());
            m.put("description", f.description());
            filterDefs.add(m);
        }
        Map<String, Object> traceTypes = new LinkedHashMap<>();
        ui.traceTypes().forEach((name, t) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("component", t.component());
            m.put("render", t.render());
            m.put("icon", t.icon());
            traceTypes.put(name, m);
        });
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pageSize", ui.pageSize());
        m.put("filterDefs", filterDefs);
        m.put("traceTypes", traceTypes);
        return m;
    }

    private record Pending<T>(T node, Map<String, Object> json) {
    }

    /**
     * The maps of a tree, built without recursion: each node's fields by {@code fill}, then {@code children}, its last
     * field. A child's map is put into its parent's list empty and filled when the walk gets to it.
     */
    private static <T> Map<String, Object> tree(T root, BiConsumer<T, Map<String, Object>> fill,
            Function<T, List<T>> childrenOf) {
        Map<String, Object> top = new LinkedHashMap<>();
        Deque<Pending<T>> todo = new ArrayDeque<>();
        todo.push(new Pending<>(root, top));
        while (!todo.isEmpty()) {
            Pending<T> p = todo.pop();
            fill.accept(p.node(), p.json());
            List<T> kids = childrenOf.apply(p.node());
            List<Map<String, Object>> children = new ArrayList<>(kids.size());
            for (T kid : kids) {
                Map<String, Object> child = new LinkedHashMap<>();
                children.add(child);
                todo.push(new Pending<>(kid, child));
            }
            p.json().put("children", children);
        }
        return top;
    }
}
