package org.apache.http.impl.client;

import org.apache.http.HttpHost;
import org.apache.http.HttpRequest;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.protocol.HttpContext;

/** Test stub under httpclient 4.x's name: returns the response in the context, or throws the error in it. */
public class InternalHttpClient extends CloseableHttpClient {
    @Override
    protected CloseableHttpResponse doExecute(HttpHost target, HttpRequest request, HttpContext context)
        throws java.io.IOException {
        if (context instanceof com.example.apache.Outcome) {
            return ((com.example.apache.Outcome) context).outcome4();
        }
        return new CloseableHttpResponse(false);
    }
}
