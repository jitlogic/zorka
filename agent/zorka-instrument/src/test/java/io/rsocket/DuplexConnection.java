package io.rsocket;

/** Fake of rsocket-core's {@code DuplexConnection}: where {@code SendUtils} hands a request frame. */
public interface DuplexConnection {

    /** Sends a payload frame; the fake records it, or throws when sending fails. */
    void sendPayload(int streamId, String type, Payload p);
}
