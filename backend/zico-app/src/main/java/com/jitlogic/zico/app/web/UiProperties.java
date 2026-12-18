package com.jitlogic.zico.app.web;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code zico.ui.*}: settings of the console, also served by {@code /api/config/ui}.
 *
 * @param pageSize   Spans per page of the Trace list and default {@code limit} of {@code /api/spans} (1-1000).
 * @param filterDefs Console filter menus, one per attribute, in this order; a configured list replaces the
 *                   default ({@code component}, {@code local.service}).
 * @param traceTypes Trace Types by name: a Span whose attribute {@code component} equals {@code component} is
 *                   described by its attribute named {@code render} and shown with {@code icon}. Entries merge with
 *                   the built-in ones (http, db, amqp, spring, breaker, job, jms, ejb) field by field.
 */
@ConfigurationProperties("zico.ui")
public record UiProperties(Integer pageSize, List<FilterDef> filterDefs, Map<String, TraceType> traceTypes) {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 1000;

    static final List<FilterDef> DEFAULT_FILTER_DEFS = List.of(
            new FilterDef("component", "Component"), new FilterDef("local.service", "Service"));

    static final Map<String, TraceType> DEFAULT_TRACE_TYPES = defaultTraceTypes();

    public UiProperties {
        pageSize = pageSize != null ? pageSize : DEFAULT_PAGE_SIZE;
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("zico.ui.page-size must be 1-" + MAX_PAGE_SIZE + ": " + pageSize);
        }
        filterDefs = filterDefs == null || filterDefs.isEmpty() ? DEFAULT_FILTER_DEFS : List.copyOf(filterDefs);
        traceTypes = merge(traceTypes);
    }

    private static Map<String, TraceType> merge(Map<String, TraceType> configured) {
        Map<String, TraceType> out = new LinkedHashMap<>(DEFAULT_TRACE_TYPES);
        if (configured != null) {
            configured.forEach((name, t) -> out.merge(name, t, TraceType::overlay));
        }
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, TraceType> defaultTraceTypes() {
        Map<String, TraceType> m = new LinkedHashMap<>();
        m.put("http", new TraceType("http", "http.url", "http"));
        m.put("db", new TraceType("db", "db.statement", "db"));
        m.put("amqp", new TraceType("amqp", "call.method", "amqp"));
        m.put("spring", new TraceType("spring", "method", "spring"));
        m.put("breaker", new TraceType("breaker", "call.method", "breaker"));
        m.put("job", new TraceType("job", "call.method", "job"));
        m.put("jms", new TraceType("jms", "call.method", "jms"));
        m.put("ejb", new TraceType("ejb", "call.method", "ejb"));
        return Collections.unmodifiableMap(m);
    }

    /**
     * One console filter menu.
     *
     * @param attr        Attribute key the menu filters on.
     * @param description Menu label.
     */
    public record FilterDef(String attr, String description) {
    }

    /**
     * How Spans of one kind are described and shown.
     *
     * @param component Value of the Span attribute {@code component} that selects this type.
     * @param render    Attribute whose value is the Span's description.
     * @param icon      Icon key of the console's icon set.
     */
    public record TraceType(String component, String render, String icon) {

        /** This entry with every non-null field of {@code o} replacing its own. */
        TraceType overlay(TraceType o) {
            return new TraceType(o.component != null ? o.component : component,
                    o.render != null ? o.render : render, o.icon != null ? o.icon : icon);
        }
    }
}
