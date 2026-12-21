package org.apache.hc.client5.http.impl.classic;

import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.protocol.HttpContext;

/** Test stub under httpcomponents 5.x's name. */
public class InternalHttpClient extends CloseableHttpClient {
    @Override
    protected CloseableHttpResponse doExecute(HttpHost target, ClassicHttpRequest request, HttpContext context)
        throws java.io.IOException {
        if (context instanceof com.example.apache.Outcome) {
            return ((com.example.apache.Outcome) context).outcome5();
        }
        return new CloseableHttpResponse(false);
    }
}
