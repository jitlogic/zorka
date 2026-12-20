package com.jitlogic.zorka.instrument.libs.fake;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stands in for Spring's {@code HttpHeaders}: a {@code Map<String, List<String>>} with {@code add(String, String)} and
 * {@code set(String, String)}.
 */
public class FakeHttpHeaders extends LinkedHashMap<String, List<String>> implements FakeMultiValueMap<String, String> {

    public FakeHttpHeaders with(String name, String... values) {
        put(name, new ArrayList<String>(Arrays.asList(values)));
        return this;
    }

    /** First value of the header, name compared case-insensitively as in Spring's {@code HttpHeaders}. */
    public String getFirst(String name) {
        for (Map.Entry<String, List<String>> e : entrySet()) {
            if (e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty()) {
                return e.getValue().get(0);
            }
        }
        return null;
    }

    private boolean readOnly;
    private int writes;

    /** Makes {@code add} and {@code set} throw, as Spring's read-only {@code HttpHeaders} do. */
    public FakeHttpHeaders readOnly() {
        readOnly = true;
        return this;
    }

    /** Calls of {@code add} and {@code set}, failed ones included. */
    public int writes() {
        return writes;
    }

    @Override
    public void add(String key, String value) {
        writes++;
        if (readOnly) {
            throw new UnsupportedOperationException();
        }
        List<String> l = get(key);
        if (l == null) {
            l = new ArrayList<String>();
            put(key, l);
        }
        l.add(value);
    }

    /** Replaces the values of the header with one value. */
    public void set(String key, String value) {
        writes++;
        if (readOnly) {
            throw new UnsupportedOperationException();
        }
        put(key, new ArrayList<String>(Arrays.asList(value)));
    }
}
