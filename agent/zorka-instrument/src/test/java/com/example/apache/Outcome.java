package com.example.apache;

import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.http.protocol.HttpContext;

/** What a stub client does: returns a response or throws, for either library generation. */
public class Outcome implements HttpContext, org.apache.hc.core5.http.protocol.HttpContext {
    private final boolean hostileResponse;
    private final java.io.IOException error;

    public Outcome(boolean hostileResponse, java.io.IOException error) {
        this.hostileResponse = hostileResponse;
        this.error = error;
    }

    public org.apache.http.client.methods.CloseableHttpResponse outcome4() throws java.io.IOException {
        if (error != null) {
            throw error;
        }
        return new org.apache.http.client.methods.CloseableHttpResponse(hostileResponse);
    }

    public CloseableHttpResponse outcome5() throws java.io.IOException {
        if (error != null) {
            throw error;
        }
        return new CloseableHttpResponse(hostileResponse);
    }
}
