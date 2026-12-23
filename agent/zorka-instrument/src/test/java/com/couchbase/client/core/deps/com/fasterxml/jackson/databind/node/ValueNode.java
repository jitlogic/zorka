package com.couchbase.client.core.deps.com.fasterxml.jackson.databind.node;

import com.couchbase.client.core.deps.com.fasterxml.jackson.databind.JsonNode;

/** Fake of every value node. */
public class ValueNode extends JsonNode {

    private final Object value;

    public ValueNode(Object value) {
        this.value = value;
    }

    @Override
    public boolean isValueNode() {
        return true;
    }

    @Override
    public String asText() {
        return String.valueOf(value);
    }

    /** JSON text: a string is quoted. */
    @Override
    public String toString() {
        return value instanceof String ? "\"" + value + "\"" : asText();
    }
}
