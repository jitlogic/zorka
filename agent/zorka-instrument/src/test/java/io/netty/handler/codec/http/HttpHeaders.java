package io.netty.handler.codec.http;

import java.util.Map;
import java.util.TreeMap;

/** Test stub under Netty's name: case-insensitive {@code get(String)} and {@code get(CharSequence)}, as Netty has. */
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
}
