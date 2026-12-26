package com.jitlogic.zico.console;

import java.util.List;

/** The models of the detail pane's templates; everything in them is ready to print. */
public final class DetailView {

    private DetailView() {
    }

    /**
     * The pane. Exactly one of {@code error} (malformed request), {@code missing} (no such Span) and {@code head} is
     * set; of the four bodies only the one of the selected tab is built.
     *
     * @param error     the {@code .err} line of a malformed request
     * @param missing   the text shown for a Span that is not in the Store
     * @param bodyError the selected tab could not be built (no or corrupt payload)
     */
    public record Pane(String error, String missing, Head head, List<Tab> tabs, String tab, String bodyError,
                       SpanBody span, TreeBody tree, StatsBody stats, TraceBody trace) {
    }

    /**
     * @param iso      ISO-8601 UTC time
     * @param timeText UTC {@code yyyy-MM-dd HH:mm:ss.SSS}, shown until the script localises it
     * @param duration {@link com.jitlogic.zico.console.Durations#format}
     */
    public record Head(String description, boolean error, String iso, String timeText, String duration, long calls,
                       int recs, int errors) {
    }

    /**
     * @param key      {@code span}, {@code tree}, {@code stats} or {@code trace}
     * @param href     the selection URL
     * @param detail   the detail URL
     */
    public record Tab(String key, String label, boolean selected, String href, String detail) {
    }

    /**
     * An attribute with its links.
     *
     * @param filterUrl   list URL that adds the attribute as a filter; null when not offered
     * @param unfilterUrl list URL that removes it; set instead of {@code filterUrl} when the filter is active
     */
    public record Attr(String key, String value, String filterUrl, String unfilterUrl) {
    }

    /** {@code Trace id}, {@code span id} or {@code parent id}. */
    public record Ident(String label, String value) {
    }

    public record SpanBody(List<Attr> attrs, List<Ident> ids, ExceptionView exception) {
    }

    /**
     * @param more    Method Calls beyond the rows
     * @param apiPath the JSON API path of the whole tree
     */
    public record TreeBody(List<TreeRow> rows, int more, String apiPath) {
    }

    /**
     * A Call Tree row.
     *
     * @param indent    {@code padding-left} of the method cell in px
     * @param pct       the share as {@code data-p}
     * @param attrs     the row's attributes, sorted by key, without links
     * @param exception null without one
     */
    public record TreeRow(CallTreeRows.Row row, int indent, String pct, List<Attr> attrs, ExceptionView exception) {

        public boolean hasDetail() {
            return !attrs.isEmpty() || exception != null;
        }
    }

    /** Sorted by the column {@code sort}; {@code columns} are the sort links of the header. */
    public record StatsBody(List<StatRow> rows, List<Column> columns) {
    }

    public record StatRow(String method, long calls, int errors, String total, String avg, String max) {
    }

    /** A sortable header: {@code url} reloads the pane sorted by {@code key}. */
    public record Column(String key, String label, String url, boolean active) {
    }

    /**
     * @param services distinct non-empty services
     * @param truncated the Trace has more Spans than shown
     */
    public record TraceBody(String traceId, int services, int spans, boolean truncated, List<TraceRow> rows) {
    }

    /**
     * One Span of the Trace's span tree.
     *
     * @param current   the open Span
     * @param selectUrl selection URL (tab {@code trace}); null for the current Span
     * @param detailUrl detail URL (tab {@code trace}); null for the current Span
     */
    public record TraceRow(int indent, String duration, String service, String description, boolean error,
                           boolean current, String selectUrl, String detailUrl) {
    }
}
