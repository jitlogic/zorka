package org.apache.http;

/** Test stub under httpclient 4.x's name. */
public interface HttpRequest {
    Object getRequestLine();

    Object getFirstHeader(String name);

    void addHeader(String name, String value);
}
