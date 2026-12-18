package com.jitlogic.zico.app.api;

import com.jitlogic.zico.app.web.SpanView;
import com.jitlogic.zico.app.web.SpanViews;
import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.extract.MethodCall;
import com.jitlogic.zico.collector.extract.MethodStats;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    static Map<String, Object> exception(ExceptionInfo e) {
        if (e == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("class", e.className());
        m.put("message", e.message());
        m.put("stack", e.stack());
        m.put("cause", exception(e.cause()));
        return m;
    }

    /** A Call Tree node, recursively. */
    static Map<String, Object> call(MethodCall c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("method", c.method());
        m.put("durationNs", c.durationNs());
        m.put("offsetNs", c.offsetNs());
        m.put("error", c.error());
        m.put("attrs", c.attrs());
        m.put("exception", exception(c.exception()));
        List<Map<String, Object>> children = new ArrayList<>(c.children().size());
        for (MethodCall k : c.children()) {
            children.add(call(k));
        }
        m.put("children", children);
        return m;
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
}
