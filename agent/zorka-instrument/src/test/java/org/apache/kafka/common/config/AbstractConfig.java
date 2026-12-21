package org.apache.kafka.common.config;

import java.util.Map;

/** A client configuration: the parsed values by key. */
public class AbstractConfig {

    private final Map<String, ?> values;

    public AbstractConfig(Map<String, ?> values) {
        this.values = values;
    }

    public Object get(String key) {
        return values.get(key);
    }
}
