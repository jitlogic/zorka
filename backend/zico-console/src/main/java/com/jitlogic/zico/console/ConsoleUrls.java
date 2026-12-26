package com.jitlogic.zico.console;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * The console's URLs, always in the canonical query-string form of {@link SpanQueryParams#toQueryString()}. None
 * of them carries {@code offset} or {@code limit}: the console always starts at the first page.
 */
public final class ConsoleUrls {

    /** The tabs of the detail pane; a missing or unknown tab is {@link #DEFAULT_TAB}. */
    public static final List<String> TABS = List.of("span", "tree", "stats", "trace");
    public static final String DEFAULT_TAB = "span";
    /** Parameter of {@link #rowsUrl}: the time a relative range is resolved at. */
    static final String AT = "at";

    private ConsoleUrls() {
    }

    /** The value of {@code sel}, {@code tab}, {@code sort} or {@code at}: the first one given counts; else null. */
    static String first(Map<String, List<String>> query, String name) {
        List<String> values = query.get(name);
        return values == null || values.isEmpty() ? null : values.get(0);
    }

    /** {@code /?<q>}; just {@code /} without filters. */
    public static String listUrl(SpanQueryParams params) {
        String q = query(params);
        return q.isEmpty() ? "/" : "/?" + q;
    }

    /** {@code /?<q>&sel=<traceId>.<spanId>[&tab=<tab>]}; {@code tab} is left out when it is {@code span} or null. */
    public static String selectUrl(SpanQueryParams params, String traceId, String spanId, String tab) {
        StringBuilder out = new StringBuilder("/?");
        String q = query(params);
        if (!q.isEmpty()) {
            out.append(q).append('&');
        }
        out.append("sel=").append(traceId).append('.').append(spanId);
        if (tab != null && !tab.equals(DEFAULT_TAB)) {
            out.append("&tab=").append(tab);
        }
        return out.toString();
    }

    /** {@code /ui/detail/<traceId>/<spanId>?<q>&tab=<tab>}; a null {@code tab} is {@code span}. */
    public static String detailUrl(SpanQueryParams params, String traceId, String spanId, String tab) {
        String q = query(params);
        return "/ui/detail/" + traceId + "/" + spanId + "?" + (q.isEmpty() ? "" : q + "&")
                + "tab=" + (tab != null ? tab : DEFAULT_TAB);
    }

    /**
     * {@code /ui/spans?<q>&offset=<offset>[&at=<instant>]}: the rows after the first {@code offset} Spans (no
     * {@code limit}). The filters stay as the user gave them; {@code at} is the time a relative {@code since} is
     * resolved at, so the range does not shift between pages. It is left out when null or without {@code since}.
     */
    static String rowsUrl(SpanQueryParams params, int offset, Instant at) {
        String url = "/ui/spans?" + params.withoutLimit().withOffset(offset).toQueryString();
        return at != null && params.since() != null ? url + "&" + AT + "=" + at : url;
    }

    private static String query(SpanQueryParams params) {
        return params.withoutOffset().withoutLimit().toQueryString();
    }
}
