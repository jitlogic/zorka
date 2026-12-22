package org.apache.http.impl.client;

import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.protocol.HttpContext;

/**
 * Test stub under httpclient 4.x's name: the private {@code tryExecute} of the request director beneath
 * {@code DefaultHttpClient}.
 */
public class DefaultRequestDirector {
    private CloseableHttpResponse tryExecute(RoutedRequest request, HttpContext context) throws java.io.IOException {
        return new CloseableHttpResponse(false);
    }
}
