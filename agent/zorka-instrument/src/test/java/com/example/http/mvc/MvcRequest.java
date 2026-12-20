package com.example.http.mvc;

import java.util.LinkedHashMap;
import java.util.Map;

/** A javax and jakarta {@code HttpServletRequest} (stub) with a dispatcher type and attributes. Not instrumented. */
public class MvcRequest extends com.example.http.TestRequest
    implements javax.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletRequest {

    public static final String BEST_MATCHING_PATTERN = "org.springframework.web.servlet.HandlerMapping.bestMatchingPattern";

    private final Map<String, Object> attrs = new LinkedHashMap<String, Object>();
    private DispatcherType dispatcherType = DispatcherType.REQUEST;

    public MvcRequest(String method, String uri) {
        super(method, uri);
    }

    /** @return a request of the dispatch type, with the best matching pattern attribute set (when not null) */
    public static MvcRequest of(DispatcherType type, String method, String uri, String pattern) {
        MvcRequest r = new MvcRequest(method, uri);
        r.dispatcherType = type;
        if (pattern != null) {
            r.attrs.put(BEST_MATCHING_PATTERN, pattern);
        }
        return r;
    }

    public DispatcherType getDispatcherType() {
        return dispatcherType;
    }

    public MvcRequest attribute(String name, Object value) {
        attrs.put(name, value);
        return this;
    }

    @Override
    public Object getAttribute(String name) {
        return attrs.get(name);
    }
}
