package com.jitlogic.zorka.instrument.jms.fake;

import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;

/** Stands in for {@code javax.jms.MapMessage}: a message with {@code getMapNames()} and {@code getObject(String)}. */
public class FakeMapMessage extends FakeMessage {

    private final Map<String, Object> map = new LinkedHashMap<String, Object>();

    public FakeMapMessage put(String name, Object value) {
        map.put(name, value);
        return this;
    }

    public Enumeration<String> getMapNames() {
        return Collections.enumeration(map.keySet());
    }

    public Object getObject(String name) {
        return map.get(name);
    }
}
