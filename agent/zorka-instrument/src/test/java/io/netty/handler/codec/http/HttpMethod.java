package io.netty.handler.codec.http;

/** Test stub under Netty's name. */
public final class HttpMethod {

    private final String name;

    public HttpMethod(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }

    @Override
    public String toString() {
        return name;
    }
}
