package io.netty.handler.codec.http;

/** Test stub under Netty's name: {@code toString()} is {@code "200 OK"}, the number is {@code code()}. */
public final class HttpResponseStatus {

    private final int code;

    public HttpResponseStatus(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    @Override
    public String toString() {
        return code + " REASON";
    }
}
