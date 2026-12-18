package com.jitlogic.zico.app.web;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.TraceStore;
import java.util.List;
import java.util.TreeSet;

/**
 * The Spans of one Trace as the JSON API and the console both list them: at most {@link #MAX_SPANS} of them, and the
 * distinct, non-empty {@code local.service} values.
 *
 * @param page     the Trace's Spans ({@link SpanPage#more()} when it was cut)
 * @param services distinct non-empty {@code local.service} values, sorted
 */
public record TraceSpans(SpanPage page, List<String> services) {

    /** At most this many Spans of one Trace are assembled into its span tree. */
    public static final int MAX_SPANS = 1024;

    public static TraceSpans of(TraceStore store, String traceId) {
        SpanPage page = store.search(SpanQuery.builder().traceId(traceId).limit(MAX_SPANS).build());
        TreeSet<String> services = new TreeSet<>();
        for (Span s : page.spans()) {
            String svc = s.attrs().get("local.service");
            if (svc != null && !svc.isEmpty()) {
                services.add(svc);
            }
        }
        return new TraceSpans(page, List.copyOf(services));
    }
}
