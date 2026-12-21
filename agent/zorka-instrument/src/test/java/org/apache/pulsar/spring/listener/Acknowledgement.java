package org.apache.pulsar.spring.listener;

/** Fake of the listener's acknowledgement handle. */
public interface Acknowledgement {

    void acknowledge();
}
