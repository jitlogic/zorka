package org.springframework.http.server.reactive;

/** A server's response of Spring's own package whose native response cannot be read. */
public class BrokenServerHttpResponse extends AbstractServerHttpResponse {

    @Override
    public <T> T getNativeResponse() {
        throw new IllegalStateException("getNativeResponse");
    }
}
