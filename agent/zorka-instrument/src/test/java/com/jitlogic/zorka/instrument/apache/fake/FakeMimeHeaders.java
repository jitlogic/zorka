package com.jitlogic.zorka.instrument.apache.fake;

import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Stands in for {@code org.apache.tomcat.util.http.MimeHeaders}. */
public class FakeMimeHeaders {

    private final Map<String, List<String>> headers = new LinkedHashMap<String, List<String>>();

    public FakeMimeHeaders add(String name, String... values) {
        headers.put(name, Arrays.asList(values));
        return this;
    }

    public Enumeration<String> names() {
        return Collections.enumeration(headers.keySet());
    }

    public Enumeration<String> values(String name) {
        List<String> v = headers.get(name);
        return Collections.enumeration(v != null ? v : Collections.<String>emptyList());
    }

    public String getHeader(String name) {
        List<String> v = headers.get(name);
        return v != null && !v.isEmpty() ? v.get(0) : null;
    }
}
