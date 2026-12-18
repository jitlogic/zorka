package com.jitlogic.zico.store.elastic.client;

import tools.jackson.databind.JsonNode;

/** One operation of a bulk request: index {@code doc} into {@code index} with an auto-generated {@code _id}. */
public record BulkOp(String index, JsonNode doc) {

    public static BulkOp index(String index, JsonNode doc) {
        return new BulkOp(index, doc);
    }
}
