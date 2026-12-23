package com.couchbase.client.core.deps.com.fasterxml.jackson.databind;

/** Fake of the shaded Jackson node. */
public abstract class JsonNode {

    public boolean isValueNode() {
        return false;
    }

    /** @return the text of a value node, "" for another */
    public String asText() {
        return "";
    }
}
