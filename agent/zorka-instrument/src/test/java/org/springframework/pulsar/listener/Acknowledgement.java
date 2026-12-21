package org.springframework.pulsar.listener;

/** Fake of the listener's acknowledgement handle. */
public interface Acknowledgement {

    void acknowledge();
}
