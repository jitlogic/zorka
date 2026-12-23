package org.apache.camel.support;

import org.apache.camel.Message;

import java.util.Map;
import java.util.TreeMap;

/** Header names are case-insensitive, as in Camel. */
public class DefaultMessage implements Message {

    private final Map<String, Object> headers = new TreeMap<String, Object>(String.CASE_INSENSITIVE_ORDER);

    @Override
    public Object getHeader(String name) {
        return headers.get(name);
    }

    @Override
    public Object getHeader(String name, Object defaultValue) {
        Object v = headers.get(name);
        return v != null ? v : defaultValue;
    }

    @Override
    public <T> T getHeader(String name, Class<T> type) {
        return type.cast(headers.get(name));
    }

    @Override
    public void setHeader(String name, Object value) {
        headers.put(name, value);
    }
}
