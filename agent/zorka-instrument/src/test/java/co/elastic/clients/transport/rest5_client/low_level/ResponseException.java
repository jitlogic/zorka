package co.elastic.clients.transport.rest5_client.low_level;

import java.io.IOException;

/** Test stub under the low-level client's name; its message holds the path, as the library's does. */
public final class ResponseException extends IOException {
    private final Response response;

    public ResponseException(Response response, String endpoint) {
        super("method [GET], URI [" + endpoint + "], status line [HTTP/1.1 " + response.status() + "]");
        this.response = response;
    }

    public Response getResponse() {
        return response;
    }
}
