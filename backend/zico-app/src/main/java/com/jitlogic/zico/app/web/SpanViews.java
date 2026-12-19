package com.jitlogic.zico.app.web;

import com.jitlogic.zico.app.web.UiProperties.TraceType;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.TraceStore;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/**
 * Turns Spans into {@link SpanView}s. Description (as zico-clj {@code trace.clj}): the first attribute of the
 * matching Trace Type's {@code render} list that the Span has; else {@code klass.method()}; else attribute {@code call.method}; else
 * {@code TRACE@(<time>)}. The matching Trace Type is the first in {@code zico.ui.trace-types} whose
 * {@code component} equals the Span's attribute {@code component}.
 */
@Component
public class SpanViews {

    /** UTC, milliseconds: {@code TRACE@(...)} and the JSON {@code ts}. */
    public static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSX").withZone(ZoneOffset.UTC);

    public static final String DEFAULT_ICON = "default";

    private static final double LOG_MAX = Math.log10(5001);

    private final UiProperties ui;
    private final TraceStore store;

    public SpanViews(UiProperties ui, TraceStore store) {
        this.ui = ui;
        this.store = store;
    }

    /** One Span; {@code traceSpans} is 0. */
    public SpanView of(Span s) {
        Map<String, String> attrs = s.attrs();
        String component = attrs.get("component");
        TraceType type = component != null ? traceType(component) : null;
        String description = null;
        if (type != null && type.render() != null) {
            for (String attr : type.render()) {
                description = attrs.get(attr);
                if (description != null) {
                    break;
                }
            }
        }
        if (description == null && notEmpty(s.klass()) && notEmpty(s.method())) {
            description = s.klass() + "." + s.method() + "()";
        }
        if (description == null) {
            description = attrs.get("call.method");
        }
        if (description == null) {
            description = "TRACE@(" + TIME.format(Instant.ofEpochMilli(s.tstamp())) + ")";
        }
        String icon = type != null && type.icon() != null ? type.icon() : DEFAULT_ICON;
        String service = attrs.getOrDefault("local.service", "");
        return new SpanView(s.traceId(), Span.hex(s.spanId()), s.isRoot() ? null : Span.hex(s.parentId()),
                Instant.ofEpochMilli(s.tstamp()), s.durationNs(), Durations.format(s.durationNs()),
                barPercent(s.durationNs()), icon, component, service, description, s.calls(), s.recs(), s.errors(),
                s.error(), s.klass(), s.method(), Collections.unmodifiableSortedMap(new TreeMap<>(attrs)),
                s.exception(), 0);
    }

    /**
     * Spans in the given order; a Root Span of a Trace with more than one stored Span gets that count in
     * {@code traceSpans}. Calls {@link TraceStore#spanCounts} once when the list has a Root Span.
     */
    public List<SpanView> list(List<Span> spans) {
        Set<String> rootTraces = new LinkedHashSet<>();
        for (Span s : spans) {
            if (s.isRoot()) {
                rootTraces.add(s.traceId());
            }
        }
        Map<String, Integer> counts = rootTraces.isEmpty() ? Map.of() : store.spanCounts(rootTraces);
        List<SpanView> out = new ArrayList<>(spans.size());
        for (Span s : spans) {
            SpanView v = of(s);
            int n = s.isRoot() ? counts.getOrDefault(s.traceId(), 0) : 0;
            out.add(n > 1 ? v.withTraceSpans(n) : v);
        }
        return out;
    }

    private TraceType traceType(String component) {
        for (TraceType t : ui.traceTypes().values()) {
            if (component.equals(t.component())) {
                return t;
            }
        }
        return null;
    }

    /** {@code clamp(round(log10(ms + 1) / log10(5001) * 100), 3, 100)}. */
    static int barPercent(long durationNs) {
        double ms = durationNs / 1_000_000.0;
        long p = Math.round(Math.log10(ms + 1) / LOG_MAX * 100);
        return (int) Math.max(3, Math.min(100, p));
    }

    private static boolean notEmpty(String s) {
        return s != null && !s.isEmpty();
    }
}
