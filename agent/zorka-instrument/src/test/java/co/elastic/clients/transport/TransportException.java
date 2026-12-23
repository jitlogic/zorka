package co.elastic.clients.transport;

import java.io.IOException;

/** Test stub under the 9.x client's name: {@code statusCode()}. */
public class TransportException extends IOException {
    private final int status;

    public TransportException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int statusCode() {
        return status;
    }
}
