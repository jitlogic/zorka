package co.elastic.clients.transport.rest5_client.low_level;

/** Test stub under the low-level client's name. The entity and parameters must never be read. */
public final class Request {
    private final String method;
    private final String endpoint;

    public Request(String method, String endpoint) {
        this.method = method;
        this.endpoint = endpoint;
    }

    public String getMethod() {
        return method;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public Object getEntity() {
        throw new AssertionError("Request.getEntity() read");
    }

    public java.util.Map<String, String> getParameters() {
        throw new AssertionError("Request.getParameters() read");
    }

    @Override
    public String toString() {
        throw new AssertionError("Request.toString() used");
    }
}
