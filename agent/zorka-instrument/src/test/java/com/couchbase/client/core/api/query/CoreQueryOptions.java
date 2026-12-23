package com.couchbase.client.core.api.query;

import com.couchbase.client.core.deps.com.fasterxml.jackson.databind.node.ArrayNode;
import com.couchbase.client.core.deps.com.fasterxml.jackson.databind.node.ObjectNode;

/** Fake query options. */
public interface CoreQueryOptions {

    /** @return the named parameters, or null */
    ObjectNode namedParameters();

    /** @return the positional parameters, or null */
    ArrayNode positionalParameters();
}
