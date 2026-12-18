package com.jitlogic.zico.app.ui;

import com.jitlogic.zico.app.ui.DetailView.Attr;
import com.jitlogic.zico.app.ui.DetailView.Column;
import com.jitlogic.zico.app.ui.DetailView.Head;
import com.jitlogic.zico.app.ui.DetailView.Ident;
import com.jitlogic.zico.app.ui.DetailView.Pane;
import com.jitlogic.zico.app.ui.DetailView.SpanBody;
import com.jitlogic.zico.app.ui.DetailView.StatRow;
import com.jitlogic.zico.app.ui.DetailView.StatsBody;
import com.jitlogic.zico.app.ui.DetailView.Tab;
import com.jitlogic.zico.app.ui.DetailView.TraceBody;
import com.jitlogic.zico.app.ui.DetailView.TraceRow;
import com.jitlogic.zico.app.ui.DetailView.TreeBody;
import com.jitlogic.zico.app.ui.DetailView.TreeRow;
import com.jitlogic.zico.app.web.Durations;
import com.jitlogic.zico.app.web.InvalidQueryParamException;
import com.jitlogic.zico.app.web.SpanQueryParams;
import com.jitlogic.zico.app.web.SpanView;
import com.jitlogic.zico.app.web.SpanViews;
import com.jitlogic.zico.app.web.TraceSpans;
import com.jitlogic.zico.app.web.UserTimer;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.collector.extract.MethodCall;
import com.jitlogic.zico.collector.extract.MethodStats;
import com.jitlogic.zico.collector.extract.SpanNode;
import com.jitlogic.zico.collector.extract.SpanTrees;
import jakarta.servlet.http.HttpServletResponse;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The console's detail pane ({@code /ui/detail/{traceId}/{spanId}}): the header and the body of one tab of the
 * selected Span, server-rendered; htmx swaps it into {@code #detail}. Only the selected tab's body is built.
 */
@Controller
class DetailController {

    private static final DateTimeFormatter DATETIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneOffset.UTC);

    private static final List<String> TAB_LABELS = List.of("Span", "Call tree", "Stats", "Trace");
    private static final List<String> SORTS = List.of("calls", "total", "avg", "max");
    private static final String DEFAULT_SORT = "total";

    private final TraceStore store;
    private final SpanViews views;
    private final UserTimer timer;

    DetailController(TraceStore store, SpanViews views, UserTimer timer) {
        this.store = store;
        this.views = views;
        this.timer = timer;
    }

    @GetMapping("/ui/detail/{traceId}/{spanId}")
    String detail(@PathVariable String traceId, @PathVariable String spanId,
            @RequestParam MultiValueMap<String, String> query, HttpServletResponse response, Model model) {
        String tab = known(query.getFirst("tab"), ConsoleUrls.TABS, ConsoleUrls.DEFAULT_TAB);
        String sort = known(query.getFirst("sort"), SORTS, DEFAULT_SORT);
        model.addAttribute("pane", timer.record("ui", "ui-" + tab, () -> {
            try {
                String t = SpanQueryParams.traceIdParam("traceId", traceId);
                long s = SpanQueryParams.spanIdParam("spanId", spanId);
                SpanQueryParams params = SpanQueryParams.parse(query).withoutOffset().withoutLimit();
                return pane(params, t, s, tab, sort);
            } catch (InvalidQueryParamException e) {
                response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                return new Pane(e.getMessage(), null, null, List.of(), tab, null, null, null, null, null);
            }
        }));
        return "detail/pane";
    }

    private static String known(String value, List<String> allowed, String fallback) {
        return value != null && allowed.contains(value) ? value : fallback;
    }

    private Pane pane(SpanQueryParams params, String traceId, long spanId, String tab, String sort) {
        Optional<Span> found = store.get(traceId, spanId);
        if (found.isEmpty()) {
            return new Pane(null, "Span " + Span.hex(spanId) + " not found — it may have been dropped from the Store",
                    null, List.of(), tab, null, null, null, null, null);
        }
        Span span = found.get();
        SpanView v = views.of(span);
        Head head = new Head(v.description(), v.error(), SpanViews.TIME.format(v.time()), DATETIME.format(v.time()),
                v.duration(), v.calls(), v.recs(), v.errors());
        List<Tab> tabs = new ArrayList<>();
        for (int i = 0; i < ConsoleUrls.TABS.size(); i++) {
            String key = ConsoleUrls.TABS.get(i);
            tabs.add(new Tab(key, TAB_LABELS.get(i), key.equals(tab),
                    ConsoleUrls.selectUrl(params, v.traceId(), v.spanId(), key),
                    ConsoleUrls.detailUrl(params, v.traceId(), v.spanId(), key)));
        }
        SpanBody spanBody = null;
        TreeBody treeBody = null;
        StatsBody statsBody = null;
        TraceBody traceBody = null;
        String bodyError = null;
        MethodCall root = null;
        if (tab.equals("tree") || tab.equals("stats")) {
            try {
                root = CallTrees.of(span);
            } catch (IllegalArgumentException | IllegalStateException e) {
                bodyError = "Call Tree unavailable — " + e.getMessage();
            }
        }
        switch (tab) {
            case "tree" -> treeBody = root != null ? tree(v, root) : null;
            case "stats" -> statsBody = root != null ? stats(params, v, sort, root) : null;
            case "trace" -> traceBody = trace(params, v);
            default -> spanBody = spanBody(params, v);
        }
        return new Pane(null, null, head, tabs, tab, bodyError, spanBody, treeBody, statsBody, traceBody);
    }

    // --- Span tab

    private static SpanBody spanBody(SpanQueryParams params, SpanView v) {
        List<Attr> attrs = new ArrayList<>();
        v.attrs().forEach((k, value) -> {
            if (value.equals(params.attrs().get(k))) {
                attrs.add(new Attr(k, value, null, ConsoleUrls.listUrl(params.withoutAttr(k))));
            } else {
                attrs.add(new Attr(k, value, ConsoleUrls.listUrl(params.withAttr(k, value)), null));
            }
        });
        List<Ident> ids = new ArrayList<>();
        ids.add(new Ident("trace id", v.traceId()));
        ids.add(new Ident("span id", v.spanId()));
        if (v.parentId() != null) {
            ids.add(new Ident("parent id", v.parentId()));
        }
        return new SpanBody(attrs, ids, v.exception() != null ? ExceptionView.of(v.exception()) : null);
    }

    // --- Call tree tab

    private static TreeBody tree(SpanView v, MethodCall root) {
        CallTreeRows rows = CallTreeRows.of(root, CallTreeRows.MAX_ROWS);
        List<TreeRow> out = new ArrayList<>(rows.rows().size());
        for (CallTreeRows.Row r : rows.rows()) {
            List<Attr> attrs = new ArrayList<>(r.attrs().size());
            r.attrs().forEach((k, value) -> attrs.add(new Attr(k, value, null, null)));
            out.add(new TreeRow(r, 6 + 14 * r.depth(), String.format(Locale.ROOT, "%.3f", r.pct()), attrs,
                    r.exception() != null ? ExceptionView.of(r.exception()) : null));
        }
        return new TreeBody(out, rows.more(), "/api/traces/" + v.traceId() + "/spans/" + v.spanId() + "/tree");
    }

    // --- Stats tab

    private static StatsBody stats(SpanQueryParams params, SpanView v, String sort, MethodCall root) {
        Comparator<MethodStats> order = switch (sort) {
            case "calls" -> Comparator.comparingInt(MethodStats::calls).reversed();
            case "avg" -> Comparator.comparingLong(MethodStats::avgNs).reversed();
            case "max" -> Comparator.comparingLong(MethodStats::maxNs).reversed();
            default -> Comparator.comparingLong(MethodStats::totalNs).reversed();
        };
        List<MethodStats> stats = new ArrayList<>(MethodStats.of(root));
        stats.sort(order.thenComparing(MethodStats::method));
        List<StatRow> rows = new ArrayList<>(stats.size());
        for (MethodStats m : stats) {
            rows.add(new StatRow(m.method(), m.calls(), m.errors(), Durations.format(m.totalNs()),
                    Durations.format(m.avgNs()), Durations.format(m.maxNs())));
        }
        String base = ConsoleUrls.detailUrl(params, v.traceId(), v.spanId(), "stats") + "&sort=";
        List<Column> columns = new ArrayList<>();
        for (String key : SORTS) {
            columns.add(new Column(key, switch (key) {
                case "calls" -> "Calls";
                case "total" -> "Total";
                case "avg" -> "Avg";
                default -> "Max";
            }, base + key, key.equals(sort)));
        }
        return new StatsBody(rows, columns);
    }

    // --- Trace tab

    private TraceBody trace(SpanQueryParams params, SpanView current) {
        TraceSpans trace = TraceSpans.of(store, current.traceId());
        SpanPage page = trace.page();
        List<TraceRow> rows = new ArrayList<>(page.spans().size());
        record Todo(SpanNode node, int depth) {
        }
        ArrayDeque<Todo> todo = new ArrayDeque<>();
        List<SpanNode> roots = SpanTrees.of(page.spans());
        for (int i = roots.size() - 1; i >= 0; i--) {
            todo.push(new Todo(roots.get(i), 0));
        }
        while (!todo.isEmpty()) {
            Todo t = todo.pop();
            SpanView v = views.of(t.node().span());
            boolean self = v.spanId().equals(current.spanId());
            rows.add(new TraceRow(16 * t.depth(), v.duration(), v.service(), v.description(), v.error(), self,
                    self ? null : ConsoleUrls.selectUrl(params, v.traceId(), v.spanId(), "trace"),
                    self ? null : ConsoleUrls.detailUrl(params, v.traceId(), v.spanId(), "trace")));
            List<SpanNode> kids = t.node().children();
            for (int i = kids.size() - 1; i >= 0; i--) {
                todo.push(new Todo(kids.get(i), t.depth() + 1));
            }
        }
        return new TraceBody(current.traceId(), trace.services().size(), page.spans().size(), page.more(), rows);
    }
}
