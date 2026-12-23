package co.elastic.clients.transport.rest5_client.low_level;

import org.apache.hc.core5.http.HttpHost;

/** Test stub under the low-level client's name (9.x): the status is {@code getStatusCode()}. */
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

    public int getStatusCode() {
        return status;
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

    @Override
    public String toString() {
        throw new AssertionError("Response.toString() used");
    }
}
