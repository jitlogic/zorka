package com.jitlogic.zico.app.ui;

import com.jitlogic.zico.app.web.SpanView;
import java.util.List;

/** The models of the console templates; everything in them is ready to print. */
public final class ConsoleView {

    private ConsoleView() {
    }

    /**
     * The whole page.
     *
     * @param listUrl   the canonical list URL (filters, no selection)
     * @param detailUrl the detail URL to load into {@code #detail} on page load; null without a selection
     */
    public record Page(Header header, FilterBar filters, String listUrl, Rows rows, String detailUrl) {
    }

    /**
     * @param store      the Store status line
     * @param storeError the Store's message when it is not available, else null
     * @param user       the signed-in user; null when nobody is signed in or security is disabled
     */
    public record Header(String store, String storeError, User user) {
    }

    /** The user menu: display name, {@code USER} or {@code ADMIN}, and the CSRF field of the sign-out form. */
    public record User(String name, String role, String csrfName, String csrfToken) {
    }

    /**
     * The table rows of a page.
     *
     * @param moreUrl     the next fragment's URL; null on the last page
     * @param notice      text of the single row shown instead of Spans (no match, invalid filter); may be null
     * @param noticeError the notice is an error
     */
    public record Rows(List<Row> rows, String moreUrl, String notice, boolean noticeError) {

        /** Number of Spans shown. */
        public int count() {
            return rows.size();
        }
    }

    /**
     * One Span row: the Span's cells come from {@code span}, the rest is what the console adds.
     *
     * @param sel             {@code <traceId>.<spanId>}
     * @param selected        the row of the page URL's {@code sel}
     * @param detailUrl       detail URL, tab {@code span}
     * @param selectUrl       selection URL
     * @param traceDetailUrl  detail URL, tab {@code trace}
     * @param traceSelectUrl  selection URL, tab {@code trace}
     * @param iso             ISO-8601 UTC time
     * @param timeText        UTC {@code HH:mm:ss.SSS}, shown until the script localises it
     */
    public record Row(SpanView span, String sel, boolean selected, String detailUrl, String selectUrl,
                      String traceDetailUrl, String traceSelectUrl, String iso, String timeText) {
    }
}
