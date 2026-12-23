package com.couchbase.client.core.msg.kv;

import com.couchbase.client.core.io.CollectionIdentifier;
import com.couchbase.client.core.msg.Request;
import com.couchbase.client.core.msg.Response;

/** Fake key-value request. */
public interface KeyValueRequest<R extends Response> extends Request<R> {

    byte[] key();

    CollectionIdentifier collectionIdentifier();
}
