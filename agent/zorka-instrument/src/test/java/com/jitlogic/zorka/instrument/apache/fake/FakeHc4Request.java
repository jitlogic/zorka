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

        public String getUri() {
            return "/orders";
        }
    }

    private final List<FakeHcHeader> headers = new ArrayList<FakeHcHeader>();

    public FakeHc4Request header(String name, String value) {
        headers.add(new FakeHcHeader(name, value));
        return this;
    }

    public RequestLine getRequestLine() {
        return new RequestLine();
    }

    public FakeHcHeader[] getAllHeaders() {
        return headers.toArray(new FakeHcHeader[0]);
    }

    public void addHeader(FakeHcHeader header) {
        headers.add(header);
    }

    public void addHeader(String name, String value) {
        headers.add(new FakeHcHeader(name, value));
    }
}
