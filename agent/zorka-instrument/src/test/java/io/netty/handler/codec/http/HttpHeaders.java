package io.netty.handler.codec.http;

import java.util.Map;
import java.util.TreeMap;

/** Test stub under Netty's name: case-insensitive {@code get} and {@code set}, as Netty has. */
public class HttpHeaders {

    private final Map<String, String> values = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);

    public HttpHeaders(Map<String, String> values) {
        if (values != null) {
            this.values.putAll(values);
        }
    }

    public String get(CharSequence name) {
        return values.get(name.toString());
    }

    public String get(String name) {
        return values.get(name);
    }

    public HttpHeaders set(String name, Object value) {
        values.put(name, String.valueOf(value));
        return this;
    }

    /** Replaces every header with those of {@code headers}. */
    public HttpHeaders set(HttpHeaders headers) {
        values.clear();
        values.putAll(headers.values);
        return this;
    }

    /** @return a copy of the headers (tests only) */
    public Map<String, String> asMap() {
        return new TreeMap<String, String>(values);
    }
}
