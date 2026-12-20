package org.springframework.http.client;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test fixture shaped as Spring's {@code SimpleClientHttpResponse}: its status and header getters would read the
 * connection (I/O), so they count in {@link #ASKED} and fail.
 */
public class SimpleClientHttpResponse {

    /** Calls of the status and header getters. */
    public static final AtomicInteger ASKED = new AtomicInteger();

    public Object getStatusCode() {
        ASKED.incrementAndGet();
        throw new AssertionError("SimpleClientHttpResponse.getStatusCode must not be called by the agent");
    }

    public int getRawStatusCode() {
        ASKED.incrementAndGet();
        throw new AssertionError("SimpleClientHttpResponse.getRawStatusCode must not be called by the agent");
    }

    public Object getHeaders() {
        ASKED.incrementAndGet();
        throw new AssertionError("SimpleClientHttpResponse.getHeaders must not be called by the agent");
    }
}
