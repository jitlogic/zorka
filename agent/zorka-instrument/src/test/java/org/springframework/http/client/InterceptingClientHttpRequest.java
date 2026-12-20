package org.springframework.http.client;

import java.io.IOException;
import java.net.URI;

/**
 * Test fixture shaped as Spring's {@code InterceptingClientHttpRequest}: {@code execute()} (declared here) calls
 * {@code execute()} of the delegate request, which shares its headers.
 */
public class InterceptingClientHttpRequest implements ClientHttpRequest {

    private final ClientHttpRequest delegate;
    private final URI uri;
    private final String method;

    public InterceptingClientHttpRequest(ClientHttpRequest delegate, String uri, String method) {
        this.delegate = delegate;
        this.uri = URI.create(uri);
        this.method = method;
    }

    @Override
    public Object execute() throws IOException {
        return delegate.execute();
    }

    @Override
    public Object getHeaders() {
        return delegate.getHeaders();
    }

    @Override
    public Object getMethod() {
        return method;
    }

    @Override
    public Object getURI() {
        return uri;
    }
}
