package org.apache.hc.client5.http.impl.classic;

import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.protocol.HttpContext;

/** Test stub under httpcomponents 5.x's name: the abstract {@code doExecute} the Probe's superclass matcher names. */
public abstract class CloseableHttpClient {
    protected abstract CloseableHttpResponse doExecute(HttpHost target, ClassicHttpRequest request, HttpContext context)
        throws java.io.IOException;
}
