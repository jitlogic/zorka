package org.springframework.http;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Test fixture shaped as Spring Framework 7's {@code HttpHeaders}: no {@code Map} (it implements nothing the agent
 * could iterate), only {@code getFirst(String)} (case-insensitive), {@code set(String, String)} and {@code forEach}; {@link #values}
 * is for the tests.
 */
public class HttpHeaders {

    private final Map<String, List<String>> map = new LinkedHashMap<String, List<String>>();

    public String getFirst(String name) {
        List<String> l = map.get(name.toLowerCase(Locale.ROOT));
        return l != null && !l.isEmpty() ? l.get(0) : null;
    }

    public void set(String name, String value) {
        List<String> l = new ArrayList<String>();
        l.add(value);
        map.put(name.toLowerCase(Locale.ROOT), l);
    }

    public void forEach(java.util.function.BiConsumer<? super String, ? super List<String>> action) {
        map.forEach(action);
    }

    /** @return the parsed {@code Content-Type}, or null */
    public MediaType getContentType() {
        String v = getFirst("Content-Type");
        return v != null ? MediaType.valueOf(v) : null;
    }

    public void setContentType(MediaType mediaType) {
        set("Content-Type", mediaType.toString());
    }

    /** @return the values of a header (tests only) */
    public List<String> values(String name) {
        List<String> l = map.get(name.toLowerCase(Locale.ROOT));
        return l != null ? l : new ArrayList<String>();
    }

    /** @return number of header names (tests only) */
    public int size() {
        return map.size();
    }

    /** @return the {@code Content-Length}, or -1 when unknown */
    public long getContentLength() {
        String v = getFirst("Content-Length");
        return v != null ? Long.parseLong(v) : -1L;
    }

    public void setContentLength(long length) {
        set("Content-Length", Long.toString(length));
    }
}
