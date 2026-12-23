package co.elastic.clients.transport.rest5_client.low_level;

/** Test stub under the low-level client's name. */
public interface ResponseListener {
    void onSuccess(Response response);

    void onFailure(Exception exception);
}
