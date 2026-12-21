package com.jitlogic.zorka.instrument.apache.fake;

import java.util.ArrayList;
import java.util.List;

/** Stands in for httpclient 4.x {@code CloseableHttpResponse}. */
public class FakeHc4Response {

    /** {@code StatusLine}. */
    public static class StatusLine {
        public int getStatusCode() {
            return 404;
        }

        public String getReasonPhrase() {
            return "Not Found";
        }
    }

    private final List<FakeHcHeader> headers = new ArrayList<FakeHcHeader>();

    public FakeHc4Response header(String name, String value) {
        headers.add(new FakeHcHeader(name, value));
        return this;
    }

    public StatusLine getStatusLine() {
        return new StatusLine();
    }

    /** First header of that name (case-insensitive), or null. */
    public FakeHcHeader getFirstHeader(String name) {
        for (FakeHcHeader h : headers) {
            if (h.getName().equalsIgnoreCase(name)) {
                return h;
            }
        }
        return null;
    }

    public FakeHcHeader[] getAllHeaders() {
        return headers.toArray(new FakeHcHeader[0]);
    }
}
