package org.apache.pulsar.client.api;

/** Fake of the client's exception and its send timeout. */
public class PulsarClientException extends java.io.IOException {

    public PulsarClientException(String msg) {
        super(msg);
    }

    /** A send that the broker did not acknowledge in time. */
    public static class TimeoutException extends PulsarClientException {
        public TimeoutException(String msg) {
            super(msg);
        }
    }
}
