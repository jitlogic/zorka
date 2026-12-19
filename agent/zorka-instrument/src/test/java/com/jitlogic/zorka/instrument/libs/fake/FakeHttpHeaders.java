package com.jitlogic.zorka.instrument.libs.fake;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

/** Stands in for Spring's {@code HttpHeaders}: a {@code Map<String, List<String>>} with {@code add(String, String)}. */
public class FakeHttpHeaders extends LinkedHashMap<String, List<String>> implements FakeMultiValueMap<String, String> {

    public FakeHttpHeaders with(String name, String... values) {
        put(name, new ArrayList<String>(Arrays.asList(values)));
        return this;
    }

    @Override
    public void add(String key, String value) {
        List<String> l = get(key);
        if (l == null) {
            l = new ArrayList<String>();
            put(key, l);
        }
        l.add(value);
    }
}
