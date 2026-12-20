package com.jitlogic.zorka.instrument.http.fake;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stands in for an {@code HttpServletResponse}: headers as {@code Collection}s; cookies only in field
 * {@code cookies} (no getter), as in containers whose response has no {@code getCookies()}.
 */
public class FakeServletResponse {

    private final int status;
    private final Map<String, List<String>> headers = new LinkedHashMap<String, List<String>>();
    private final List<FakeCookie> cookies = new ArrayList<FakeCookie>();

    public FakeServletResponse(int status) {
        this.status = status;
    }

    public FakeServletResponse header(String name, String... values) {
        headers.put(name, Arrays.asList(values));
        return this;
    }

    public FakeServletResponse cookie(String name, String value) {
        cookies.add(new FakeCookie(name, value));
        return this;
    }

    public int getStatus() {
        return status;
    }

    public Collection<String> getHeaderNames() {
        return headers.keySet();
    }

    public Collection<String> getHeaders(String name) {
        List<String> values = headers.get(name);
        return values != null ? values : new ArrayList<String>();
    }

    public String getHeader(String name) {
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty()) {
                return e.getValue().get(0);
            }
        }
        return null;
    }
}
