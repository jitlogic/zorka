package com.couchbase.client.core;

import com.couchbase.client.core.msg.Request;
import com.couchbase.client.core.msg.Response;

/** Fake core: a request only counts as sent; the fake application completes it as the server's answer would. */
public class Core {

    /** Requests sent, re-sends included. */
    public int sent;
    /** When set, {@code send} fails the request with it, as with a closed core. */
    public Throwable failInSend;

    public <R extends Response> void send(Request<R> request) {
        send(request, true);
    }

    public <R extends Response> void send(Request<R> request, boolean registerForTimeout) {
        sent++;
        if (failInSend != null) {
            request.fail(failInSend);
        }
    }
}
