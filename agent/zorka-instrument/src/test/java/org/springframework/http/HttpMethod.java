package org.springframework.http;

/** Test stub under Spring's name (a class since Framework 6): {@code name()} and {@code toString()}. */
public final class HttpMethod {

    private final String name;

    private HttpMethod(String name) {
        this.name = name;
    }

    public static HttpMethod valueOf(String method) {
        return new HttpMethod(method);
    }

    public String name() {
        return name;
    }

    @Override
    public String toString() {
        return name;
    }
}
