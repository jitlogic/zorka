package org.apache.kafka.common;

import java.util.Collections;
import java.util.Map;

/** The name of a client metric: name, group and tags. */
public final class MetricName {

    private final String name;
    private final String group;
    private final Map<String, String> tags;

    public MetricName(String name, String group, Map<String, String> tags) {
        this.name = name;
        this.group = group;
        this.tags = tags != null ? tags : Collections.<String, String>emptyMap();
    }

    public String name() {
        return name;
    }

    public String group() {
        return group;
    }
}
