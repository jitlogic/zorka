package com.couchbase.client.core.msg.kv;

import com.couchbase.client.core.io.CollectionIdentifier;
import com.couchbase.client.core.msg.BaseRequest;
import com.couchbase.client.core.msg.Response;

/** Fake of every key-value request: the name is given, where the SDK has a class per operation. */
public class BaseKeyValueRequest extends BaseRequest<Response> implements KeyValueRequest<Response> {

    private final String name;
    private final CollectionIdentifier collectionIdentifier;

    public BaseKeyValueRequest(String name, CollectionIdentifier collectionIdentifier) {
        this.name = name;
        this.collectionIdentifier = collectionIdentifier;
    }

    @Override
    public String name() {
        return name;
    }

    /** The agent must never ask. */
    @Override
    public byte[] key() {
        throw new AssertionError("key() read");
    }

    @Override
    public CollectionIdentifier collectionIdentifier() {
        return collectionIdentifier;
    }
}
