package org.eclipse.jetty.client.transport;

import org.eclipse.jetty.client.Origin;

/** Test stand-in for Jetty 12's {@code HttpDestination}: its origin and queued requests. */
public class HttpDestination {
    private final Origin origin;
    public volatile int queued = 4;

    public HttpDestination(Origin origin) {
        this.origin = origin;
    }

    public Origin getOrigin() {
        return origin;
    }

    public int getQueuedRequestCount() {
        return queued;
    }
}
