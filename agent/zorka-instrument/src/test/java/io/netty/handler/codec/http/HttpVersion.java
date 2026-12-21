package io.netty.handler.codec.http;

/** Test stub under Netty's name: {@code text()} and {@code toString()} are e.g. {@code HTTP/1.1}. */
public final class HttpVersion {

    public static final HttpVersion HTTP_1_1 = new HttpVersion("HTTP/1.1");

    private final String text;

    public HttpVersion(String text) {
        this.text = text;
    }

    public String text() {
        return text;
    }

    @Override
    public String toString() {
        return text;
    }
}
