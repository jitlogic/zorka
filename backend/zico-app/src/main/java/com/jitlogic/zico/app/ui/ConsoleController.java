package com.jitlogic.zico.app.ui;

import com.jitlogic.zico.app.security.CsrfMeta;
import com.jitlogic.zico.app.security.UserNames;
import com.jitlogic.zico.app.ui.ConsoleView.Header;
import com.jitlogic.zico.app.ui.ConsoleView.Page;
import com.jitlogic.zico.app.ui.ConsoleView.Row;
import com.jitlogic.zico.app.ui.ConsoleView.Rows;
import com.jitlogic.zico.app.ui.ConsoleView.User;
import com.jitlogic.zico.app.web.InvalidQueryParamException;
import com.jitlogic.zico.app.web.SpanQueryParams;
import com.jitlogic.zico.app.web.SpanView;
import com.jitlogic.zico.app.web.SpanViews;
import com.jitlogic.zico.app.web.UiProperties;
import com.jitlogic.zico.app.web.UiProperties.FilterDef;
import com.jitlogic.zico.app.web.UserTimer;
import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.StoreStatus;
import com.jitlogic.zico.collector.TraceStore;
import jakarta.servlet.http.HttpServletResponse;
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
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The console page ({@code /}) and the Trace list's next rows ({@code /ui/spans}), both rendered from the query
 * string of {@link SpanQueryParams}. Page and rows are server-rendered; htmx only swaps them.
 */
@Controller
class ConsoleController {

    /** Values offered by each attribute menu. */
    static final int MENU_VALUES = 100;

    private static final DateTimeFormatter CLOCK =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneOffset.UTC);

    private final TraceStore store;
    private final AgentSessions sessions;
    private final SpanViews views;
    private final UiProperties ui;
    private final UserTimer timer;
    private final Clock clock;

    ConsoleController(TraceStore store, AgentSessions sessions, SpanViews views, UiProperties ui, UserTimer timer,
            Clock clock) {
        this.store = store;
        this.sessions = sessions;
        this.views = views;
        this.ui = ui;
        this.timer = timer;
        this.clock = clock;
    }

    /** The whole console: header, filter bar, the first page of the list, the detail slot and the footer. */
    @GetMapping("/")
    String console(@RequestParam MultiValueMap<String, String> query, HttpServletResponse response, Model model) {
        model.addAttribute("page", timer.record("ui", "ui-page", () -> page(query, response)));
        return "console";
    }

    /** The rows after {@code offset} as {@code <tr>} elements; the htmx target of the list's last row. */
    @GetMapping("/ui/spans")
    String rows(@RequestParam MultiValueMap<String, String> query, HttpServletResponse response, Model model) {
        model.addAttribute("rows", timer.record("ui", "ui-rows", () -> {
            try {
                SpanQueryParams params = SpanQueryParams.parse(query).withoutLimit();
                return rowsOf(params, selection(null, null), params.offset(), at(first(query, ConsoleUrls.AT)));
            } catch (InvalidQueryParamException e) {
                response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                return invalid(e);
            }
        }));
        return "console/rows";
    }

    private Page page(MultiValueMap<String, String> query, HttpServletResponse response) {
        SpanQueryParams params;
        Rows rows;
        Selection sel = selection(first(query, "sel"), first(query, "tab"));
        try {
            params = SpanQueryParams.parse(query).withoutOffset().withoutLimit();
            rows = rowsOf(params, sel, 0, clock.instant());
        } catch (InvalidQueryParamException e) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            params = SpanQueryParams.EMPTY;
            sel = selection(null, null);
            rows = invalid(e);
        }
        String detailUrl = sel.traceId() != null
                ? ConsoleUrls.detailUrl(params, sel.traceId(), Span.hex(sel.spanId()), sel.tab()) : null;
        return new Page(header(), filterBar(params), ConsoleUrls.listUrl(params), rows, detailUrl);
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
        String more = found.more() ? ConsoleUrls.rowsUrl(params, offset + ui.pageSize(), at) : null;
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

    private static Row row(SpanQueryParams params, Selection sel, SpanView v) {
        String t = v.traceId();
        String s = v.spanId();
        return new Row(v, t + "." + s, sel.matches(t, s), ConsoleUrls.detailUrl(params, t, s, null),
                ConsoleUrls.selectUrl(params, t, s, null), ConsoleUrls.detailUrl(params, t, s, "trace"),
                ConsoleUrls.selectUrl(params, t, s, "trace"), SpanViews.TIME.format(v.time()),
                CLOCK.format(v.time()));
    }

    private Header header() {
        StoreStatus status = store.status();
        return new Header(StoreStatusText.of(status, sessions.sessionCount()),
                status.available() ? null : status.message(), user());
    }

    private static User user() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String name = UserNames.display(auth);
        if (name == null) {
            return null;
        }
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        CsrfToken csrf = CsrfMeta.current();
        return new User(name, admin ? "ADMIN" : "USER", csrf != null ? csrf.getParameterName() : null,
                csrf != null ? csrf.getToken() : null);
    }

    private FilterBar filterBar(SpanQueryParams params) {
        Map<FilterDef, List<String>> values = new LinkedHashMap<>();
        for (FilterDef def : ui.filterDefs()) {
            values.put(def, store.attrValues(def.attr(), MENU_VALUES));
        }
        return FilterBar.of(params, ui.filterDefs(), values);
    }

    private static String first(MultiValueMap<String, String> query, String name) {
        return query.getFirst(name);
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
