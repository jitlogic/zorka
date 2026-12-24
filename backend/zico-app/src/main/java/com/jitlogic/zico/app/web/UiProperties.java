package com.jitlogic.zico.app.web;

import java.util.ArrayList;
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
 *                   described by the first attribute of {@code render} that it has and shown with {@code icon}.
 *                   Entries merge with the 14 built-in ones (http, db, messaging, rpc, graphql, websocket, job,
 *                   async, integration, mail, startup, spring, breaker, app) field by field; a configured
 *                   {@code render} replaces the whole list. The built-in lists other than that of {@code app} end in
 *                   {@code app.operation}.
 */
@ConfigurationProperties("zico.ui")
public record UiProperties(Integer pageSize, List<FilterDef> filterDefs, Map<String, TraceType> traceTypes) {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 1000;

    /** Name of a business operation: the attribute that {@code @Trace} of the annotations library records. */
    private static final String APP_OPERATION = "app.operation";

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
        add(m, "http", "url.path", "url.full");
        add(m, "db", "db.query.text", "db.operation.name", "code.function.name");
        add(m, "messaging", "messaging.destination.name", "messaging.operation.name");
        add(m, "rpc", "rpc.method", "rpc.service");
        add(m, "graphql", "graphql.operation.name", "graphql.operation.type");
        add(m, "websocket", "url.path", "messaging.destination.name");
        add(m, "job", "job.step.name", "job.name");
        add(m, "async", "code.function.name");
        add(m, "integration", "integration.endpoint", "integration.route");
        add(m, "mail", "mail.operation");
        add(m, "startup", "service.name");
        add(m, "spring", "code.function.name");
        add(m, "breaker", "breaker.name");
        add(m, "app", APP_OPERATION, "code.function.name");
        return Collections.unmodifiableMap(m);
    }

    /** Adds a built-in type; one that is not led by {@link #APP_OPERATION} gets it as its last choice. */
    private static void add(Map<String, TraceType> m, String name, String... render) {
        List<String> choices = new ArrayList<>(List.of(render));
        if (!APP_OPERATION.equals(render[0])) {
            choices.add(APP_OPERATION);
        }
        m.put(name, new TraceType(name, choices, name));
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
     * @param render    Attributes that describe the Span, in order of preference: the first one the Span has wins.
     *                  A single configured value binds as a one-element list.
     * @param icon      Icon key of the console's icon set.
     */
    public record TraceType(String component, List<String> render, String icon) {

        public TraceType {
            render = render != null ? List.copyOf(render) : null;
        }

        /** This entry with every non-null field of {@code o} replacing its own. */
        TraceType overlay(TraceType o) {
            return new TraceType(o.component != null ? o.component : component,
                    o.render != null ? o.render : render, o.icon != null ? o.icon : icon);
        }
    }
}
