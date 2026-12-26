package com.jitlogic.zico.console;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * The console's URLs below one link root: {@code /}, or {@code ./} for a console that does not know where it is
 * mounted. Every page is at the mount itself, so {@code ./} is right in fragments too. The query strings are always in
 * the canonical form of {@link SpanQueryParams#toQueryString()}. None of them carries {@code offset} or {@code limit}:
 * the console always starts at the first page.
 */
public final class ConsoleUrls {

    /** The tabs of the detail pane; a missing or unknown tab is {@link #DEFAULT_TAB}. */
    public static final List<String> TABS = List.of("span", "tree", "stats", "trace");
    public static final String DEFAULT_TAB = "span";
    /** Parameter of {@link #rowsUrl}: the time a relative range is resolved at. */
    static final String AT = "at";

    private final String linkRoot;

    /** @param linkRoot what every URL starts with; ends with {@code /} */
    public ConsoleUrls(String linkRoot) {
        this.linkRoot = linkRoot;
    }

    /** The console's start page: the list without filters. */
    public String root() {
        return linkRoot;
    }

    /** The URL of {@code path}, which is relative to the mount. */
    public String at(String path) {
        return linkRoot + path;
    }

    /** The value of {@code sel}, {@code tab}, {@code sort} or {@code at}: the first one given counts; else null. */
    static String first(Map<String, List<String>> query, String name) {
        List<String> values = query.get(name);
        return values == null || values.isEmpty() ? null : values.get(0);
    }

    /** {@code <root>?<q>}; just the root without filters. */
    public String listUrl(SpanQueryParams params) {
        String q = query(params);
        return q.isEmpty() ? root() : root() + "?" + q;
    }

    /**
     * {@code <root>?<q>&sel=<traceId>.<spanId>[&tab=<tab>]}; {@code tab} is left out when it is {@code span} or null.
     */
    public String selectUrl(SpanQueryParams params, String traceId, String spanId, String tab) {
        StringBuilder out = new StringBuilder(root()).append('?');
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

    /** {@code <root>ui/detail/<traceId>/<spanId>?<q>&tab=<tab>}; a null {@code tab} is {@code span}. */
    public String detailUrl(SpanQueryParams params, String traceId, String spanId, String tab) {
        String q = query(params);
        return at("ui/detail/") + traceId + "/" + spanId + "?" + (q.isEmpty() ? "" : q + "&")
                + "tab=" + (tab != null ? tab : DEFAULT_TAB);
    }

    /**
     * {@code <root>ui/spans?<q>&offset=<offset>[&at=<instant>]}: the rows after the first {@code offset} Spans (no
     * {@code limit}). The filters stay as the user gave them; {@code at} is the time a relative {@code since} is
     * resolved at, so the range does not shift between pages. It is left out when null or without {@code since}.
     */
    String rowsUrl(SpanQueryParams params, int offset, Instant at) {
        String url = at("ui/spans?") + params.withoutLimit().withOffset(offset).toQueryString();
        return at != null && params.since() != null ? url + "&" + AT + "=" + at : url;
    }

    private static String query(SpanQueryParams params) {
        return params.withoutOffset().withoutLimit().toQueryString();
    }
}
