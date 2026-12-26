package com.jitlogic.zico.console;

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
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The reading requests of the JSON API, the paths below {@code api/}: what each one finds in the Store, as the maps and
 * lists of {@link ApiJson} for {@link JsonWriter}.
 */
final class JsonApi {

    private static final int DEFAULT_VALUES_LIMIT = 100;
    private static final int MAX_VALUES_LIMIT = 10_000;

    private static final Pattern TRACE = Pattern.compile("api/traces/([^/]+)");
    private static final Pattern SPAN = Pattern.compile("api/traces/([^/]+)/spans/([^/]+)(/tree|/stats)?");
    private static final Pattern VALUES = Pattern.compile("api/attrs/([^/]+)/values");

    /** The action of the path, the status and what the body says. */
    record Reply(String action, int status, Object body) {
    }

    private final TraceStore store;
    private final SpanViews views;
    private final UiSettings ui;
    private final Clock clock;

    JsonApi(TraceStore store, SpanViews views, UiSettings ui, Clock clock) {
        this.store = store;
        this.views = views;
        this.ui = ui;
        this.clock = clock;
    }

    /**
     * Null for an unknown path. A wrong parameter is 400, an unknown Trace or Span 404; anything else, such as an
     * unreadable Call Tree, is thrown.
     */
    Reply answer(String path, Map<String, List<String>> query) {
        if (path.equals("api/spans")) {
            return reply("search", () -> search(query));
        }
        Matcher trace = TRACE.matcher(path);
        if (trace.matches()) {
            return reply("trace", () -> trace(trace.group(1)));
        }
        Matcher span = SPAN.matcher(path);
        if (span.matches()) {
            Supplier<Span> found = () -> find(span.group(1), span.group(2));
            if (span.group(3) == null) {
                return reply("span", () -> ApiJson.spanWithException(views.of(found.get())));
            }
            if (span.group(3).equals("/tree")) {
                return reply("tree", () -> ApiJson.call(CallTrees.of(found.get())));
            }
            return reply("stats",
                    () -> MethodStats.of(CallTrees.of(found.get())).stream().map(ApiJson::stats).toList());
        }
        if (path.equals("api/attrs")) {
            return reply("attrs", () -> List.copyOf(store.attrNames()));
        }
        Matcher values = VALUES.matcher(path);
        if (values.matches()) {
            return reply("attr-values", () -> store.attrValues(values.group(1), valuesLimit(query)));
        }
        if (path.equals("api/config/ui")) {
            return reply("config", () -> ApiJson.config(ui));
        }
        return null;
    }

    private static Reply reply(String action, Supplier<Object> body) {
        try {
            return new Reply(action, 200, body.get());
        } catch (InvalidQueryParamException e) {
            return problem(action, 400, "Bad Request", e.getMessage());
        } catch (NotFoundException e) {
            return problem(action, 404, "Not Found", e.getMessage());
        }
    }

    /** The body of an error, {@code application/problem+json} (RFC 9457). */
    private static Reply problem(String action, int status, String title, String detail) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("detail", detail);
        m.put("status", status);
        m.put("title", title);
        return new Reply(action, status, m);
    }

    /** Matching Spans, newest first; the query string of {@link SpanQueryParams}. */
    private Map<String, Object> search(Map<String, List<String>> query) {
        SpanQuery q = SpanQueryParams.parse(query).toQuery(clock, ui.pageSize());
        SpanPage page = store.search(q);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("spans", views.list(page.spans()).stream().map(ApiJson::span).toList());
        m.put("offset", q.offset());
        m.put("limit", q.limit());
        m.put("more", page.more());
        return m;
    }

    /** The span tree of a Trace; Spans whose parent is missing are extra roots. */
    private Map<String, Object> trace(String traceId) {
        String id = SpanQueryParams.traceIdParam("traceId", traceId);
        TraceSpans trace = TraceSpans.of(store, id);
        SpanPage page = trace.page();
        if (page.spans().isEmpty()) {
            throw new NotFoundException("trace " + id + " not found");
        }
        List<Map<String, Object>> roots = new ArrayList<>();
        for (SpanNode n : SpanTrees.of(page.spans())) {
            roots.add(ApiJson.spanTree(n, views::of));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("traceId", id);
        m.put("spanCount", page.spans().size());
        m.put("services", trace.services());
        m.put("truncated", page.more());
        m.put("roots", roots);
        return m;
    }

    private Span find(String traceId, String spanId) {
        String t = SpanQueryParams.traceIdParam("traceId", traceId);
        long s = SpanQueryParams.spanIdParam("spanId", spanId);
        return store.get(t, s).orElseThrow(
                () -> new NotFoundException("span " + Span.hex(s) + " of trace " + t + " not found"));
    }

    /** {@code limit}, 1-10000; given twice, the values count as one wrong value. */
    private static int valuesLimit(Map<String, List<String>> query) {
        List<String> values = query.get("limit");
        String limit = values == null ? "" : String.join(",", values);
        return limit.isEmpty()
                ? DEFAULT_VALUES_LIMIT
                : SpanQueryParams.intParam("limit", limit, 1, MAX_VALUES_LIMIT);
    }
}
