package org.springframework.messaging;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** Test stub under Spring's name: an immutable map of headers. */
public class MessageHeaders extends java.util.AbstractMap<String, Object> {

    private final Map<String, Object> headers;

    public MessageHeaders(Map<String, Object> headers) {
        this.headers = Collections.unmodifiableMap(new HashMap<String, Object>(headers));
    }

    @Override
    public java.util.Set<Map.Entry<String, Object>> entrySet() {
        return headers.entrySet();
    }

    @Override
    public Object get(Object key) {
        return headers.get(key);
    }
}
