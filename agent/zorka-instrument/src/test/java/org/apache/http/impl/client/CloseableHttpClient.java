package org.apache.http.impl.client;

import org.apache.http.HttpHost;
import org.apache.http.HttpRequest;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.protocol.HttpContext;

/** Test stub under httpclient 4.x's name: the abstract {@code doExecute} the Probe's superclass matcher names. */
public abstract class CloseableHttpClient {
    protected abstract CloseableHttpResponse doExecute(HttpHost target, HttpRequest request, HttpContext context)
        throws java.io.IOException;
}
