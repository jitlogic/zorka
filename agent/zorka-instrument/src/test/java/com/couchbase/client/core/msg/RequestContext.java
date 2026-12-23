package com.couchbase.client.core.msg;

import com.couchbase.client.core.util.HostAndPort;

/** Fake context: where the request was dispatched to. */
public class RequestContext {

    private volatile HostAndPort lastDispatchedTo;

    public HostAndPort lastDispatchedTo() {
        return lastDispatchedTo;
    }

    public RequestContext lastDispatchedTo(HostAndPort target) {
        this.lastDispatchedTo = target;
        return this;
    }

    /** The SDK's text holds the document id. */
    @Override
    public String toString() {
        throw new AssertionError("RequestContext.toString() holds the document id");
    }
}
