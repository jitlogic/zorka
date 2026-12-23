package org.elasticsearch.client;

import org.apache.http.HttpHost;

/** Test stub under the low-level client's name (8.x): the status is in {@code getStatusLine()}. */
public class Response {
    private final int status;
    private final String cluster;
    /** What the fake Java client decodes; the library's entity, which must never be read. */
    public final Object body;

    public Response(int status, String cluster, Object body) {
        this.status = status;
        this.cluster = cluster;
        this.body = body;
    }

    public int status() {
        return status;
    }

    public StatusLine getStatusLine() {
        return new StatusLine(status);
    }

    public HttpHost getHost() {
        return new HttpHost(false);
    }

    public String getHeader(String name) {
        return "X-Found-Handling-Cluster".equals(name) ? cluster : "secret-header";
    }

    public Object getEntity() {
        throw new AssertionError("Response.getEntity() read");
    }

    public Object getRequestLine() {
        throw new AssertionError("Response.getRequestLine() read");
    }

    @Override
    public String toString() {
        throw new AssertionError("Response.toString() used");
    }

    /** {@code org.apache.http.StatusLine}. */
    public static final class StatusLine {
        private final int code;

        StatusLine(int code) {
            this.code = code;
        }

        public int getStatusCode() {
            return code;
        }
    }
}
