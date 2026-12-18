package com.jitlogic.zico.app.web;

import com.jitlogic.zico.collector.ExceptionInfo;
import java.time.Instant;
import java.util.SortedMap;

/**
 * A Span as the console and the JSON API show it.
 *
 * @param spanId      {@link com.jitlogic.zico.collector.Span#hex}
 * @param parentId    as {@code spanId}; null for a Root Span
 * @param duration    {@link Durations#format}
 * @param barPercent  log-scale width of the duration bar, 3-100
 * @param icon        icon key of the matched Trace Type, else {@code default}
 * @param component   attribute {@code component}; may be null
 * @param service     attribute {@code local.service}, else {@code ""}
 * @param description by the Trace Type rules ({@link SpanViews})
 * @param exception   may be null
 * @param traceSpans  Spans of this Span's Trace when it is a Root Span of a Trace with more than one Span (filled
 *                    only by {@link SpanViews#list}), else 0
 */
public record SpanView(String traceId, String spanId, String parentId, Instant time, long durationNs, String duration,
                       int barPercent, String icon, String component, String service, String description,
                       long calls, int recs, int errors, boolean error, String klass, String method,
                       SortedMap<String, String> attrs, ExceptionInfo exception, int traceSpans) {

    SpanView withTraceSpans(int n) {
        return new SpanView(traceId, spanId, parentId, time, durationNs, duration, barPercent, icon, component,
                service, description, calls, recs, errors, error, klass, method, attrs, exception, n);
    }
}
