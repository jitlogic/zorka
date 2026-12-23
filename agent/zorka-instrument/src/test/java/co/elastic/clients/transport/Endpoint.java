package co.elastic.clients.transport;

/** Test stub under the Java client's name. */
public interface Endpoint {
    String id();

    String method(Object request);

    String requestUrl(Object request);
}
