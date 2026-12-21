package org.apache.hc.core5.http;

/** Test stub under httpcomponents 5.x's name. */
public interface ClassicHttpRequest {
    Object getFirstHeader(String name);

    void addHeader(String name, Object value);
}
