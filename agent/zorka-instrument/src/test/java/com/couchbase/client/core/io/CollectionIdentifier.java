package com.couchbase.client.core.io;

import java.util.Optional;

/** Fake collection: bucket, scope and collection. */
public class CollectionIdentifier {

    private final String bucket;
    private final Optional<String> scope;
    private final Optional<String> collection;

    public CollectionIdentifier(String bucket, Optional<String> scope, Optional<String> collection) {
        this.bucket = bucket;
        this.scope = scope;
        this.collection = collection;
    }

    public static CollectionIdentifier fromDefault(String bucket) {
        return new CollectionIdentifier(bucket, Optional.of("_default"), Optional.of("_default"));
    }

    public String bucket() {
        return bucket;
    }

    public Optional<String> scope() {
        return scope;
    }

    public Optional<String> collection() {
        return collection;
    }
}
