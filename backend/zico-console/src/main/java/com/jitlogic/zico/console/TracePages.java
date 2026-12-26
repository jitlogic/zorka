package com.jitlogic.zico.console;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.StoreStatus;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.console.ConsoleView.Header;
import com.jitlogic.zico.console.ConsoleView.Page;
import com.jitlogic.zico.console.ConsoleView.Row;
import com.jitlogic.zico.console.ConsoleView.Rows;
import com.jitlogic.zico.console.UiSettings.FilterDef;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The console page and the Trace list's next rows ({@code ui/spans}), both built from the query string of
 * {@link SpanQueryParams}. Page and rows are server-rendered; htmx only swaps them.
 */
final class TracePages {

    /** Values offered by each attribute menu. */
    static final int MENU_VALUES = 100;

    private static final DateTimeFormatter CLOCK =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneOffset.UTC);

    private final TraceStore store;
    private final SpanViews views;
    private final UiSettings ui;
    private final Clock clock;
    private final ConsoleUrls urls;

    TracePages(TraceStore store, SpanViews views, UiSettings ui, Clock clock, ConsoleUrls urls) {
        this.store = store;
        this.views = views;
        this.ui = ui;
        this.clock = clock;
        this.urls = urls;
    }

    /** The rows after {@code offset}; the htmx target of the list's last row. */
    Rows rows(Map<String, List<String>> query) {
        try {
            SpanQueryParams params = SpanQueryParams.parse(query).withoutLimit();
            return rowsOf(params, selection(null, null), params.offset(), at(ConsoleUrls.first(query, ConsoleUrls.AT)));
        } catch (InvalidQueryParamException e) {
            return invalid(e);
        }
    }

    /** The whole console: header, filter bar, the first page of the list, the detail slot and the footer. */
    Page page(Map<String, List<String>> query, ConsoleRequest.Page around) {
        SpanQueryParams params;
        Rows rows;
        Selection sel = selection(ConsoleUrls.first(query, "sel"), ConsoleUrls.first(query, "tab"));
        try {
            params = SpanQueryParams.parse(query).withoutOffset().withoutLimit();
            rows = rowsOf(params, sel, 0, clock.instant());
        } catch (InvalidQueryParamException e) {
            params = SpanQueryParams.EMPTY;
            sel = selection(null, null);
            rows = invalid(e);
        }
        String detailUrl = sel.traceId() != null
                ? urls.detailUrl(params, sel.traceId(), Span.hex(sel.spanId()), sel.tab()) : null;
        return new Page(header(around), filterBar(params), urls.listUrl(params), rows, detailUrl);
    }

    /**
     * One page of Spans from {@code offset}, with a relative range resolved at {@code at}. Row URLs keep the filters
     * as given; the next page's URL carries {@code at}, so the range does not shift between pages.
     */
    private Rows rowsOf(SpanQueryParams params, Selection sel, int offset, Instant at) {
        Clock fixed = Clock.fixed(at, ZoneOffset.UTC);
        SpanQueryParams pinned;
        try {
            pinned = params.withOffset(offset).resolved(fixed);
        } catch (DateTimeException e) {
            throw new InvalidQueryParamException(ConsoleUrls.AT, "time range out of bounds at " + at);
        }
        SpanPage found = store.search(pinned.toQuery(fixed, ui.pageSize()));
        List<Row> rows = new ArrayList<>();
        for (SpanView v : views.list(found.spans())) {
            rows.add(row(params, sel, v));
        }
        String more = found.more() ? urls.rowsUrl(params, offset + ui.pageSize(), at) : null;
        boolean none = rows.isEmpty() && offset == 0;
        return new Rows(rows, more, none ? "No spans match these filters" : null, false);
    }

    /**
     * The {@code at} of a rows URL; now when absent.
     *
     * @throws InvalidQueryParamException when it is not an ISO-8601 instant
     */
    private Instant at(String value) {
        if (value == null || value.isEmpty()) {
            return clock.instant();
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            throw new InvalidQueryParamException(ConsoleUrls.AT, "invalid time '" + value + "' (ISO-8601 expected)");
        }
    }

    private static Rows invalid(InvalidQueryParamException e) {
        return new Rows(List.of(), null, "Invalid filter — " + e.getMessage(), true);
    }

    private Row row(SpanQueryParams params, Selection sel, SpanView v) {
        String t = v.traceId();
        String s = v.spanId();
        return new Row(v, t + "." + s, sel.matches(t, s), urls.detailUrl(params, t, s, null),
                urls.selectUrl(params, t, s, null), urls.detailUrl(params, t, s, "trace"),
                urls.selectUrl(params, t, s, "trace"), SpanViews.TIME.format(v.time()),
                CLOCK.format(v.time()));
    }

    private Header header(ConsoleRequest.Page around) {
        StoreStatus status = store.status();
        return new Header(StoreStatusText.of(status, around.sessions()),
                status.available() ? null : status.message(), around.user());
    }

    private FilterBar filterBar(SpanQueryParams params) {
        Map<FilterDef, List<String>> values = new LinkedHashMap<>();
        for (FilterDef def : ui.filterDefs()) {
            values.put(def, store.attrValues(def.attr(), MENU_VALUES));
        }
        return FilterBar.of(urls, params, ui.filterDefs(), values);
    }

    /**
     * The selected Span of {@code sel=<traceId>.<spanId>} and its tab; an unreadable {@code sel} is no selection and
     * an unknown tab is {@code span}.
     */
    private static Selection selection(String sel, String tab) {
        if (sel != null) {
            int dot = sel.indexOf('.');
            if (dot > 0) {
                try {
                    String traceId = SpanQueryParams.traceIdParam("sel", sel.substring(0, dot));
                    long spanId = SpanQueryParams.spanIdParam("sel", sel.substring(dot + 1));
                    return new Selection(traceId, spanId,
                            tab != null && ConsoleUrls.TABS.contains(tab) ? tab : ConsoleUrls.DEFAULT_TAB);
                } catch (InvalidQueryParamException e) {
                    // ignored: no selection
                }
            }
        }
        return new Selection(null, 0, ConsoleUrls.DEFAULT_TAB);
    }

    private record Selection(String traceId, long spanId, String tab) {

        boolean matches(String trace, String span) {
            return traceId != null && traceId.equals(trace) && Span.hex(spanId).equals(span);
        }
    }
}
