package org.eclipse.jetty.http;

/** Test stand-in for Jetty's {@code HttpVersion}: {@code toString()} is the protocol string. */
public enum HttpVersion {
    HTTP_1_0("HTTP/1.0"), HTTP_1_1("HTTP/1.1"), HTTP_2("HTTP/2.0"), HTTP_3("HTTP/3.0");

    private final String s;

    HttpVersion(String s) {
        this.s = s;
    }

    @Override
    public String toString() {
        return s;
    }
}
