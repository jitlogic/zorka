package org.eclipse.jetty.http;

import java.util.LinkedHashMap;
import java.util.Map;

/** Test stand-in for Jetty's mutable fields: case-insensitive names, {@code put} replaces. */
public final class MutableHttpFields implements HttpFields.Mutable {
    private final Map<String, String> fields = new LinkedHashMap<String, String>();

    @Override
    public String get(String name) {
        return fields.get(name.toLowerCase());
    }

    @Override
    public Mutable put(String name, String value) {
        fields.put(name.toLowerCase(), value);
        return this;
    }

    @Override
    public Mutable put(String name, long value) {
        throw new AssertionError("the agent puts strings");
    }

    public int size() {
        return fields.size();
    }
}
