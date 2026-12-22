package org.apache.http.impl.client;

import org.apache.http.HttpRequest;

/** Test stub under httpclient 4.x's name: the request the director sends, with its route. */
public class RoutedRequest {
    private final HttpRequest request;

    public RoutedRequest(HttpRequest request) {
        this.request = request;
    }

    public HttpRequest getRequest() {
        return request;
    }
}
