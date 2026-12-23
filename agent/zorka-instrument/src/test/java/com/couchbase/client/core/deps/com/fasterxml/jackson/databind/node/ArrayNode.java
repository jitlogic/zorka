package com.couchbase.client.core.deps.com.fasterxml.jackson.databind.node;

import com.couchbase.client.core.deps.com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Fake array node. */
public class ArrayNode extends JsonNode implements Iterable<JsonNode> {

    private final List<JsonNode> values = new ArrayList<JsonNode>();

    public ArrayNode add(JsonNode value) {
        values.add(value);
        return this;
    }

    @Override
    public Iterator<JsonNode> iterator() {
        return values.iterator();
    }

    @Override
    public String toString() {
        return values.toString();
    }
}
