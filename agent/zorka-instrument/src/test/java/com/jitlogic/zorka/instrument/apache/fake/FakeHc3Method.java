package com.jitlogic.zorka.instrument.apache.fake;

import java.util.ArrayList;
import java.util.List;

/** Stands in for httpclient 3.x {@code HttpMethod}. */
public class FakeHc3Method {

    private final List<FakeHcHeader> requestHeaders = new ArrayList<FakeHcHeader>();
    private final List<FakeHcHeader> responseHeaders = new ArrayList<FakeHcHeader>();

    public FakeHc3Method requestHeader(String name, String value) {
        requestHeaders.add(new FakeHcHeader(name, value));
        return this;
    }

    public FakeHc3Method responseHeader(String name, String value) {
        responseHeaders.add(new FakeHcHeader(name, value));
        return this;
    }

    /** First request header of that name (case-insensitive), or null: httpclient 3.x {@code getRequestHeader}. */
    public FakeHcHeader getRequestHeader(String name) {
        for (FakeHcHeader h : requestHeaders) {
            if (h.getName().equalsIgnoreCase(name)) {
                return h;
            }
        }
        return null;
    }

    public String getURI() {
        return "http://shop/items";
    }

    public String getName() {
        return "GET";
    }

    public int getStatusCode() {
        return 200;
    }

    public String getStatusText() {
        return "OK";
    }

    public String getStatusLine() {
        return "HTTP/1.1 200 OK";
    }

    public FakeHcHeader[] getRequestHeaders() {
        return requestHeaders.toArray(new FakeHcHeader[0]);
    }

    public FakeHcHeader[] getResponseHeaders() {
        return responseHeaders.toArray(new FakeHcHeader[0]);
    }

    /** The overload httpclient also has; a call with two strings must not reach it. */
    public void addRequestHeader(FakeHcHeader header) {
        requestHeaders.add(header);
    }

    private boolean readOnly;
    private int writes;

    /** Makes {@code addRequestHeader(String, String)} throw. */
    public FakeHc3Method readOnly() {
        readOnly = true;
        return this;
    }

    /** Calls of {@code addRequestHeader(String, String)}, failed ones included. */
    public int writes() {
        return writes;
    }

    public void addRequestHeader(String name, String value) {
        writes++;
        if (readOnly) {
            throw new IllegalStateException("read-only method");
        }
        requestHeaders.add(new FakeHcHeader(name, value));
    }
}
