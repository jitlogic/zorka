package com.couchbase.client.core.api.query;

/** Fake query context: bucket and scope, both null for a query of the cluster. */
public class CoreQueryContext {

    public final String bucket;
    public final String scope;

    public CoreQueryContext(String bucket, String scope) {
        this.bucket = bucket;
        this.scope = scope;
    }
}
