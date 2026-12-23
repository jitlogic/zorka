package com.couchbase.client.core.classic.query;

import com.couchbase.client.core.api.query.CoreQueryContext;
import com.couchbase.client.core.api.query.CoreQueryOptions;
import com.couchbase.client.core.msg.query.QueryRequest;

/** Fake of the query operations: both shapes of the private {@code queryRequest}, by the package of the node id. */
public class ClassicCoreQueryOps {

    /** The request of a query as core-io 2.4 ({@code legacy}) or 3.13 builds it. */
    public QueryRequest request(String statement, CoreQueryOptions options, CoreQueryContext context, boolean legacy) {
        return legacy
            ? queryRequest(statement, options, context, (com.couchbase.client.core.node.NodeIdentifier) null)
            : queryRequest(statement, options, context, (com.couchbase.client.core.topology.NodeIdentifier) null);
    }

    private QueryRequest queryRequest(String statement, CoreQueryOptions options, CoreQueryContext context,
                                      com.couchbase.client.core.node.NodeIdentifier target) {
        return new QueryRequest(statement, context.bucket, context.scope);
    }

    private QueryRequest queryRequest(String statement, CoreQueryOptions options, CoreQueryContext context,
                                      com.couchbase.client.core.topology.NodeIdentifier target) {
        return new QueryRequest(statement, context.bucket, context.scope);
    }
}
