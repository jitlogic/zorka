package org.springframework.http.client;

/** Test stub of Spring's {@code BufferingClientHttpResponseWrapper}: the real response in field {@code response}. */
public class BufferingClientHttpResponseWrapper {

    private final Object response;

    public BufferingClientHttpResponseWrapper(Object response) {
        this.response = response;
    }

    public Object getStatusCode() {
        throw new AssertionError("the wrapper is unwrapped, not asked");
    }
}
