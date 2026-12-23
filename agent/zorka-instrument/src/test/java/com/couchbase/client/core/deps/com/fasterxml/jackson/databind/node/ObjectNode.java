package com.couchbase.client.core.deps.com.fasterxml.jackson.databind.node;

import com.couchbase.client.core.deps.com.fasterxml.jackson.databind.JsonNode;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Fake object node; as in Jackson, it iterates over its values. */
public class ObjectNode extends JsonNode implements Iterable<JsonNode> {

    private final Map<String, JsonNode> fields = new LinkedHashMap<String, JsonNode>();

    public ObjectNode set(String name, JsonNode value) {
        fields.put(name, value);
        return this;
    }

    public Set<Map.Entry<String, JsonNode>> properties() {
        return fields.entrySet();
    }

    @Override
    public Iterator<JsonNode> iterator() {
        return fields.values().iterator();
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("{");
        for (Map.Entry<String, JsonNode> e : fields.entrySet()) {
            sb.append(sb.length() > 1 ? "," : "").append('"').append(e.getKey()).append("\":").append(e.getValue());
        }
        return sb.append('}').toString();
    }
}
