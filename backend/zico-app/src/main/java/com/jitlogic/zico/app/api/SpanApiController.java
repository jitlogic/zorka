package com.jitlogic.zico.app.api;

import com.jitlogic.zico.app.web.SpanQueryParams;
import com.jitlogic.zico.app.web.SpanView;
import com.jitlogic.zico.app.web.SpanViews;
import com.jitlogic.zico.app.web.TraceSpans;
import com.jitlogic.zico.app.web.UiProperties;
import com.jitlogic.zico.app.web.UserTimer;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.collector.extract.MethodStats;
import com.jitlogic.zico.collector.extract.SpanNode;
import com.jitlogic.zico.collector.extract.SpanTrees;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Search, span tree, single Span, Call Tree and Method Stats. */
@RestController
@RequestMapping(path = "/api", produces = "application/json")
class SpanApiController {

    private final TraceStore store;
    private final SpanViews views;
    private final UiProperties ui;
    private final UserTimer timer;
    private final Clock clock;

    SpanApiController(TraceStore store, SpanViews views, UiProperties ui, UserTimer timer, Clock clock) {
        this.store = store;
        this.views = views;
        this.ui = ui;
        this.timer = timer;
        this.clock = clock;
    }

    /** Matching Spans, newest first; the query string of {@link SpanQueryParams}. */
    @GetMapping("/spans")
    Map<String, Object> search(@RequestParam MultiValueMap<String, String> params) {
        return timer.record("api", "search", () -> {
            SpanQuery q = SpanQueryParams.parse(params).toQuery(clock, ui.pageSize());
            SpanPage page = store.search(q);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("spans", views.list(page.spans()).stream().map(ApiJson::span).toList());
            m.put("offset", q.offset());
            m.put("limit", q.limit());
            m.put("more", page.more());
            return m;
        });
    }

    /** The span tree of a Trace; Spans whose parent is missing are extra roots. */
    @GetMapping("/traces/{traceId}")
    Map<String, Object> trace(@PathVariable String traceId) {
        return timer.record("api", "trace", () -> {
            String id = SpanQueryParams.traceIdParam("traceId", traceId);
            TraceSpans trace = TraceSpans.of(store, id);
            SpanPage page = trace.page();
            if (page.spans().isEmpty()) {
                throw new NotFoundException("trace " + id + " not found");
            }
            List<Map<String, Object>> roots = new ArrayList<>();
            for (SpanNode n : SpanTrees.of(page.spans())) {
                roots.add(node(n));
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("traceId", id);
            m.put("spanCount", page.spans().size());
            m.put("services", trace.services());
            m.put("truncated", page.more());
            m.put("roots", roots);
            return m;
        });
    }

    private Map<String, Object> node(SpanNode n) {
        Map<String, Object> m = ApiJson.span(views.of(n.span()));
        List<Map<String, Object>> children = new ArrayList<>(n.children().size());
        for (SpanNode c : n.children()) {
            children.add(node(c));
        }
        m.put("children", children);
        return m;
    }

    /** One Span with its exception. */
    @GetMapping("/traces/{traceId}/spans/{spanId}")
    Map<String, Object> span(@PathVariable String traceId, @PathVariable String spanId) {
        return timer.record("api", "span", () -> {
            SpanView v = views.of(find(traceId, spanId));
            return ApiJson.spanWithException(v);
        });
    }

    /** The Call Tree of one Span. */
    @GetMapping("/traces/{traceId}/spans/{spanId}/tree")
    Map<String, Object> tree(@PathVariable String traceId, @PathVariable String spanId) {
        return timer.record("api", "tree", () -> ApiJson.call(CallTrees.of(find(traceId, spanId))));
    }

    /** Method Stats of one Span, by total time descending. */
    @GetMapping("/traces/{traceId}/spans/{spanId}/stats")
    List<Map<String, Object>> stats(@PathVariable String traceId, @PathVariable String spanId) {
        return timer.record("api", "stats", () ->
                MethodStats.of(CallTrees.of(find(traceId, spanId))).stream().map(ApiJson::stats).toList());
    }

    private Span find(String traceId, String spanId) {
        String t = SpanQueryParams.traceIdParam("traceId", traceId);
        long s = SpanQueryParams.spanIdParam("spanId", spanId);
        return store.get(t, s).orElseThrow(
                () -> new NotFoundException("span " + Span.hex(s) + " of trace " + t + " not found"));
    }
}
