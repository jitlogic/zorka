package org.elasticsearch.client;

/** Test stub under the low-level client's name. */
public interface ResponseListener {
    void onSuccess(Response response);

    void onFailure(Exception exception);
}
