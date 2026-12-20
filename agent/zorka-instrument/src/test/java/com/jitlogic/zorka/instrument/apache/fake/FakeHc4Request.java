package com.jitlogic.zorka.instrument.apache.fake;

import java.util.ArrayList;
import java.util.List;

/** Stands in for httpclient 4.x {@code HttpRequest}. */
public class FakeHc4Request {

    /** {@code RequestLine}. */
    public static class RequestLine {
        public String getMethod() {
            return "POST";
        }

        private final String uri;

        RequestLine(String uri) {
            this.uri = uri;
        }

        public String getUri() {
            return uri;
        }
    }

    private String uri = "/orders";

    /** Sets the URI of the request line (default {@code /orders}, relative as httpclient 4.x often has it). */
    public FakeHc4Request uri(String uri) {
        this.uri = uri;
        return this;
    }

    private final List<FakeHcHeader> headers = new ArrayList<FakeHcHeader>();

    public FakeHc4Request header(String name, String value) {
        headers.add(new FakeHcHeader(name, value));
        return this;
    }

    public RequestLine getRequestLine() {
        return new RequestLine(uri);
    }

    public FakeHcHeader[] getAllHeaders() {
        return headers.toArray(new FakeHcHeader[0]);
    }

    /** First header of that name (case-insensitive), or null: httpcomponents 4.x {@code getFirstHeader}. */
    public FakeHcHeader getFirstHeader(String name) {
        for (FakeHcHeader h : headers) {
            if (h.getName().equalsIgnoreCase(name)) {
                return h;
            }
        }
        return null;
    }

    public void addHeader(FakeHcHeader header) {
        headers.add(header);
    }

    private boolean readOnly;
    private int writes;

    /** Makes {@code addHeader(String, String)} throw. */
    public FakeHc4Request readOnly() {
        readOnly = true;
        return this;
    }

    /** Calls of {@code addHeader(String, String)}, failed ones included. */
    public int writes() {
        return writes;
    }

    public void addHeader(String name, String value) {
        writes++;
        if (readOnly) {
            throw new IllegalStateException("read-only request");
        }
        headers.add(new FakeHcHeader(name, value));
    }
}
