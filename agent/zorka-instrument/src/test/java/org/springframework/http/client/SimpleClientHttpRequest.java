package org.springframework.http.client;

import java.net.URI;

/**
 * Test fixture shaped as Spring's Simple factory request: {@code execute()} (declared here, so that the fixture
 * transformer instruments it) runs the body standing in for the {@code HttpURLConnection} calls and returns a
 * {@link SimpleClientHttpResponse}.
 */
public class SimpleClientHttpRequest implements ClientHttpRequest {

    private final Object headers;
    private final URI uri;
    private final String method;
    private final Runnable body;

    public SimpleClientHttpRequest(Object headers, String uri, String method, Runnable body) {
        this.headers = headers;
        this.uri = URI.create(uri);
        this.method = method;
        this.body = body;
    }

    @Override
    public Object execute() {
        if (body != null) {
            body.run();
        }
        return new SimpleClientHttpResponse();
    }

    @Override
    public Object getHeaders() {
        return headers;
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
